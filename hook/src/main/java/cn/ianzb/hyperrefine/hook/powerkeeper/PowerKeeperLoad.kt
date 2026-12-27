package cn.ianzb.hyperrefine.hook.powerkeeper

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class PowerKeeperLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(PowerKeeperKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            CustomRefreshRateHook(),
            HookPrefs.getBoolean(PowerKeeperKeys.CUSTOM_REFRESH_RATE, false),
        )
        initHook(
            LockMaxFpsHook(),
            HookPrefs.getBoolean(PowerKeeperKeys.LOCK_MAX_FPS, false),
        )
        initHook(
            DisableGetDisplayCtrlCodeHook(),
            HookPrefs.getBoolean(PowerKeeperKeys.DISABLE_GET_DISPLAY_CTRL_CODE, false),
        )
        initHook(
            DontKillAppsHook(),
            HookPrefs.getBoolean(PowerKeeperKeys.DONT_KILL_APPS, false),
        )
        initHook(
            PreventBatteryWhitelistHook(),
            HookPrefs.getBoolean(PowerKeeperKeys.PREVENT_BATTERY_WHITELIST, false),
        )
        initHook(
            BlockRevertBatteryPolicyHook(),
            HookPrefs.getBoolean(PowerKeeperKeys.BLOCK_REVERT_BATTERY_POLICY, false),
        )
        initHook(
            GmsBackgroundRunningHook(),
            HookPrefs.getBoolean(PowerKeeperKeys.GMS_BG_RUNNING, false),
        )
    }
}
