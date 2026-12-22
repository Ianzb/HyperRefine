package cn.ianzb.hyperrefine.hook.carlink

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/** CarLink 目标 Load。 */
class CarLinkLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(CarLinkKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != CarLinkKeys.TARGET_PACKAGE) return
        initHook(
            AddExperienceAppsHook(),
            HookPrefs.getBoolean(CarLinkKeys.EXPERIENCE_APPS_ENABLE, false),
        )
        initHook(
            PreferPhoneMapHook(),
            HookPrefs.getBoolean(CarLinkKeys.PREFER_PHONE_MAP, false),
        )
    }
}
