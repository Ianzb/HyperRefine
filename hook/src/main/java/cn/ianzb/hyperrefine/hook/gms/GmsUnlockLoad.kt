package cn.ianzb.hyperrefine.hook.gms

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class GmsUnlockLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(GmsUnlockKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            GmsFeatureUnlockHook(),
            HookPrefs.getBoolean(GmsUnlockKeys.UNLOCK_FEATURES, false),
        )
    }
}
