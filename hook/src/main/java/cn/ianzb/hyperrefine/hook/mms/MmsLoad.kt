package cn.ianzb.hyperrefine.hook.mms

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class MmsLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(MmsKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(DisableAdHook(), HookPrefs.getBoolean(MmsKeys.DISABLE_AD, false))
        initHook(OldDeviceHook(), HookPrefs.getBoolean(MmsKeys.OLD_DEVICE, false))
        initHook(
            AutoCopyVerificationCodeHook(),
            HookPrefs.getBoolean(MmsKeys.AUTO_COPY_VERIFICATION_CODE, false),
        )
    }
}
