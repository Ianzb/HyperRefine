package cn.ianzb.hyperrefine.hook.mediaeditor

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/**
 * 媒体编辑进程 hook 注册入口。
 *
 * 用户可见功能开关默认关闭；本地 M3 渲染协议由传奇一瞬等功能按需调用，始终挂载。
 */
class MediaEditorLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(MediaEditorKeys.TARGET_PACKAGE)
    override val requiresAttachedApplication: Boolean = true

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            EditorPaletteHook(),
            HookPrefs.getBoolean(MediaEditorKeys.PALETTE_EDITOR, false),
        )
        initHook(LocalMonopanHook(), true)
        initHook(
            UnlockAigcHook(),
            HookPrefs.getBoolean(MediaEditorKeys.UNLOCK_AIGC, false),
        )
        initHook(
            UnlockMinimumCropHook(),
            HookPrefs.getBoolean(MediaEditorKeys.UNLOCK_MIN_CROP, false),
        )
        initHook(
            CustomWatermarkHook(),
            HookPrefs.getBoolean(MediaEditorKeys.CUSTOM_WATERMARK_ENABLE, false),
        )
        initHook(
            UnlockCustomFramesHook(),
            HookPrefs.getBoolean(MediaEditorKeys.UNLOCK_CUSTOM_FRAMES, false),
        )
        initHook(
            ForceCloudWatermarkHook(),
            HookPrefs.getBoolean(MediaEditorKeys.FORCE_CLOUD_WATERMARK, false),
        )
        initHook(
            UnlockDisneyHook(),
            HookPrefs.getBoolean(MediaEditorKeys.UNLOCK_DISNEY, false),
        )
    }
}
