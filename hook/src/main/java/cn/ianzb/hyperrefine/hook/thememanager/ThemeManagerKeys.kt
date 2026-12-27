package cn.ianzb.hyperrefine.hook.thememanager

object ThemeManagerKeys {
    const val TARGET_PACKAGE = "com.android.thememanager"
    const val PREFIX = "b3_thememanager_"

    const val DISABLE_ADS = PREFIX + "disable_ads"
    const val ALLOW_DOWNLOAD_MORE = PREFIX + "allow_download_more"
    const val UNLOCK_AI_WALLPAPER = PREFIX + "unlock_ai_wallpaper"
    const val FORCE_VIDEO_WALLPAPER_LOOP = PREFIX + "force_video_wallpaper_loop"
    const val SKIP_SPLASH = PREFIX + "skip_splash"

    val ALL = listOf(
        DISABLE_ADS,
        ALLOW_DOWNLOAD_MORE,
        UNLOCK_AI_WALLPAPER,
        FORCE_VIDEO_WALLPAPER_LOOP,
        SKIP_SPLASH,
    )
}
