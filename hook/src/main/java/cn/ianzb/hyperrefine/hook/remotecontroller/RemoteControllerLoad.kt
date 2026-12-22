package cn.ianzb.hyperrefine.hook.remotecontroller

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class RemoteControllerLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(RemoteControllerKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            DisableAdsHook(),
            HookPrefs.getBoolean(RemoteControllerKeys.DISABLE_ADS, false),
        )
    }
}
