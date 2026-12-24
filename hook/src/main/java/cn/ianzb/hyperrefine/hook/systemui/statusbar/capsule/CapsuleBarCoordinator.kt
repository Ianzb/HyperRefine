/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 126828eb62ae2d790998d7edfafb99d06b9943c6.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: session-driven layout coordination only. Native status bar icons stay under the
 * user's own icon settings; the capsule never modifies icon block lists, ignored slots, or icon visibility.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import android.view.View
import android.view.ViewGroup
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

/** 胶囊与原生状态栏版面之间的轻量协调器。 */
object CapsuleBarCoordinator {

    private const val TAG = "CapsuleBar coordinator"

    /** `MiuiStatusIconContainer.onLayout` 之后同步会话的左侧图标偏移。 */
    fun onContainerLayout(group: ViewGroup?) {
        if (group == null) return
        val session = CapsuleHostManager.sessionForView(group) ?: return
        runCatching { session.syncExternalIconOffset() }
            .onFailure { HookHelper.log("$TAG sync external icon offset failed", it) }
    }

    /**
     * 胶囊会话的电池锚点只由真实会话决定；胶囊本身就是电池子 View，
     * 原生电池根视图保持可见，因此这里只告知 StatusBarIconRuntime 不要重复处理该电池。
     */
    fun isBatteryControlled(view: View?): Boolean {
        if (view == null) return false
        val session = CapsuleHostManager.sessionForView(view) ?: return false
        return session.isTakeoverActive() && session.battery === view
    }
}
