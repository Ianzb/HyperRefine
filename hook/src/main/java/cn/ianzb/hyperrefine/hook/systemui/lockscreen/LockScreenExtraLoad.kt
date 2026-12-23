/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemui.lockscreen

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class LockScreenExtraLoad : BaseLoad() {
    override val targetPackages: List<String> = listOf("com.android.systemui")

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != LockScreenExtraKeys.TARGET) return
        initHook(BleUnlockToastHideHook(), HookPrefs.getBoolean(LockScreenExtraKeys.BLE_UNLOCK_TOAST_HIDE, false))
    }
}
