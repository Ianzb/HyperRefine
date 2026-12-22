package cn.ianzb.hyperrefine.hook.screenshot

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

/**
 * 解锁智能隐私打码能力。
 *
 * 锚点：`ScreenMosaicView.isSupportPrivacyMarking()`，原逻辑仅国际版返回 true。
 * 开关开启时固定返回 true；锚点签名不匹配时不挂载。
 */
class ScreenshotPrivacyMarkingHook : BaseHook() {

    override val key: String = ScreenshotKeys.UNLOCK_PRIVACY_MARKING

    override fun init() {
        val mosaicView = ScreenshotReflection.requireClass(
            "com.miui.gallery.editor.photo.screen.mosaic.ScreenMosaicView",
            target.classLoader,
        )
        val supportPrivacyMarking = ScreenshotReflection.requireMethod(
            mosaicView,
            "isSupportPrivacyMarking",
            Boolean::class.javaPrimitiveType!!,
            static = true,
            public = true,
        )

        HookHelper.hookBefore(supportPrivacyMarking) { param ->
            try {
                val override = ScreenshotPrivacyMarkingPolicy.forcedSupport(
                    HookPrefs.getBoolean(key, false),
                )
                if (override != null) param.setResultValue(override)
            } catch (t: Throwable) {
                HookHelper.log("$tag: privacy marking hook failed", t)
            }
        }
    }
}
