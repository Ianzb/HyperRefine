package cn.ianzb.hyperrefine.hook.settings

import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

object DeviceNameBypassKeys {
    const val MASTER = "device_name_bypass_master"
    const val SETTINGS_SIDE = "device_name_bypass_settings"
    const val SERVER_SIDE = "device_name_bypass_server"

    const val TARGET_SETTINGS = "com.android.settings"
    const val TARGET_SYSTEM = "system"

    fun isSettingsEnabled(): Boolean =
        HookPrefs.getBoolean(MASTER, false) && HookPrefs.getBoolean(SETTINGS_SIDE, false)

    fun isServerEnabled(): Boolean =
        HookPrefs.getBoolean(MASTER, false) && HookPrefs.getBoolean(SERVER_SIDE, false)
}
