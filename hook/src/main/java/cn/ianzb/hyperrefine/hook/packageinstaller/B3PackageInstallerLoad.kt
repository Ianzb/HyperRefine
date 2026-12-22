package cn.ianzb.hyperrefine.hook.packageinstaller

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class B3PackageInstallerLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(B3PackageInstallerKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            B3HideStoreReviewHook(),
            HookPrefs.getBoolean(B3PackageInstallerKeys.HIDE_STORE_REVIEW, false),
        )
        initHook(
            B3MoreApkInfoHook(),
            HookPrefs.getBoolean(B3PackageInstallerKeys.MORE_APK_INFO, false),
        )
        initHook(
            B3AllowSystemAppHook(),
            HookPrefs.getBoolean(B3PackageInstallerKeys.ALLOW_SYSTEM_APP, false),
        )
        initHook(
            B3DisableIcpHintHook(),
            HookPrefs.getBoolean(B3PackageInstallerKeys.DISABLE_ICP_HINT, false),
        )
    }
}
