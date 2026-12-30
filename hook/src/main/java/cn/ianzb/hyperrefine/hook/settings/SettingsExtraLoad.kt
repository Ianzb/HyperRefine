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

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.browser.BrowserKeys
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.systemui.controlcenter.ControlCenterExtraKeys

/**
 * 设置（`com.android.settings`）扩展功能 Load（设置侧新增项统一入口，主会话注册）。
 *
 * `A11Y_WHITELIST` 是值型 `PACKAGE_LIST`，由 `AccessibilityAutoGrantHook` 内部消费，不单独建 BaseHook。
 */
class SettingsExtraLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf("com.android.settings")

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != "com.android.settings" || target.isSystemServer) return

        initHook(
            ControlCenterStyleSettingsHook(),
            HookPrefs.getBoolean(ControlCenterExtraKeys.STYLE_UNLOCK, false),
        )
        initHook(
            DeviceNameBypassSettingsHook(),
            DeviceNameBypassKeys.isSettingsEnabled(),
        )

        initHook(
            SettingsEntryUnlockHook(
                SettingsExtraKeys.ENTRY_AUTO_UI_MODE,
                "com.android.settings.utils.SettingsFeatures",
                "shouldShowAutoUIModeSetting",
                emptyArray(),
            ),
            HookPrefs.getBoolean(SettingsExtraKeys.ENTRY_AUTO_UI_MODE, false),
        )
        initHook(
            SettingsEntryUnlockHook(
                SettingsExtraKeys.ENTRY_NOVELTY_HAPTIC,
                "com.android.settings.utils.SettingsFeatures",
                "isNoveltyHaptic",
                emptyArray(),
            ),
            HookPrefs.getBoolean(SettingsExtraKeys.ENTRY_NOVELTY_HAPTIC, false),
        )
        initHook(
            SettingsEntryUnlockHook(
                SettingsExtraKeys.ENTRY_HYPER_AI,
                "com.android.settings.InternalDeviceUtils",
                "isAiSupported",
                arrayOf(Context::class.java),
            ),
            HookPrefs.getBoolean(SettingsExtraKeys.ENTRY_HYPER_AI, false),
        )

        initHook(
            RouterDefaultBrowserHook(),
            HookPrefs.getBoolean(BrowserKeys.ROUTER_SETTINGS, true) &&
                HookPrefs.getBoolean(BrowserKeys.INTENT_INTERCEPT, true) &&
                HookPrefs.getBoolean(BrowserKeys.MASTER, false),
        )
        initHook(
            AccessibilityDirectPageHook(),
            HookPrefs.getBoolean(SettingsExtraKeys.A11Y_DIRECT_PAGE, false),
        )
        initHook(
            AccessibilityAutoGrantHook(),
            HookPrefs.getBoolean(SettingsExtraKeys.A11Y_AUTO_GRANT, false),
        )
        initHook(
            OtgKeepAliveHook(),
            HookPrefs.getBoolean(SettingsExtraKeys.OTG_KEEP_ALIVE, false),
        )
    }
}
