package cn.ianzb.hyperrefine.hook.aivision

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class AiVisionLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(AiVisionKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            AiCaptionsHook(),
            HookPrefs.getBoolean(AiVisionKeys.FORCE_CAPTIONS, false),
        )
        initHook(
            SplitTranslationHook(),
            HookPrefs.getBoolean(AiVisionKeys.UNLOCK_SPLIT_TRANSLATION, false),
        )
    }
}
