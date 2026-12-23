/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemui.controlcenter

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class ControlCenterExtraLoad : BaseLoad() {
    override val targetPackages: List<String> = listOf("com.android.systemui")

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != ControlCenterExtraKeys.TARGET) return

        initHook(
            CcStyleUnlockSystemUiHook(),
            HookPrefs.getBoolean(ControlCenterExtraKeys.STYLE_UNLOCK, false),
        )
        initHook(
            TileAutoCollapseHook(),
            HookPrefs.getBoolean(ControlCenterExtraKeys.TILE_AUTO_COLLAPSE, false),
        )
        initHook(
            ControlCenterWeatherHook(),
            HookPrefs.getBoolean(ControlCenterExtraKeys.SHOW_WEATHER, false),
        )
    }
}
