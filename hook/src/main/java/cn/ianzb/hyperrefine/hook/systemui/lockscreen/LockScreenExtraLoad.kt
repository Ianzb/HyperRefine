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
import cn.ianzb.hyperrefine.hook.systemui.controlcenter.ControlCenterExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.HideCarrierHdHook
import cn.ianzb.hyperrefine.hook.systemui.statusbar.HideCarrierLabelHook

class LockScreenExtraLoad : BaseLoad() {
    override val targetPackages: List<String> = listOf("com.android.systemui")

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != LockScreenExtraKeys.TARGET) return
        initHook(BleUnlockToastHideHook(), HookPrefs.getBoolean(LockScreenExtraKeys.BLE_UNLOCK_TOAST_HIDE, false))
        val carrierKeys = listOf(
            LockScreenExtraKeys.HIDE_CARRIER_SIM1,
            LockScreenExtraKeys.HIDE_CARRIER_SIM2,
            ControlCenterExtraKeys.HIDE_CARRIER_SIM1,
            ControlCenterExtraKeys.HIDE_CARRIER_SIM2,
        ).filter { HookPrefs.getBoolean(it, false) }
        if (carrierKeys.isNotEmpty()) {
            initHook(HideCarrierLabelHook(), true)
        }
        initHook(
            HideCarrierHdHook(),
            HookPrefs.getBoolean(ControlCenterExtraKeys.HIDE_CARRIER_HD, false),
        )
        initHook(
            KeepStartContainerHook(),
            HookPrefs.getBoolean(LockScreenExtraKeys.KEEP_START_CONTAINER, false),
        )
    }
}
