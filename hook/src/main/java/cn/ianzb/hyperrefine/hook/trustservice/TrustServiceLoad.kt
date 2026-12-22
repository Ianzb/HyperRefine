package cn.ianzb.hyperrefine.hook.trustservice

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/** 信任服务目标 Load。 */
class TrustServiceLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(TrustServiceKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            TrustServiceDisableMrmHook(),
            HookPrefs.getBoolean(TrustServiceKeys.DISABLE_MRM, false),
        )
    }
}
