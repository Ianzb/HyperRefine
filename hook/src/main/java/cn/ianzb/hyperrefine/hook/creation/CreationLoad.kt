package cn.ianzb.hyperrefine.hook.creation

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class CreationLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(CreationKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            CreationUnlockPhoneHook(),
            HookPrefs.getBoolean(CreationKeys.UNLOCK_PHONE, false),
        )
    }
}
