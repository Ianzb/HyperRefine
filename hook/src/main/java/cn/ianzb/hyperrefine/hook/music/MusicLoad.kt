package cn.ianzb.hyperrefine.hook.music

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class MusicLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(MusicKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(MusicAdBlockHook(), HookPrefs.getBoolean(MusicKeys.AD_BLOCKER, false))
        initHook(MusicSkipSplashHook(), HookPrefs.getBoolean(MusicKeys.SKIP_SPLASH, false))
        initHook(MusicBlockUpdateHook(), HookPrefs.getBoolean(MusicKeys.BLOCK_UPDATE, false))

        val tabKeys = listOf(
            MusicKeys.HIDE_TAB_LONG_AUDIO,
            MusicKeys.HIDE_TAB_QUICK_PLAY,
            MusicKeys.HIDE_TAB_FREE_MODE,
        ).filter { HookPrefs.getBoolean(it, false) }
        if (tabKeys.isNotEmpty()) {
            initHook(MusicHideBottomTabHook(tabKeys), true)
        }

        initHook(MusicHideMyBannerHook(), HookPrefs.getBoolean(MusicKeys.HIDE_MY_BANNER, false))
        initHook(MusicHideRecommendHook(), HookPrefs.getBoolean(MusicKeys.HIDE_MY_REC_PLAYLIST, false))
        initHook(MusicHideFavNumHook(), HookPrefs.getBoolean(MusicKeys.HIDE_FAV_NUM, false))
        initHook(MusicHideListenCountHook(), HookPrefs.getBoolean(MusicKeys.HIDE_LISTEN_COUNT, false))
    }
}
