package cn.ianzb.hyperrefine.hook.screenshot

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

/**
 * 解锁自动写入剪贴板。
 *
 * 锚点：`Util.p(Context)`。当前版本中它返回 true 表示禁用剪贴板写入
 * （系统属性不支持或安全设置 `mi_screen_shots_write_clipboard_enable` 为 0）。
 * 开关开启时强制返回 false，使保存流程继续写入剪贴板。
 */
class ScreenshotClipboardHook : BaseHook() {

    override val key: String = ScreenshotKeys.UNLOCK_CLIPBOARD_COPY

    override fun init() {
        val util = ScreenshotReflection.requireClass(
            "com.miui.screenshot.util.Util",
            target.classLoader,
        )
        val clipboardDisabled = ScreenshotReflection.requireMethod(
            util,
            "p",
            Boolean::class.javaPrimitiveType!!,
            listOf(Context::class.java),
            static = true,
            public = true,
        )

        HookHelper.hookBefore(clipboardDisabled) { param ->
            try {
                if (param.args.size != 1 || param.args[0] !is Context) return@hookBefore
                val override = ScreenshotClipboardPolicy.clipboardDisabledOverride(
                    HookPrefs.getBoolean(key, false),
                )
                if (override != null) param.setResultValue(override)
            } catch (t: Throwable) {
                HookHelper.log("$tag: clipboard gate hook failed", t)
            }
        }
    }
}
