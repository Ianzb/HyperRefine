package cn.ianzb.hyperrefine.hook.camera

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/**
 * 相机进程 hook 注册入口。
 */
class CameraLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(CameraKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        val customWatermark = HookPrefs.getBoolean(CameraKeys.CUSTOM_WATERMARK_ENABLE, false)
        val forceCloudWatermark = HookPrefs.getBoolean(CameraKeys.FORCE_CLOUD_WATERMARK, false)
        val ultraQuality = HookPrefs.getBoolean(CameraKeys.UNLOCK_ULTRA_QUALITY, false)
        val labOptions = HookPrefs.getBoolean(CameraKeys.ENABLE_LAB, false)
        val eyeTracking = HookPrefs.getBoolean(CameraKeys.UNLOCK_EYE_TRACKING, false)

        initHook(CustomWatermarkHook(), customWatermark)
        initHook(ForceCloudWatermarkHook(), forceCloudWatermark)
        initHook(UnlockUltraQualityHook(), ultraQuality)
        initHook(EnableLabOptionsHook(), labOptions)
        // 眼部追踪解锁依赖实验室总开关，两者同时开启时才安装。
        initHook(UnlockEyeTrackingHook(), labOptions && eyeTracking)
    }
}
