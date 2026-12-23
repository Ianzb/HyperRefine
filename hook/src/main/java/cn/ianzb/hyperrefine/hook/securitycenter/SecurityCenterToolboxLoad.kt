/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.securitycenter

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys as SecurityCenterExtraKeys

/**
 * 手机管家扩展功能 Load：仅声明 `com.miui.securitycenter` 作用域，不按进程名过滤（覆盖主进程、`:ui` 与 `.remote`）。
 * - 多数 SWITCH 子键各自独立 `BaseHook` 与配置开关，关闭时不安装、DexKit 失败只影响自身 key。
 * - [SecurityCenterExtraKeys.REDIRECT_BGM_COMPONENT] 为 TEXT 文本项：常驻注册，回调实时读取字符串，空值放行。
 * - [SecurityCenterExtraKeys.BEAUTY_LIGHT] 常驻注册并在回调实时读键，关闭即恢复原门控并停止温度观察器。
 */
class SecurityCenterToolboxLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf("com.miui.securitycenter")

    override fun onPackageLoaded(target: PackageTarget) {
        // 相关功能 游戏与屏幕保持
        initHook(GameWildModeHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.SC_GAME_WILD_MODE, false))
        initHook(MacroBlacklistRemoveHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.SC_MACRO_BLACKLIST_REMOVE, false))
        initHook(GameCrosshairHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.SC_GAME_CROSSHAIR, false))
        initHook(ScreenHoldOnKeepHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.SC_SCREEN_HOLD_ON, false))

        // 相关功能 视频工具箱与画质
        initHook(VideoNewToolboxHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.SC_VIDEO_NEW_TOOLBOX, false))
        initHook(VideoMemcHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.SC_VIDEO_MEMC, false))
        initHook(VideoContourHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.SC_VIDEO_CONTOUR, false))
        initHook(VideoUltraClearHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.SC_VIDEO_ULTRA_CLEAR, false))

        // 相关功能 听声辨曲跳转（TEXT 文本配置，常驻注册）
        initHook(RedirectBgmRecognitionHook(), true)

        // 相关功能 妙享省电、气泡、杜比弹窗
        initHook(MisharePowerSaveBlockHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.MISHARE_POWER_SAVE_BLOCK, false))
        initHook(BubbleSettingsRelaxHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.BUBBLE_SETTINGS_RELAX, false))
        initHook(BubbleActiveWhitelistHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.BUBBLE_ACTIVE_WHITELIST, false))
        initHook(VideoDolbyDialogCloseHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.VIDEO_DOLBY_DIALOG_CLOSE, false))

        // 相关功能 原生应用信息入口
        initHook(AospAppInfoEntryHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.AOSP_APP_INFO_ENTRY, false))

        // 相关功能 美颜子项（智能补光需跨主进程、:ui 与 .remote 生效，常驻 + 动态读键）
        initHook(BeautyFaceUnlockHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.BEAUTY_FACE, false))
        initHook(BeautyPrivacyUnlockHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.BEAUTY_PRIVACY, false))
        initHook(BeautyPcUnlockHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.BEAUTY_PC, false))
        initHook(BeautyLightUnlockHook(), true)

        // 相关功能 温度墙、体检分数、SimLock、停用入口、支付安全
        initHook(VideoTempLimitRemoveHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.VIDEO_TEMP_LIMIT_REMOVE, false))
        initHook(LockHundredScoreHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.LOCK_HUNDRED_SCORE, false))
        initHook(SimLockMiAccountBypassHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.SIMLOCK_MI_ACCOUNT_BYPASS, false))
        initHook(AppDisableMenuEntryHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.APP_DISABLE_MENU_ENTRY, false))
        initHook(SafepayAutoScanDisableHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.SAFEPAY_AUTO_SCAN_DISABLE, false))
    }
}
