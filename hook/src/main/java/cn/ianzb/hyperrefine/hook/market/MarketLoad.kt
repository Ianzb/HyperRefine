package cn.ianzb.hyperrefine.hook.market

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class MarketLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(MarketKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            B3DisableAdsHook(),
            HookPrefs.getBoolean(MarketKeys.DISABLE_ADS, false),
        )
        initHook(
            B3DisablePackageMonitorHook(),
            MarketPackageMonitorPolicy.shouldInstallHook(
                HookPrefs.getBoolean(MarketKeys.DISABLE_PACKAGE_MONITOR, false),
            ),
        )
        initHook(
            B3DisablePushDialogHook(),
            HookPrefs.getBoolean(MarketKeys.DISABLE_PUSH_DIALOG, false),
        )
        initHook(
            B3ForceSecurityExcellentHook(),
            HookPrefs.getBoolean(MarketKeys.FORCE_SECURITY_EXCELLENT, false),
        )

        val activeKeys = MarketDeviceSpoofPolicy.activeKeys(
            mapOf(
                MarketKeys.SPOOF_DEVICE to HookPrefs.getString(MarketKeys.SPOOF_DEVICE, ""),
                MarketKeys.SPOOF_MODEL to HookPrefs.getString(MarketKeys.SPOOF_MODEL, ""),
                MarketKeys.SPOOF_MANUFACTURER to HookPrefs.getString(MarketKeys.SPOOF_MANUFACTURER, ""),
            ),
        )
        initHook(B3SpoofDeviceHook(activeKeys), activeKeys.isNotEmpty())
    }
}
