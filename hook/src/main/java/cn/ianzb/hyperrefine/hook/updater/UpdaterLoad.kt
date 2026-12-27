package cn.ianzb.hyperrefine.hook.updater

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class UpdaterLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(UpdaterKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            UpdaterRemoveAutoUpdateDialogHook(),
            HookPrefs.getBoolean(UpdaterKeys.REMOVE_AUTO_UPDATE_DIALOG, false),
        )
        initHook(
            UpdaterDisableOtaValidationHook(),
            HookPrefs.getBoolean(UpdaterKeys.DISABLE_OTA_VALIDATION, false),
        )
        initHook(UpdaterSotaFilterHook(), true)

        val bigVersion = HookPrefs.getString(UpdaterKeys.BIG_VERSION, "")
        val xmsVersion = HookPrefs.getString(UpdaterKeys.XMS_VERSION, "")
        val miuiVersion = HookPrefs.getString(UpdaterKeys.MIUI_VERSION, "")
        val androidVersion = HookPrefs.getString(UpdaterKeys.ANDROID_VERSION, "")
        val device = HookPrefs.getString(UpdaterKeys.DEVICE, "")
        val activeKeys = UpdaterSpoofPolicy.activeKeys(
            bigVersion = bigVersion,
            xmsVersion = xmsVersion,
            miuiVersion = miuiVersion,
            androidVersion = androidVersion,
            device = device,
        )
        initHook(UpdaterVersionSpoofHook(activeKeys), activeKeys.isNotEmpty())
    }
}
