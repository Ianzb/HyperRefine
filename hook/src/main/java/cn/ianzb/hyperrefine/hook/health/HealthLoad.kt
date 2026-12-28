package cn.ianzb.hyperrefine.hook.health

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class HealthLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(HealthKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            HealthDisableSplashAdHook(),
            HookPrefs.getBoolean(HealthKeys.DISABLE_SPLASH_AD, false),
        )
        initHook(
            HealthFocusNotifyWhitelistHook(),
            HookPrefs.getBoolean(HealthKeys.FOCUS_NOTIFY_ALL_APPS, false),
        )
        initHook(
            HealthWatchFaceTrialHook(),
            HookPrefs.getBoolean(HealthKeys.REMOVE_WATCH_FACE_TRIAL, false),
        )
    }
}
