/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class StatusBarExtraLoad : BaseLoad() {
    override val targetPackages: List<String> = listOf("com.android.systemui")

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != StatusBarExtraKeys.TARGET) return

        val singleTap = HookPrefs.getString(StatusBarExtraKeys.SINGLE_TAP_ACTION, StatusBarExtraKeys.ACTION_DEFAULT)
        val doubleTap = HookPrefs.getString(StatusBarExtraKeys.DOUBLE_TAP_ACTION, StatusBarExtraKeys.ACTION_DEFAULT)
        initHook(
            StatusBarTapActionHook(),
            singleTap != StatusBarExtraKeys.ACTION_DEFAULT || doubleTap != StatusBarExtraKeys.ACTION_DEFAULT,
        )
        initHook(HideBeforeScreenshotHook(), HookPrefs.getBoolean(StatusBarExtraKeys.HIDE_BEFORE_SCREENSHOT, false))

        val batteryDetailKeys = BatteryDetailPolicy.keys.filter { HookPrefs.getBoolean(it, false) }
        if (batteryDetailKeys.isNotEmpty()) {
            initHook(BatteryDetailHideHook(batteryDetailKeys), true)
        }

        // 文本自定义项无条件挂载、回调实时读配置；关闭/清空文本时放行原生返回值，showStatus=false。
        initHook(MobileTypeTextCustomHook(), true)
    }
}
