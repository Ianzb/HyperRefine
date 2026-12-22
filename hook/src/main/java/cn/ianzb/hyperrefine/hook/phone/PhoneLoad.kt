package cn.ianzb.hyperrefine.hook.phone

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class PhoneLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(PhoneKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(NetworkModeMenuHook(), HookPrefs.getBoolean(PhoneKeys.NETWORK_MODE_MENU, false))
        initHook(SmartDualSimHook(), HookPrefs.getBoolean(PhoneKeys.SMART_DUAL_SIM, false))
        initHook(
            ViceSlotVolteDataHook(),
            HookPrefs.getBoolean(PhoneKeys.VICE_SLOT_VOLTE_DATA, false),
        )
        initHook(
            VoiceLinkUnlockHook(),
            HookPrefs.getBoolean(PhoneKeys.UNLOCK_VOICE_LINK, false),
        )
    }
}
