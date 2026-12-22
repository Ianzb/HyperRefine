package cn.ianzb.hyperrefine.hook.contacts

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class ContactsLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(ContactsKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            BlockBusinessHallAdsHook(),
            HookPrefs.getBoolean(ContactsKeys.BLOCK_BUSINESS_HALL_ADS, false),
        )
    }
}
