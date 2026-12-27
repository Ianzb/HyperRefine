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
import cn.ianzb.hyperrefine.hook.lbe.LbeClipboardToastHook
import cn.ianzb.hyperrefine.hook.lbe.LbeKeys
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys as SecurityCenterExtraKeys

/**
 * 手机管家扩展规则 Load（目标 `com.miui.securitycenter`）。
 *
 * 不限定 `target.processName`，允许 `:ui` 等子进程同样挂载；每条 `BaseHook` 独立对应一个开关，
 * 由 `BaseLoad` 独立执行 DexKit/init 与状态上报，互不因兄弟锚点失败而连带失败。
 */
class SecurityCenterExtraLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf("com.miui.securitycenter")

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(HomeSimplifyHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.HOME_SIMPLIFY, false))
        initHook(AppMoreDetailsHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.APP_MORE_DETAILS, false))

        initHook(BatteryHealthHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.BATTERY_HEALTH, false))
        initHook(BatteryMoreInfoHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.BATTERY_MORE_INFO, false))

        initHook(PowerDetailDataHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.POWER_DETAIL_DATA, false))

        initHook(
            BatteryLowTempEnduranceHook(),
            HookPrefs.getBoolean(SecurityCenterExtraKeys.BATTERY_LOW_TEMP_ENDURANCE, false),
        )
        initHook(
            BatterySmartChargeUnlockHook(),
            HookPrefs.getBoolean(SecurityCenterExtraKeys.BATTERY_SMART_CHARGE_UNLOCK, false),
        )
        initHook(
            BatterySuperWirelessHook(),
            HookPrefs.getBoolean(SecurityCenterExtraKeys.BATTERY_SUPER_WIRELESS, false),
        )
        initHook(
            BatterySaverHapticHook(),
            HookPrefs.getBoolean(SecurityCenterExtraKeys.BATTERY_SAVER_HAPTIC, false),
        )
        initHook(
            BatterySaverLockFpsHook(),
            HookPrefs.getBoolean(SecurityCenterExtraKeys.BATTERY_SAVER_LOCK_FPS, false),
        )

        initHook(AppRestrictRelaxHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.APP_RESTRICT_RELAX, false))
        // 下拉选默认项（"0"）时 Hook 常驻、回调内实时读取并直接放行，改选项即时生效。
        initHook(AppDefaultSortHook(), true)

        initHook(
            UsbInstallBypassVerifyHook(),
            HookPrefs.getBoolean(SecurityCenterExtraKeys.USB_INSTALL_BYPASS_VERIFY, false),
        )
        initHook(
            UsbInstallDisableInterceptHook(),
            HookPrefs.getBoolean(SecurityCenterExtraKeys.USB_INSTALL_DISABLE_INTERCEPT, false),
        )

        initHook(
            LowBatteryDialogHideHook(),
            HookPrefs.getBoolean(SecurityCenterExtraKeys.SC_LOW_BATTERY_DIALOG_HIDE, false),
        )
        initHook(
            SimlockSuccessFinishHook(),
            HookPrefs.getBoolean(SecurityCenterExtraKeys.SC_SIMLOCK_SUCCESS_FINISH, false),
        )
        initHook(
            PrivacyBlurLockHook(),
            HookPrefs.getBoolean(SecurityCenterExtraKeys.SC_PRIVACY_BLUR_LOCK, false),
        )
        // 常驻安装、回调内实时读键：开关切换即时生效，关闭即恢复原判断且不残留系统设置写入。
        initHook(PermissionUseTipHideHook(), true)
        initHook(MaliciousAppNotifyBlockHook(), true)

        initHook(RootCheckDisableHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.SC_ROOT_CHECK_DISABLE, false))
        initHook(
            RootedEnvCheckDisableHook(),
            HookPrefs.getBoolean(SecurityCenterExtraKeys.SC_ROOTED_ENV_CHECK_DISABLE, false),
        )

        val skipCountdownEnabled = HookPrefs.getBoolean(SecurityCenterExtraKeys.SC_SKIP_COUNTDOWN, false)
        initHook(SkipCountdownHook(), skipCountdownEnabled)
        initHook(
            SkipWarningDirectHook(),
            skipCountdownEnabled && HookPrefs.getBoolean(SecurityCenterExtraKeys.SC_SKIP_WARNING_DIRECT, false),
        )

        initHook(RemoveGameToastHook(), HookPrefs.getBoolean(SecurityCenterExtraKeys.SC_GAME_TOAST_REMOVE, false))

        initHook(
            SecuritySkipSplashHook(),
            HookPrefs.getBoolean(SecurityCenterExtraKeys.SC_SKIP_SPLASH, false),
        )
        initHook(
            SecurityClickIconOpenHook(),
            HookPrefs.getBoolean(SecurityCenterExtraKeys.SC_CLICK_ICON_OPEN, false),
        )
        initHook(
            SecurityLinkStartAutoApproveHook(),
            HookPrefs.getBoolean(SecurityCenterExtraKeys.SC_LINK_START_AUTO_APPROVE, false),
        )
        initHook(
            HomeCommonSimplifyHook(),
            HookPrefs.getBoolean(SecurityCenterExtraKeys.SC_HIDE_HOME_COMMON, false),
        )
        initHook(
            SecurityHideRedDotHook(),
            HookPrefs.getBoolean(SecurityCenterExtraKeys.SC_HIDE_HOME_RED_DOT, false),
        )
        initHook(
            SecurityRemoveReportHook(),
            HookPrefs.getBoolean(SecurityCenterExtraKeys.SC_REMOVE_REPORT, false),
        )
        initHook(
            SecurityDisableRiskScanHook(),
            HookPrefs.getBoolean(SecurityCenterExtraKeys.SC_DISABLE_RISK_SCAN, false),
        )
        initHook(
            LbeClipboardToastHook(),
            HookPrefs.getBoolean(LbeKeys.TOAST_CLIPBOARD_USAGE, false),
        )
    }
}
