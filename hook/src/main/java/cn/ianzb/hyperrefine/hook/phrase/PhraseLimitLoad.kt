package cn.ianzb.hyperrefine.hook.phrase

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class PhraseLimitLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(PhraseLimitKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            PhraseLimitHook(),
            HookPrefs.getBoolean(PhraseLimitKeys.UNLOCK_LIMIT, false),
        )
    }
}
