package cn.ianzb.hyperrefine.hook.screenrecorder

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class ScreenRecorderLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(ScreenRecorderKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            ScreenRecorderExtendedConfigHook(),
            HookPrefs.getBoolean(ScreenRecorderKeys.EXTENDED_FPS_BITRATE, false),
        )
        initHook(
            ScreenRecorderUnlockAudioSourcesHook(),
            HookPrefs.getBoolean(ScreenRecorderKeys.UNLOCK_AUDIO_SOURCES, false),
        )
        initHook(
            ScreenRecorderSaveToMoviesHook(),
            HookPrefs.getBoolean(ScreenRecorderKeys.SAVE_TO_MOVIES, false),
        )
    }
}
