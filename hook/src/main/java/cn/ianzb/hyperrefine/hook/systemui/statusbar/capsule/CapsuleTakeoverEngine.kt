package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import android.view.ViewGroup
import java.util.WeakHashMap

internal data class CapsuleSize(val width: Int, val height: Int)

internal data class CapsuleInsets(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

/**
 * 按容器身份共享的裁剪链引用计数：同一祖先被多个宿主会话同时接管时，首个会话保存原值并关闭裁剪，
 * 后续会话只增加计数；只有最后一个持有者释放时才恢复原值，避免先卸载的宿主提前打开裁剪。
 */
internal class CapsuleClipChain<C : Any>(
    private val getClipChildren: (C) -> Boolean,
    private val setClipChildren: (C, Boolean) -> Unit,
    private val getClipToPadding: (C) -> Boolean,
    private val setClipToPadding: (C, Boolean) -> Unit,
) {

    private class Entry(
        val originalChildren: Boolean,
        val originalPadding: Boolean,
        var holders: Int,
    )

    private val entries = WeakHashMap<C, Entry>()

    fun retain(container: C) {
        val existing = entries[container]
        if (existing != null) {
            existing.holders += 1
            return
        }
        val entry = Entry(getClipChildren(container), getClipToPadding(container), 1)
        entries[container] = entry
        try {
            setClipChildren(container, false)
            setClipToPadding(container, false)
        } catch (t: Throwable) {
            entries.remove(container)
            try {
                setClipChildren(container, entry.originalChildren)
            } catch (_: Throwable) {
            }
            try {
                setClipToPadding(container, entry.originalPadding)
            } catch (_: Throwable) {
            }
            throw t
        }
    }

    fun release(container: C) {
        val entry = entries[container] ?: return
        if (entry.holders > 1) {
            entry.holders -= 1
            return
        }
        entries.remove(container)
        setClipChildren(container, entry.originalChildren)
        setClipToPadding(container, entry.originalPadding)
    }

    fun holders(container: C): Int = entries[container]?.holders ?: 0
}

internal object CapsuleViewClipChain {
    val shared: CapsuleClipChain<ViewGroup> = CapsuleClipChain(
        { it.clipChildren },
        { group, value -> group.clipChildren = value },
        { it.clipToPadding },
        { group, value -> group.clipToPadding = value },
    )
}

/** 宿主视图操作的抽象，便于在纯 JVM 单测中验证异常回滚与布局循环保护。 */
internal interface CapsuleTakeoverTarget<C : Any> {
    fun resolveNativeChildren(): List<Any>?
    fun saveChildLayoutParams(child: Any): Any?
    fun zeroChildLayoutParams(child: Any)
    fun restoreChildLayoutParams(child: Any, saved: Any?)
    fun attachCapsule(): Boolean
    fun detachCapsule()
    fun clipContainers(): List<C>
    fun measureCapsule(): CapsuleSize
    fun capsuleMeasuredSize(): CapsuleSize
    fun batteryMeasuredSize(): CapsuleSize
    fun batteryLayoutSize(): CapsuleSize
    fun batteryPadding(): CapsuleInsets
    fun setBatteryMeasuredSize(size: CapsuleSize)
    fun layoutCapsule(left: Int, top: Int, width: Int, height: Int)
    fun syncTint()
    fun requestBatteryLayout()
    fun onTakeoverChanged(active: Boolean)
    fun logMeasureFailure(error: Throwable)
    fun logLayoutFailure(error: Throwable)
    fun logActivationFailure(error: Throwable)
    fun logCleanupFailure(stage: String, error: Throwable)
}

/**
 * 胶囊接管的事务状态机。
 *
 * 接管期间的测量或布局异常会立即撤销整个接管：移除胶囊、恢复原生电池子 View 的 LayoutParams、
 * 释放裁剪链引用（按容器引用计数）、通知协调器恢复原生图标槽位，并只触发一次原生电池重排。
 * 失败后的会话进入 FAILED，后续 measure/layout 回调直接返回，避免确定性异常造成布局循环。
 */
internal class CapsuleTakeoverEngine<C : Any>(
    private val clipChain: CapsuleClipChain<C>,
) {

    enum class Phase { INACTIVE, ACTIVE, FAILED }

    private enum class Failure { ACTIVATION, MEASURE, LAYOUT }

    private data class SavedChild(val child: Any, val params: Any?)

    private val savedChildren = ArrayList<SavedChild>()
    private val heldClips = ArrayList<C>()

    private var phase = Phase.INACTIVE
    private var measureErrorLogged = false
    private var layoutErrorLogged = false
    private var activationErrorLogged = false

    val currentPhase: Phase get() = phase

    fun isActive(): Boolean = phase == Phase.ACTIVE

    fun isFailed(): Boolean = phase == Phase.FAILED

    fun activate(target: CapsuleTakeoverTarget<C>, onInitialized: () -> Unit): Boolean {
        if (phase == Phase.ACTIVE) return true
        val children = target.resolveNativeChildren() ?: return false
        val attached = runCatching { target.attachCapsule() }.getOrElse { error ->
            logFailureOnce(target, Failure.ACTIVATION, error)
            runCatching { target.detachCapsule() }
                .onFailure { target.logCleanupFailure("detach", it) }
            return false
        }
        if (!attached) return false
        try {
            for (child in children) {
                val params = target.saveChildLayoutParams(child)
                savedChildren.add(SavedChild(child, params))
                target.zeroChildLayoutParams(child)
            }
            for (container in target.clipContainers()) {
                if (heldClips.any { it === container }) continue
                clipChain.retain(container)
                heldClips.add(container)
            }
            phase = Phase.ACTIVE
            onInitialized()
            target.onTakeoverChanged(true)
            target.requestBatteryLayout()
            return true
        } catch (t: Throwable) {
            rollback(target, Failure.ACTIVATION, t)
            return false
        }
    }

    fun deactivate(target: CapsuleTakeoverTarget<C>): Boolean {
        if (phase != Phase.ACTIVE) return false
        phase = Phase.INACTIVE
        runCatching { target.detachCapsule() }
            .onFailure { target.logCleanupFailure("detach", it) }
        restoreChildren(target)
        releaseClips(target)
        runCatching { target.onTakeoverChanged(false) }
            .onFailure { target.logCleanupFailure("coordinator", it) }
        runCatching { target.requestBatteryLayout() }
            .onFailure { target.logCleanupFailure("requestLayout", it) }
        return true
    }

    fun afterMeasure(target: CapsuleTakeoverTarget<C>) {
        if (phase != Phase.ACTIVE) return
        try {
            val capsule = target.measureCapsule()
            val current = target.batteryMeasuredSize()
            val padding = target.batteryPadding()
            val width = CapsuleBatteryGeometry.measuredDimension(
                current.width,
                capsule.width,
                padding.left,
                padding.right,
            )
            val height = CapsuleBatteryGeometry.measuredDimension(
                current.height,
                capsule.height,
                padding.top,
                padding.bottom,
            )
            if (width != current.width || height != current.height) {
                target.setBatteryMeasuredSize(CapsuleSize(width, height))
            }
        } catch (t: Throwable) {
            rollback(target, Failure.MEASURE, t)
        }
    }

    fun afterLayout(target: CapsuleTakeoverTarget<C>) {
        if (phase != Phase.ACTIVE) return
        try {
            val size = target.batteryLayoutSize()
            val capsule = target.capsuleMeasuredSize()
            val padding = target.batteryPadding()
            val contentW = size.width - padding.left - padding.right
            val contentH = size.height - padding.top - padding.bottom
            val left = CapsuleBatteryGeometry.childLeft(padding.left, contentW, capsule.width)
            val top = CapsuleBatteryGeometry.childTop(padding.top, contentH, capsule.height)
            target.layoutCapsule(left, top, capsule.width, capsule.height)
            target.syncTint()
        } catch (t: Throwable) {
            rollback(target, Failure.LAYOUT, t)
        }
    }

    private fun rollback(target: CapsuleTakeoverTarget<C>, failure: Failure, error: Throwable) {
        val wasActive = phase == Phase.ACTIVE
        phase = Phase.FAILED
        val mutated = wasActive || savedChildren.isNotEmpty() || heldClips.isNotEmpty()
        runCatching { target.detachCapsule() }
            .onFailure { target.logCleanupFailure("detach", it) }
        restoreChildren(target)
        releaseClips(target)
        logFailureOnce(target, failure, error)
        if (wasActive) {
            runCatching { target.onTakeoverChanged(false) }
                .onFailure { target.logCleanupFailure("coordinator", it) }
        }
        if (mutated) {
            runCatching { target.requestBatteryLayout() }
                .onFailure { target.logCleanupFailure("requestLayout", it) }
        }
    }

    private fun logFailureOnce(target: CapsuleTakeoverTarget<C>, failure: Failure, error: Throwable) {
        when (failure) {
            Failure.ACTIVATION -> if (!activationErrorLogged) {
                activationErrorLogged = true
                target.logActivationFailure(error)
            }
            Failure.MEASURE -> if (!measureErrorLogged) {
                measureErrorLogged = true
                target.logMeasureFailure(error)
            }
            Failure.LAYOUT -> if (!layoutErrorLogged) {
                layoutErrorLogged = true
                target.logLayoutFailure(error)
            }
        }
    }

    private fun restoreChildren(target: CapsuleTakeoverTarget<C>) {
        for (i in savedChildren.indices.reversed()) {
            val saved = savedChildren[i]
            runCatching { target.restoreChildLayoutParams(saved.child, saved.params) }
                .onFailure { target.logCleanupFailure("restoreChildren", it) }
        }
        savedChildren.clear()
    }

    private fun releaseClips(target: CapsuleTakeoverTarget<C>) {
        for (i in heldClips.indices.reversed()) {
            val container = heldClips[i]
            runCatching { clipChain.release(container) }
                .onFailure { target.logCleanupFailure("releaseClip", it) }
        }
        heldClips.clear()
    }
}
