package cn.ianzb.hyperrefine.hook.notification

import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Method
import java.util.WeakHashMap

/**
 * 通知组子通知侧滑时，避免被父级摘要行的裁剪区域横向裁切。
 *
 * 普通通知是整行平移，行自身的裁剪区域会随行一起移动；通知组里的子通知
 * 只是子 View 平移，父级仍保留自身宽度的裁剪，滑出组边界的部分会被裁掉。
 * 这里在子通知侧滑期间临时关闭父级和直接容器的 clipChildren/clipBounds，
 * 松手/复位后恢复。
 *
 * 快速划掉子通知时，系统在滑出动画结束前就会把子通知移出通知组并作为
 * transient view 临时挂回组容器，此时 notificationParent 已清空但滑出动画
 * 仍在继续。移除时保留跟踪状态，重新挂载后继续关闭裁剪，真正离开窗口后恢复。
 *
 * 注意：不能把 clipBounds 扩成负数/超屏矩形。悬浮通知的窗口可触摸区域会
 * 参考 View 的可见区域，超屏 clipBounds 会让整块屏幕都被判定为通知可触摸。
 */
class NotificationGroupSwipeClipHook : BaseHook() {

    override val tag: String = "NotificationGroupSwipeClip"

    /** 通知功能页的侧滑裁切开关。 */
    override val key: String = NotificationKeys.GROUP_SWIPE_CLIP

    private data class ClipState(
        val bounds: Rect?,
        val clipChildren: Boolean,
        val clipToPadding: Boolean,
    )

    private val savedState = WeakHashMap<View, ClipState>()
    private val state = NotificationSwipeClipState<View>()
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private var getNotificationParent: Method? = null

    override fun init() {
        val classLoader = target.classLoader
        val rowClass = Reflect.findClassIfExists(ROW_CLASS, classLoader) ?: run {
            HookHelper.log("$tag: $ROW_CLASS not found")
            return
        }
        val setTranslation = Reflect.findMethodIfExists(
            rowClass,
            "setTranslation",
            Float::class.javaPrimitiveType!!,
        )
        val resetTranslation = Reflect.findMethodIfExists(rowClass, "resetTranslation")
        val getParent = Reflect.findMethodIfExists(rowClass, "getNotificationParent")
        if (setTranslation == null || resetTranslation == null || getParent == null) {
            HookHelper.log(
                "$tag: method not found " +
                    "(setTranslation=${setTranslation != null}, " +
                    "resetTranslation=${resetTranslation != null}, " +
                    "getNotificationParent=${getParent != null})",
            )
            return
        }
        getNotificationParent = getParent

        HookHelper.hookAfter(setTranslation) { param ->
            val row = param.thisObject as? View ?: return@hookAfter
            val translation = (param.args.firstOrNull() as? Float) ?: 0f
            if (!NotificationSwipeClipPolicy.isActiveTranslation(translation)) {
                clearChild(row)
                return@hookAfter
            }
            // 被临时移除为 transient view 后 getNotificationParent() 返回 null，
            // 沿用侧滑期间记录的父级，保证滑出动画全程保持裁剪关闭。
            val parent = notificationParent(row) ?: state.parentOf(row) ?: return@hookAfter
            if (isHeadsUp(row, parent)) {
                // 悬浮通知的窗口可触摸区域依赖自身可见区域；不要对它关闭裁剪。
                clearChild(row)
                return@hookAfter
            }
            expand(parent, row)
        }

        HookHelper.hookAfter(resetTranslation) { param ->
            val row = param.thisObject as? View ?: return@hookAfter
            clearChild(row)
        }

        // 行被移除时不一定走 resetTranslation；移除可能是滑出动画中的临时
        // 转场（随后同步挂载为 transient view），因此延后到下一次主线程
        // 消息再按实际挂载状态决定继续保持还是清理。
        Reflect.findMethodIfExists(rowClass, "onDetachedFromWindow")?.let { detach ->
            HookHelper.hookAfter(detach) { param ->
                val row = param.thisObject as? View ?: return@hookAfter
                if (!state.isTracked(row)) return@hookAfter
                handler.post { cleanupDetached(row) }
            }
        }

        // transient view 重新挂载到组容器时立即重新关闭裁剪，避免下一帧绘制时
        // 短暂恢复裁剪。
        Reflect.findMethodIfExists(rowClass, "onAttachedToWindow")?.let { attach ->
            HookHelper.hookAfter(attach) { param ->
                val row = param.thisObject as? View ?: return@hookAfter
                if (!state.isTracked(row)) return@hookAfter
                reapply(row)
            }
        }

        // 滑出动画结束后系统移除 transient view；同样延后判断，兼容子通知被
        // 重新加回通知组的情况。
        Reflect.findMethodIfExists(rowClass, "removeFromTransientContainer")?.let { removeTransient ->
            HookHelper.hookAfter(removeTransient) { param ->
                val row = param.thisObject as? View ?: return@hookAfter
                if (!state.isTracked(row)) return@hookAfter
                handler.post { cleanupDetached(row) }
            }
        }

        // 系统更新裁剪时会重新写回 clipBounds；只要该 View 仍处于侧滑状态，
        // 就再次关闭裁剪，避免它把我们的状态覆盖掉。
        Reflect.findMethodIfExists(rowClass, "updateClipping")?.let { updateClipping ->
            HookHelper.hookAfter(updateClipping) { param ->
                val view = param.thisObject as? View ?: return@hookAfter
                if (savedState.containsKey(view)) disableClipping(view)
            }
        }
    }

