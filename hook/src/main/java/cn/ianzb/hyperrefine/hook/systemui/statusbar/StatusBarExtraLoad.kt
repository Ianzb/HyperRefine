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

        initHook(DoubleTapSleepHook(), HookPrefs.getBoolean(StatusBarExtraKeys.DOUBLE_TAP_SLEEP, false))
        initHook(HideBeforeScreenshotHook(), HookPrefs.getBoolean(StatusBarExtraKeys.HIDE_BEFORE_SCREENSHOT, false))

        initHook(BatteryDetailHideHook(StatusBarExtraKeys.BATTERY_HIDE_ICON), HookPrefs.getBoolean(StatusBarExtraKeys.BATTERY_HIDE_ICON, false))
        initHook(BatteryDetailHideHook(StatusBarExtraKeys.BATTERY_HIDE_DIGITAL), HookPrefs.getBoolean(StatusBarExtraKeys.BATTERY_HIDE_DIGITAL, false))
        initHook(BatteryDetailHideHook(StatusBarExtraKeys.BATTERY_HIDE_PERCENT_MARK), HookPrefs.getBoolean(StatusBarExtraKeys.BATTERY_HIDE_PERCENT_MARK, false))
        initHook(BatteryDetailHideHook(StatusBarExtraKeys.BATTERY_HIDE_CHARGE), HookPrefs.getBoolean(StatusBarExtraKeys.BATTERY_HIDE_CHARGE, false))

        // 文本自定义项无条件挂载、回调实时读配置；关闭/清空文本时放行原生返回值，showStatus=false。
        initHook(MobileTypeTextCustomHook(), true)
    }
}
