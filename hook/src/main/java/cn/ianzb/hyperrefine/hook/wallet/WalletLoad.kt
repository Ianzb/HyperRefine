package cn.ianzb.hyperrefine.hook.wallet

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class WalletLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(WalletKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            DisableSplashAdHook(),
            HookPrefs.getBoolean(WalletKeys.DISABLE_SPLASH_AD, false),
        )
    }
}
