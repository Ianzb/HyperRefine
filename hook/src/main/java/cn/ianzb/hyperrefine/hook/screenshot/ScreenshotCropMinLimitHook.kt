package cn.ianzb.hyperrefine.hook.screenshot

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

/**
 * 解除截图裁剪最小尺寸限制。
 *
 * 锚点：`ScreenCropView$ResizeDetector.calculateMinSize()`，原实现把最小边长限制为 100 像素。
 * 开关开启时返回 1 像素，避免 0 尺寸位图；类或方法缺失时不挂载。
 */
class ScreenshotCropMinLimitHook : BaseHook() {

    override val key: String = ScreenshotKeys.REMOVE_CROP_MIN_LIMIT

    override fun init() {
        val detector = ScreenshotReflection.requireClass(
            "com.miui.gallery.editor.photo.screen.crop.ScreenCropView\$ResizeDetector",
            target.classLoader,
        )
        val calculateMinSize = ScreenshotReflection.requireMethod(
            detector,
            "calculateMinSize",
            Int::class.javaPrimitiveType!!,
            static = false,
        )

        HookHelper.hookBefore(calculateMinSize) { param ->
            try {
                val override = ScreenshotCropPolicy.forcedMinSize(HookPrefs.getBoolean(key, false))
                if (override != null) param.setResultValue(override)
            } catch (t: Throwable) {
                HookHelper.log("$tag: calculateMinSize hook failed", t)
            }
        }
    }
}
