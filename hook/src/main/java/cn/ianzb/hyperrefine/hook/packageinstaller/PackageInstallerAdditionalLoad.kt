package cn.ianzb.hyperrefine.hook.packageinstaller

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class PackageInstallerAdditionalLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(PackageInstallerAdditionalKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            PackageInstallerHideStoreReviewHook(),
            HookPrefs.getBoolean(PackageInstallerAdditionalKeys.HIDE_STORE_REVIEW, false),
        )
        initHook(
            PackageInstallerMoreApkInfoHook(),
            HookPrefs.getBoolean(PackageInstallerAdditionalKeys.MORE_APK_INFO, false),
        )
        initHook(
            PackageInstallerAllowSystemAppHook(),
            HookPrefs.getBoolean(PackageInstallerAdditionalKeys.ALLOW_SYSTEM_APP, false),
        )
        initHook(
            PackageInstallerDisableIcpHintHook(),
            HookPrefs.getBoolean(PackageInstallerAdditionalKeys.DISABLE_ICP_HINT, false),
        )
        initHook(
            PackageInstallerRemoveElementHook(),
            HookPrefs.getBoolean(PackageInstallerAdditionalKeys.REMOVE_ELEMENT, false),
        )
        initHook(
            PackageInstallerDisguiseNoNetworkHook(),
            HookPrefs.getBoolean(PackageInstallerAdditionalKeys.DISGUISE_NO_NETWORK, false),
        )
        initHook(
            PackageInstallerCustomInstallSourceHook(),
            HookPrefs.getString(PackageInstallerAdditionalKeys.CUSTOM_INSTALL_SOURCE, "0") != "0",
        )
    }
}
