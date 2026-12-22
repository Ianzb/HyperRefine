package cn.ianzb.hyperrefine.hook.nfc

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class NfcLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(NfcKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(DisableSoundHook(), HookPrefs.getBoolean(NfcKeys.DISABLE_SOUND, false))
    }
}
