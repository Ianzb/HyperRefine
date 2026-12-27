/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.settings

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/** 设置核心 扩展功能 Load（相关功能 通知更多项由独立 [MoreNotificationPrefsLoad] 负责）。 */
class SettingsExtraCoreLoad : BaseLoad() {
    override val targetPackages: List<String> = listOf("com.android.settings")

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != SettingsExtraKeys.TARGET || target.isSystemServer) return

        initHook(
            GoogleHeaderShowHook(),
            HookPrefs.getBoolean(SettingsExtraKeys.GOOGLE_HEADER_SHOW, false),
        )
        initHook(
            WifiPasswordViewHook(),
            HookPrefs.getBoolean(SettingsExtraKeys.WIFI_PASSWORD_VIEW, false),
        )
        initHook(
            OverlayPermissionDirectHook(),
            HookPrefs.getBoolean(SettingsExtraKeys.OVERLAY_PERMISSION_DIRECT, false),
        )
        initHook(
            UnknownSourcesPermissionDirectHook(),
            HookPrefs.getBoolean(SettingsExtraKeys.UNKNOWN_SOURCES_PERMISSION_DIRECT, false),
        )
        initHook(
            LinkTurboRelaxHook(),
            HookPrefs.getBoolean(SettingsExtraKeys.LINK_TURBO_RELAX, false),
        )
        initHook(
            MoreVpnTypesHook(),
            HookPrefs.getBoolean(SettingsExtraKeys.MORE_VPN_TYPES, false),
        )
        initHook(
            DisplayEnhanceHook(SettingsExtraKeys.DISPLAY_ENHANCE_AI),
            HookPrefs.getBoolean(SettingsExtraKeys.DISPLAY_ENHANCE_AI, false),
        )
        initHook(
            DisplayEnhanceHook(SettingsExtraKeys.DISPLAY_ENHANCE_MEMC),
            HookPrefs.getBoolean(SettingsExtraKeys.DISPLAY_ENHANCE_MEMC, false),
        )
        initHook(
            DisplayEnhanceHook(SettingsExtraKeys.DISPLAY_ENHANCE_SR),
            HookPrefs.getBoolean(SettingsExtraKeys.DISPLAY_ENHANCE_SR, false),
        )
        initHook(
            DevEntryShowHook(SettingsExtraKeys.DEV_FREEZER_SHOW),
            HookPrefs.getBoolean(SettingsExtraKeys.DEV_FREEZER_SHOW, false),
        )
        initHook(
            DevEntryShowHook(SettingsExtraKeys.DEV_SPEED_MODE_SHOW),
            HookPrefs.getBoolean(SettingsExtraKeys.DEV_SPEED_MODE_SHOW, false),
        )
        initHook(
            DevEntryShowHook(SettingsExtraKeys.DEV_PEAK_FPS_SHOW),
            HookPrefs.getBoolean(SettingsExtraKeys.DEV_PEAK_FPS_SHOW, false),
        )
        initHook(
            NeverScreenTimeoutHook(),
            HookPrefs.getBoolean(SettingsExtraKeys.NEVER_SCREEN_TIMEOUT, false),
        )
    }
}
