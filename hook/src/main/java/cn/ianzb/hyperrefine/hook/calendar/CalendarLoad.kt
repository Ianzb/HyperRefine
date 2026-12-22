package cn.ianzb.hyperrefine.hook.calendar

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class CalendarLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(CalendarKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            UnlockSubscriptionHook(),
            HookPrefs.getBoolean(CalendarKeys.UNLOCK_SUBSCRIPTION, false),
        )
    }
}
