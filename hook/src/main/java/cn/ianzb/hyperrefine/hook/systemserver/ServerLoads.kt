/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemserver

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.systemserver.SystemServerExtraKeys as SystemServerExtraKeys

/**
 * 剪贴板与应用链接开关集合（作用域 system / system_server）。
 * CLIPBOARD_BG_WHITELIST_PACKAGES 仅由白名单 Hook 内部消费，不单独注册。
 */
class ClipboardServerExtraLoad : BaseLoad() {
    override val targetPackages: List<String> = listOf("system")

    override fun onPackageLoaded(target: PackageTarget) {
        if (!target.isSystemServer) return
        initHook(ClipboardToastHook(), HookPrefs.getBoolean(SystemServerExtraKeys.CLIPBOARD_TOAST_BLOCK, false))
        initHook(AppLinkVerifyHook(), HookPrefs.getBoolean(SystemServerExtraKeys.APP_LINK_VERIFY_BYPASS, false))
        initHook(
            ClipboardBgWhitelistHook(),
            HookPrefs.getBoolean(SystemServerExtraKeys.CLIPBOARD_BG_WHITELIST_ENABLE, false),
        )
    }
}

/** 分享/打开方式/文本菜单清理与系统提醒、组合键截图延迟集合。 */
class MenuAndNotifyExtraLoad : BaseLoad() {
    override val targetPackages: List<String> = listOf("system")

    override fun onPackageLoaded(target: PackageTarget) {
        if (!target.isSystemServer) return
        initHook(
            CleanMenuHook(SystemServerExtraKeys.CLEAN_SHARE_MENU, AppMenuKind.SHARE),
            HookPrefs.getBoolean(SystemServerExtraKeys.CLEAN_SHARE_MENU, false),
        )
        initHook(
            CleanMenuHook(SystemServerExtraKeys.CLEAN_OPEN_MENU, AppMenuKind.OPEN),
            HookPrefs.getBoolean(SystemServerExtraKeys.CLEAN_OPEN_MENU, false),
        )
        initHook(
            CleanMenuHook(SystemServerExtraKeys.CLEAN_PROCESS_TEXT_MENU, AppMenuKind.PROCESS_TEXT),
            HookPrefs.getBoolean(SystemServerExtraKeys.CLEAN_PROCESS_TEXT_MENU, false),
        )
        initHook(OverlayNotificationHook(), HookPrefs.getBoolean(SystemServerExtraKeys.OVERLAY_NOTIFICATION_BLOCK, false))
        initHook(QuickScreenshotHook(), HookPrefs.getBoolean(SystemServerExtraKeys.SCREENSHOT_CHORD_NO_DELAY, false))
    }
}

/** system_server 音量相关下拉项（showStatus=false，常驻挂载并在回调内实时读取选项）。 */
class AudioServerExtraLoad : BaseLoad() {
    override val targetPackages: List<String> = listOf("system")

    override fun onPackageLoaded(target: PackageTarget) {
        if (!target.isSystemServer) return
        initHook(SafeVolumeModeHook(), true)
        initHook(DefaultVolumeStreamHook(), true)
    }
}

/** 包安装限制放宽与商店/下载链接跳转放宽集合（各子开关独立挂载与上报）。 */
class PackageMgmtExtraLoad : BaseLoad() {
    override val targetPackages: List<String> = listOf("system")

    override fun onPackageLoaded(target: PackageTarget) {
        if (!target.isSystemServer) return
        initHook(LowApiBypassHook(), HookPrefs.getBoolean(SystemServerExtraKeys.PMS_BYPASS_LOW_API, false))
        initHook(AllowSystemUpdateHook(), HookPrefs.getBoolean(SystemServerExtraKeys.PMS_ALLOW_SYSTEM_UPDATE, false))
        initHook(DisablePersistentHook(), HookPrefs.getBoolean(SystemServerExtraKeys.PMS_DISABLE_PERSISTENT, false))
        initHook(CorePatchMinSdkHook(), HookPrefs.getBoolean(SystemServerExtraKeys.CORE_PATCH_BYPASS_MIN_SDK, false))
        initHook(
            CorePatchDeveloperVerificationHook(),
            HookPrefs.getBoolean(SystemServerExtraKeys.CORE_PATCH_DISABLE_DEVELOPER_VERIFICATION, false),
        )
        initHook(
            CorePatchHyperOsAdbInstallHook(),
            HookPrefs.getBoolean(SystemServerExtraKeys.CORE_PATCH_DISABLE_HYPEROS_ADB_INSTALL, false),
        )
        initHook(ForceMiStoreBypassHook(), HookPrefs.getBoolean(SystemServerExtraKeys.FORCE_MI_STORE_BYPASS, false))
        initHook(MarketDetailMiniHook(), HookPrefs.getBoolean(SystemServerExtraKeys.MARKET_OPEN_FREEFORM, false))
        initHook(ForceDownloadUiBypassHook(), HookPrefs.getBoolean(SystemServerExtraKeys.FORCE_DOWNLOADUI_BYPASS, false))
    }
}

/** 应用预加载拦截与链式启动检测绕过集合。 */
class PreloadWakeExtraLoad : BaseLoad() {
    override val targetPackages: List<String> = listOf("system")

    override fun onPackageLoaded(target: PackageTarget) {
        if (!target.isSystemServer) return
        initHook(DisableAppPreloadHook(), HookPrefs.getBoolean(SystemServerExtraKeys.DISABLE_APP_PRELOAD, false))
        initHook(BypassWakePathHook(), HookPrefs.getBoolean(SystemServerExtraKeys.BYPASS_WAKE_PATH, false))
    }
}