    private fun cleanupDetached(row: View) {
        if (!state.isTracked(row)) return
        val keep = NotificationSwipeClipPolicy.keepsClipDisabled(
            attachedToWindow = row.isAttachedToWindow,
            hasTransientContainer = transientContainer(row) != null,
        )
        if (keep) {
            reapply(row)
        } else {
            clearChild(row)
        }
    }

    private fun reapply(row: View) {
        val parent = notificationParent(row) ?: state.parentOf(row) ?: return
        if (isHeadsUp(row, parent)) {
            clearChild(row)
            return
        }
        expand(parent, row)
    }

    private fun clearChild(child: View) {
        if (state.deactivate(child)) restoreUnused()
    }

    private fun notificationParent(row: View): View? {
        val getter = getNotificationParent ?: return null
        return runCatching { getter.invoke(row) as? View }.getOrNull()
    }

    private fun transientContainer(row: View): View? =
        runCatching { Reflect.callMethod(row, "getTransientContainer") as? View }.getOrNull()

    /** 悬浮通知（HUN）及其所在窗口不能参与裁剪关闭。 */
    private fun isHeadsUp(row: View, parent: View): Boolean {
        if (Reflect.getObjectField(row, "mIsHeadsUp") as? Boolean == true) return true
        if (Reflect.getObjectField(parent, "mIsHeadsUp") as? Boolean == true) return true
        var current: android.view.ViewParent? = row.parent
        while (current is View) {
            if (current.javaClass.name.contains("HeadsUp", ignoreCase = true)) return true
            current = current.parent
        }
        return false
    }

    private fun expand(parent: View, child: View) {
        val targets = state.activate(child, parent)
        targets.add(parent)
        // 子通知的直接父容器通常也是裁剪来源；一起关闭，避免只放开摘要行
        // 却被中间容器继续裁掉。
        val container = child.parent as? View
        if (container != null && container !== parent) targets.add(container)
        targets.forEach { disableClipping(it) }
    }

    private fun disableClipping(view: View) {
        val group = view as? ViewGroup ?: return
        if (!savedState.containsKey(group)) {
            savedState[group] = ClipState(
                bounds = group.clipBounds?.let { Rect(it) },
                clipChildren = group.clipChildren,
                clipToPadding = group.clipToPadding,
            )
        }
        group.clipBounds = null
        group.clipChildren = false
        group.clipToPadding = false
    }

    private fun restoreUnused() {
        val used = state.activeTargets()
        savedState.keys.toList()
            .filterNot { it in used }
            .forEach { restore(it) }
    }

    private fun restore(view: View) {
        val group = view as? ViewGroup ?: return
        val clipState = savedState.remove(group) ?: return
        group.clipBounds = clipState.bounds
        group.clipChildren = clipState.clipChildren
        group.clipToPadding = clipState.clipToPadding
    }

    private companion object {
        const val ROW_CLASS =
            "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow"
    }
}
