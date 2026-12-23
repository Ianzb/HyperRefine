package cn.ianzb.hyperrefine.hook.powerkeeper

import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

object GmsDozeFixKeys {
    const val MASTER = "gms_doze_fix_master"
    const val SERVER = "gms_doze_fix_server"
    const val POWERKEEPER = "gms_doze_fix_powerkeeper"

    const val TARGET_GMS = "com.google.android.gms"
    const val TARGET_SYSTEM = "system"
    const val TARGET_POWERKEEPER = "com.miui.powerkeeper"

    fun isServerEnabled(): Boolean =
        HookPrefs.getBoolean(MASTER, false) && HookPrefs.getBoolean(SERVER, false)

    fun isPowerKeeperEnabled(): Boolean =
        HookPrefs.getBoolean(MASTER, false) && HookPrefs.getBoolean(POWERKEEPER, false)
}
