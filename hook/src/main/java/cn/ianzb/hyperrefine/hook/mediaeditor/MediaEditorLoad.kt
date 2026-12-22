package cn.ianzb.hyperrefine.hook.mediaeditor

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/**
 * 媒体编辑进程 hook 注册入口。
 *
 * 全部开关默认关闭；主开关关闭时不安装对应 hook。
 */
class MediaEditorLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(MediaEditorKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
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
