package cn.ianzb.hyperrefine.hook.mishare

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/** 小米互传目标 Load。 */
class MiShareLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(MiShareKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != MiShareKeys.TARGET_PACKAGE) return
        initHook(
            NoAutoTurnOffHook(),
            HookPrefs.getBoolean(MiShareKeys.NO_AUTO_TURN_OFF, false),
        )
    }
}
