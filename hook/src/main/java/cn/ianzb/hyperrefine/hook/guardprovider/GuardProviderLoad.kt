package cn.ianzb.hyperrefine.hook.guardprovider

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class GuardProviderLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(GuardProviderKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            DisableEnvCheckHook(),
            HookPrefs.getBoolean(GuardProviderKeys.DISABLE_ENV_CHECK, false),
        )
        initHook(
            BlockAppListUploadHook(),
            HookPrefs.getBoolean(GuardProviderKeys.BLOCK_APP_LIST_UPLOAD, false),
        )
    }
}
