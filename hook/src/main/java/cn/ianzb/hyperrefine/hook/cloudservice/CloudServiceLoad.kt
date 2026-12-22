package cn.ianzb.hyperrefine.hook.cloudservice

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class CloudServiceLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(CloudServiceKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            CompleteAppDataSyncHook(),
            HookPrefs.getBoolean(CloudServiceKeys.COMPLETE_APP_DATA_SYNC, false),
        )
    }
}
