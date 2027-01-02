/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 7b8a0b8f779f585f10773902127f5c60f2e1ed93.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: plugin header control center host session. The capsule is mounted into the
 * plugin header container, native battery / covered status icons are folded, and every view / clip change
 * is restored when the header is released.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import android.content.res.Configuration
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

/** 控制中心插件顶栏的独立宿主会话（不依赖 MiuiBatteryMeterView 接管）。 */
class CapsulePluginHeaderSession(val target: ViewGroup) {

    private var capsuleView: CircularStatusView? = null
    private var mounted = false
    private var destroyed = false
    private val savedClips = ArrayList<ClipState>()
    private val purgedViews = ArrayList<View>()

    private class ClipState(val view: ViewGroup, val clipChildren: Boolean, val clipToPadding: Boolean)

    fun isMounted(): Boolean = mounted && !destroyed

    fun isDestroyed(): Boolean = destroyed

    fun updateConfig(cfg: CapsuleConfig, state: CapsuleState) {
        if (destroyed) return
        if (!cfg.enabled || !cfg.showOnQsHeader) {
            unmount()
            return
        }
        if (CapsuleHostManager.hasActiveQsCapsule()) {
            unmount()
            return
        }
        if (CapsuleHostManager.hasMountedPluginSessionExcept(this)) {
            unmount()
            return
        }
        val view = capsuleView ?: createCapsule().also { capsuleView = it }
        view.applyVisualConfig(cfg)
        view.updateTint(resolveTint())
        if (!prepareContainer(cfg)) return
        if (!mounted) {
            if (!attachCapsule(view)) return
            mounted = true
            HookHelper.log("CapsuleBar plugin header attached to ${target.javaClass.simpleName}")
        }
        runCatching { state.applySnapshotToView(view) }
            .onFailure { HookHelper.log("CapsuleBar plugin header state failed", it) }
        CapsuleSlotIconManager.syncContainer(target, cfg)
    }

    fun applyState(state: CapsuleState) {
        if (!isMounted()) return
        val view = capsuleView ?: return
        runCatching { state.applySnapshotToView(view) }
            .onFailure { HookHelper.log("CapsuleBar plugin header apply state failed", it) }
    }

    fun destroy() {
        if (destroyed) return
        unmount()
        destroyed = true
        capsuleView = null
    }

    private fun createCapsule(): CircularStatusView {
        val view = CircularStatusView(target.context)
        view.tag = CapsuleBarSlots.pluginHeaderTag()
        view.setOnClickListener { CapsuleBarRuntime.handleTap(it.context) }
        view.setOnLongClickListener { CapsuleBarRuntime.handleLongPress(it.context) }
        return view
    }

    private fun prepareContainer(cfg: CapsuleConfig): Boolean {
        if (destroyed) return false
        // 先折叠目标容器中应由胶囊接管或隐藏的原生子视图（电池 / 信号 / 已选槽位）。
        purgeNativeChildren(target, cfg)
        CapsuleSlotIconManager.syncContainer(target, cfg)
        return true
    }

    private fun attachCapsule(view: CircularStatusView): Boolean {
        if (view.parent != null) return false
        if (CapsuleHostManager.hasActiveQsCapsule()) return false
        if (CapsuleHostManager.hasMountedPluginSessionExcept(this)) return false
        if (CapsuleSlotIconManager.findExistingCapsule(target) != null) {
            HookHelper.log("CapsuleBar plugin header skipped: existing capsule")
            return false
        }
        retainClips(target)
        val density = target.resources.displayMetrics.density
        val added = runCatching {
            when (target) {
                is LinearLayout -> {
                    val lp = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                    lp.gravity = Gravity.CENTER_VERTICAL
                    lp.marginStart = Math.round(2f * density)
                    lp.marginEnd = Math.round(8f * density)
                    target.addView(view, lp)
                }
                is FrameLayout -> {
                    val lp = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                    lp.gravity = Gravity.END or Gravity.CENTER_VERTICAL
                    lp.marginEnd = Math.round(12f * density)
                    target.addView(view, lp)
                }
                else -> target.addView(
                    view,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
            view.syncOffsetXLayout()
        }.isSuccess
        if (!added) {
            restoreClips()
            view.parent?.let { (it as? ViewGroup)?.removeView(view) }
        }
        return added
    }

    private fun unmount() {
        val view = capsuleView
        if (view != null) {
            if (view.parent === target) target.removeView(view)
            else (view.parent as? ViewGroup)?.removeView(view)
            view.applyHorizontalTranslationLimit(Float.POSITIVE_INFINITY)
        }
        restoreClips()
        restorePurged()
        CapsuleSlotIconManager.restoreContainer(target)
        if (mounted) HookHelper.log("CapsuleBar plugin header detached from ${target.javaClass.simpleName}")
        mounted = false
    }

    private fun retainClips(start: ViewGroup) {
        if (savedClips.isNotEmpty()) return
        var current: Any? = start
        var depth = 0
        while (current is ViewGroup && depth < 3) {
            if (savedClips.none { it.view === current }) {
                savedClips.add(ClipState(current, current.clipChildren, current.clipToPadding))
                runCatching {
                    current.clipChildren = false
                    current.clipToPadding = false
                }
            }
            current = current.parent
            depth++
        }
    }

    private fun restoreClips() {
        for (i in savedClips.indices.reversed()) {
            val state = savedClips[i]
            runCatching {
                state.view.clipChildren = state.clipChildren
                state.view.clipToPadding = state.clipToPadding
            }
        }
        savedClips.clear()
    }

    private fun restorePurged() {
        for (i in purgedViews.indices.reversed()) {
            CapsuleSlotIconManager.restoreView(purgedViews[i])
        }
        purgedViews.clear()
    }

    private fun purgeNativeChildren(group: ViewGroup, cfg: CapsuleConfig) {
        val count = group.childCount
        for (i in 0 until count) {
            val child = group.getChildAt(i) ?: continue
            if (CapsuleBarSlots.isCapsuleView(child)) continue
            if (shouldFoldNative(child, cfg)) {
                if (purgedViews.none { it === child }) purgedViews.add(child)
                CapsuleSlotIconManager.hideView(child)
            } else if (child is ViewGroup) {
                purgeNativeChildren(child, cfg)
            }
        }
    }

    private fun shouldFoldNative(view: View, cfg: CapsuleConfig): Boolean {
        val name = view.javaClass.name
        if (CapsuleBarSlots.isMiuiBatteryView(view) || name.contains("Battery", ignoreCase = true)) {
            return true
        }
        val lower = name.lowercase()
        if (lower.contains("wifiview") || lower.contains("statusbarwifiview") || lower.contains("modernstatusbarwifiview")) {
            return CapsuleSlotPolicy.isSlotEnabledInCapsule(CapsuleBarKeys.SLOT_NET, cfg)
        }
        if (lower.contains("mobileview") || lower.contains("statusbarmobileview") ||
            lower.contains("modernstatusbarmobileview")
        ) {
            return true
        }
        return false
    }

    private fun resolveTint(): Int {
        val night = (target.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return if (night) Color.WHITE else Color.BLACK
    }
}
