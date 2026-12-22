package cn.ianzb.hyperrefine.hook.analytics

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class AnalyticsLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(AnalyticsKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            BlockAnalyticsUploadHook(),
            HookPrefs.getBoolean(AnalyticsKeys.BLOCK_UPLOAD, false),
        )
    }
}
