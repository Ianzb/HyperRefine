package cn.ianzb.hyperrefine.hook.market

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class MarketLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(MarketKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            MarketDisableAdsHook(),
            HookPrefs.getBoolean(MarketKeys.DISABLE_ADS, false),
        )
        initHook(
            MarketDisablePackageMonitorHook(),
            MarketPackageMonitorPolicy.shouldInstallHook(
                HookPrefs.getBoolean(MarketKeys.DISABLE_PACKAGE_MONITOR, false),
            ),
        )
        initHook(
            MarketDisablePushDialogHook(),
            HookPrefs.getBoolean(MarketKeys.DISABLE_PUSH_DIALOG, false),
        )
        val updatePushEnabled = if (HookPrefs.contains(MarketKeys.DISABLE_UPDATE_PUSH)) {
            HookPrefs.getBoolean(MarketKeys.DISABLE_UPDATE_PUSH, false)
        } else {
            HookPrefs.getBoolean(MarketKeys.DISABLE_PUSH_DIALOG, false)
        }
        initHook(
            MarketDisableUpdatePushHook(),
            updatePushEnabled,
        )
        initHook(
            MarketSkipSplashHook(),
            HookPrefs.getBoolean(MarketKeys.SKIP_SPLASH, false),
        )
        initHook(
            MarketHideAppSecurityHook(),
            HookPrefs.getBoolean(MarketKeys.HIDE_APP_SECURITY, false),
        )
        initHook(
            MarketDisableCustomizeIconHook(),
            HookPrefs.getBoolean(MarketKeys.DISABLE_CUSTOMIZE_ICON, false),
        )
        initHook(
            MarketFilterTabsHook(),
            HookPrefs.getBoolean(MarketKeys.FILTER_TAB_ENABLE, false),
        )
        initHook(
            MarketForceSecurityExcellentHook(),
            HookPrefs.getBoolean(MarketKeys.FORCE_SECURITY_EXCELLENT, false),
        )

        val activeKeys = MarketDeviceSpoofPolicy.activeKeys(
            mapOf(
                MarketKeys.SPOOF_DEVICE to HookPrefs.getString(MarketKeys.SPOOF_DEVICE, ""),
                MarketKeys.SPOOF_MODEL to HookPrefs.getString(MarketKeys.SPOOF_MODEL, ""),
                MarketKeys.SPOOF_MANUFACTURER to HookPrefs.getString(MarketKeys.SPOOF_MANUFACTURER, ""),
            ),
        )
        initHook(MarketSpoofDeviceHook(activeKeys), activeKeys.isNotEmpty())
    }
}
