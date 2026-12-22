package cn.ianzb.hyperrefine.hook.voicetrigger

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class VoiceTriggerLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(VoiceTriggerKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            VoiceTriggerHook(),
            HookPrefs.getBoolean(VoiceTriggerKeys.BYPASS_LEGAL_CHECK, false),
        )
    }
}
