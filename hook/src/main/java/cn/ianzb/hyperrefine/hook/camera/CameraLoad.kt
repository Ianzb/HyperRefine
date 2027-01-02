package cn.ianzb.hyperrefine.hook.camera

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/**
 * 相机进程 hook 注册入口。
 */
class CameraLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(CameraKeys.TARGET_PACKAGE)
    override val requiresAttachedApplication: Boolean = true

    override fun onPackageLoaded(target: PackageTarget) {
        // 属性钩子（水印 / 实验室）必须先于其他 DexKit 解析安装，避免相关类
        // 在其他 hook 解析成员时提前初始化并缓存 false 静态字段。
        initHook(
            CameraWatermarkHook(),
            HookPrefs.getBoolean(CameraKeys.CAMERA_WATERMARK_UNLOCK, false),
        )
        initHook(
            CameraLabOptionsHook(),
            HookPrefs.getBoolean(CameraKeys.ENABLE_LAB, false),
        )
        initHook(
            CameraEyeTrackingHook(),
            HookPrefs.getBoolean(CameraKeys.UNLOCK_EYE_TRACKING, false),
        )
        initHook(
            CameraUltraQualityHook(),
            HookPrefs.getBoolean(CameraKeys.UNLOCK_ULTRA_QUALITY, false),
        )
        for (spec in cameraModeUnlockSpecs) {
            initHook(
                CameraHiddenModeHook(spec.key, spec.label, spec.entries),
                HookPrefs.getBoolean(spec.key, false),
            )
        }
        initHook(
            CameraPaletteHook(),
            HookPrefs.getBoolean(CameraKeys.PALETTE_CAMERA, false),
        )
        initHook(
            LeicaUiHook(),
            HookPrefs.getBoolean(CameraKeys.CAMERA_LEICA_UI, false),
        )
        initHook(
            LeicaVibrantHook(),
            HookPrefs.getBoolean(CameraKeys.CAMERA_LEICA_VIBRANT, false),
        )
        val legendary = HookPrefs.getBoolean(CameraKeys.CAMERA_LEGENDARY_MOMENT, false)
        initHook(LegendaryMomentHook(), legendary)
        initHook(CameraMonopanHook(), legendary)
        initHook(
            CameraCompositionGuideHook(),
            HookPrefs.getBoolean(CameraKeys.CAMERA_HIDE_COMPOSITION_GUIDE, false),
        )
        initHook(
            CameraModeEditorHook(),
            HookPrefs.getBoolean(CameraKeys.CAMERA_MODE_EDIT_UNLOCK, false),
        )
        initHook(
            CustomWatermarkHook(),
            HookPrefs.getBoolean(CameraKeys.CUSTOM_WATERMARK_ENABLE, false),
        )
    }
}
