/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.sogou

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/**
 * 搜狗输入法小米版（`com.sohu.inputmethod.sogou.xiaomi`）扩展 Hook Load。
 *
 * `FullImeListBridgeHook` 的桥监听器常驻（IME_SIDE_LIST 与 IME_HEIGHT_UNLOCK 均 `showStatus=false`），
 * 由桥内回调实时判断两个子开关各自布尔值；MIUI 底栏与剪贴板上限按各自 `SWITCH` 开关门控注册。
 */
class SogouImeExtraLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf("com.sohu.inputmethod.sogou.xiaomi")

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != "com.sohu.inputmethod.sogou.xiaomi" || target.isSystemServer) return

        // loadDex 桥常驻：不在此按开关过滤 initHook，保证运行中开启开关后仍能捕获后续 loadDex 立即生效。
        initHook(FullImeListBridgeHook(), true)

        initHook(
            MiuiBottomStyleHook(),
            HookPrefs.getBoolean(ImeExtraKeys.MIUI_BOTTOM_STYLE, false),
        )
        initHook(
            SogouClipboardLimitHook(),
            HookPrefs.getBoolean(ImeExtraKeys.SOGOU_CLIPBOARD_LIMIT, false),
        )
    }
}
