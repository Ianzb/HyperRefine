package cn.ianzb.hyperrefine.hook.screenshot

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarExtraKeys

class ScreenshotLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(ScreenshotKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            ScreenshotCropMinLimitHook(),
            HookPrefs.getBoolean(ScreenshotKeys.REMOVE_CROP_MIN_LIMIT, false),
        )
        initHook(
            ScreenshotClipboardHook(),
            HookPrefs.getBoolean(ScreenshotKeys.UNLOCK_CLIPBOARD_COPY, false),
        )
        initHook(
            ScreenshotPrivacyMarkingHook(),
            HookPrefs.getBoolean(ScreenshotKeys.UNLOCK_PRIVACY_MARKING, false),
        )
        initHook(
            ScreenshotKeepOriginalHook(),
            HookPrefs.getBoolean(ScreenshotKeys.KEEP_ORIGINAL_ON_EDIT, false),
        )
        initHook(
            ScreenshotSavePathHook(),
            HookPrefs.getBoolean(ScreenshotKeys.SAVE_TO_PICTURES, false),
        )
        val shellDeviceCode = ScreenshotShellDeviceCodePolicy.sanitize(
            HookPrefs.getString(ScreenshotKeys.SHELL_DEVICE_CODE, ""),
        )
        initHook(ScreenshotShellDeviceCodeHook(), shellDeviceCode != null)
        initHook(
            ScreenshotHideStatusBarHook(),
            HookPrefs.getBoolean(StatusBarExtraKeys.HIDE_BEFORE_SCREENSHOT, false),
        )
    }
}
