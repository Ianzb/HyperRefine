package cn.ianzb.hyperrefine.hook.screenrecorder

import android.content.ContentValues
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

/**
 * 录屏保存到 `Movies/ScreenRecorder`。
 *
 * 锚点：`ContentValues.put(String, String)`。仅在写入 `relative_path = DCIM/ScreenRecorder` 时
 * 改写为 `Movies/ScreenRecorder`，不影响 `Pictures/Screenshots` 以及 `_display_name`、`is_pending` 等字段；
 * MediaStore 插入与后续落盘流程不变。
 */
class ScreenRecorderSaveToMoviesHook : BaseHook() {

    override val key: String = ScreenRecorderKeys.SAVE_TO_MOVIES

    override fun init() {
        val put = ScreenRecorderReflection.requireMethod(
            ContentValues::class.java,
            "put",
            Void.TYPE,
            listOf(String::class.java, String::class.java),
            static = false,
            public = true,
        )

        HookHelper.hookBefore(put) { param ->
            try {
                if (!HookPrefs.getBoolean(key, false)) return@hookBefore
                val args = param.args
                if (args.size != 2) return@hookBefore
                val fieldName = args[0] as? String ?: return@hookBefore
                val value = args[1] as? String ?: return@hookBefore
                val rewritten = ScreenRecorderSavePathPolicy.rewriteRelativePath(fieldName, value)
                    ?: return@hookBefore
                if (rewritten != value) param.setArg(1, rewritten)
            } catch (t: Throwable) {
                HookHelper.log("$tag: ContentValues.put hook failed", t)
            }
        }
    }
}
