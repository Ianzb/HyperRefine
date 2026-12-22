package cn.ianzb.hyperrefine.hook.quicksearch

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class QuickSearchLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(QuickSearchKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            OpenInDefaultBrowserHook(),
            HookPrefs.getBoolean(QuickSearchKeys.OPEN_IN_DEFAULT_BROWSER, false),
        )
    }
}
