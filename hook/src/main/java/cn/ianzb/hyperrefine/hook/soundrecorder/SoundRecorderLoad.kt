package cn.ianzb.hyperrefine.hook.soundrecorder

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class SoundRecorderLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(SoundRecorderKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            UnlockRecordingSceneHook(),
            HookPrefs.getBoolean(SoundRecorderKeys.UNLOCK_RECORDING_SCENE, false),
        )
    }
}
