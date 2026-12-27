/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemui.notification

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class NotificationExtraLoad : BaseLoad() {
    override val targetPackages: List<String> = listOf("com.android.systemui")

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != NotificationExtraKeys.TARGET) return

        initHook(ChannelMenuRedirectHook(), HookPrefs.getBoolean(NotificationExtraKeys.CHANNEL_MENU_REDIRECT, false))
        initHook(NotificationFreeformSlideHook(), HookPrefs.getBoolean(NotificationExtraKeys.FREE_FORM_SLIDE, false))

        // 两个静音子开关各自独立 BaseHook 与独立键状态上报。
        initHook(AlertBuzzSuppressHook(NotificationExtraKeys.SCREEN_ON_SILENT), HookPrefs.getBoolean(NotificationExtraKeys.SCREEN_ON_SILENT, false))
        initHook(AlertBuzzSuppressHook(NotificationExtraKeys.ZEN_SOUND_FIX), HookPrefs.getBoolean(NotificationExtraKeys.ZEN_SOUND_FIX, false))

        // DEFAULT_EXPAND_PACKAGES 与 HEADS_UP_COLLAPSE_DELAY 为主开关的值参数，不单独建 BaseHook。
        initHook(DefaultExpandNotificationHook(), HookPrefs.getBoolean(NotificationExtraKeys.DEFAULT_EXPAND, false))
        initHook(HeadsUpAutoCollapseHook(), HookPrefs.getBoolean(NotificationExtraKeys.HEADS_UP_AUTO_COLLAPSE, false))

        initHook(
            MediaCustomActionsUnlockHook(),
            HookPrefs.getBoolean(NotificationExtraKeys.MEDIA_CUSTOM_ACTIONS_UNLOCK, false),
        )

        // AUTO_EXPAND_IGNORE_FOCUS 为 AUTO_EXPAND 首条模式的子值，不单独挂载。
        initHook(
            AutoExpandNotificationHook(),
            HookPrefs.getString(NotificationExtraKeys.AUTO_EXPAND, NotificationExtraKeys.AUTO_EXPAND_DEFAULT) !=
                NotificationExtraKeys.AUTO_EXPAND_DEFAULT,
        )
        initHook(
            PinAppNotificationsHook(),
            HookPrefs.getBoolean(NotificationExtraKeys.PINNED_APPS_ENABLED, false),
        )
        val whitelistEnabled = HookPrefs.getBoolean(NotificationExtraKeys.DISABLE_WHITELIST, false)
        initHook(
            NotificationWhitelistHook(),
            NotificationWhitelistPolicy.shouldMount(whitelistEnabled) {
                isInternationalBuild(target.classLoader)
            },
        )
    }
}
