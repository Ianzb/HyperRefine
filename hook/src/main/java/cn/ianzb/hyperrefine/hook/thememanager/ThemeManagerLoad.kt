package cn.ianzb.hyperrefine.hook.thememanager

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class ThemeManagerLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(ThemeManagerKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            DisableThemeAdsHook(),
            HookPrefs.getBoolean(ThemeManagerKeys.DISABLE_ADS, false),
        )
        initHook(
            AllowAnonymousDownloadMoreHook(),
            HookPrefs.getBoolean(ThemeManagerKeys.ALLOW_DOWNLOAD_MORE, false),
        )
        initHook(
            UnlockAiWallpaperHook(),
            HookPrefs.getBoolean(ThemeManagerKeys.UNLOCK_AI_WALLPAPER, false),
        )
        initHook(
            ForceVideoWallpaperLoopHook(),
            HookPrefs.getBoolean(ThemeManagerKeys.FORCE_VIDEO_WALLPAPER_LOOP, false),
        )
        initHook(
            SkipSplashHook(),
            HookPrefs.getBoolean(ThemeManagerKeys.SKIP_SPLASH, false),
        )
    }
}
