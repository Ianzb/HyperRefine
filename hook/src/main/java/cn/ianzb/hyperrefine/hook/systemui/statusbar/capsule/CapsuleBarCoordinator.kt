/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 7b8a0b8f779f585f10773902127f5c60f2e1ed93.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: session-driven layout coordination. Native status bar icons covered by the
 * capsule are folded through container-scoped slot rules and restored on release; icon block lists and
 * ignored slots stay untouched.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import android.view.View
import android.view.ViewGroup
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

/** 胶囊与原生状态栏版面之间的轻量协调器。 */
object CapsuleBarCoordinator {

    private const val TAG = "CapsuleBar coordinator"

    /** `MiuiStatusIconContainer.onLayout` 之后同步会话的左侧图标偏移与已接管原生图标。 */
    fun onContainerLayout(group: ViewGroup?) {
        if (group == null) return
        val session = CapsuleHostManager.sessionForView(group)
        if (session != null) {
            runCatching { session.syncExternalIconOffset() }
                .onFailure { HookHelper.log("$TAG sync external icon offset failed", it) }
        }
        runCatching { CapsuleSlotIconManager.syncContainer(group, CapsuleBarRuntime.config) }
            .onFailure { HookHelper.log("$TAG sync slot icons failed", it) }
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
