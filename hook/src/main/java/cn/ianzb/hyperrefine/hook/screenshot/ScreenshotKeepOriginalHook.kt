package cn.ianzb.hyperrefine.hook.screenshot

import android.app.Activity
import android.content.Context
import android.net.Uri
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Modifier

/**
 * 编辑保存截图时保留原图。
 *
 * 锚点：`ScreenshotShareHelper.deleteSourceAndExportAndFinish(Context, Activity, Uri, Uri, boolean x4, OnDeleteListener)`。
 * 仅改写编辑保存形态的调用（删除源=true、删除导出=false、彻底删除源=false、彻底删除导出=false），
 * 把「删除源」参数改为 false；显式删除与系统分享删除调用保持原行为。
 * 同时把 Activity 的 `mIsExportedAndSourceDeleted` 标记为 true，避免返回或停止时重复触发删除流程。
 */
class ScreenshotKeepOriginalHook : BaseHook() {

    override val key: String = ScreenshotKeys.KEEP_ORIGINAL_ON_EDIT

    override fun init() {
        val loader = target.classLoader
        val helper = ScreenshotReflection.requireClass(
            "com.miui.gallery.editor.photo.screen.helper.ScreenshotShareHelper",
            loader,
        )
        val listener = ScreenshotReflection.requireClass(
            "com.miui.gallery.editor.photo.screen.helper.ScreenshotShareHelper\$OnDeleteListener",
            loader,
        )
        val deleteSourceAndExportAndFinish = ScreenshotReflection.requireMethod(
            helper,
            "deleteSourceAndExportAndFinish",
            Void.TYPE,
            listOf(
                Context::class.java,
                Activity::class.java,
                Uri::class.java,
                Uri::class.java,
                Boolean::class.javaPrimitiveType!!,
                Boolean::class.javaPrimitiveType!!,
                Boolean::class.javaPrimitiveType!!,
                Boolean::class.javaPrimitiveType!!,
                listener,
            ),
            static = true,
            public = true,
        )

        // 校验两个编辑 Activity 的保留标记字段，运行时再按实际 Activity 类型写入。
        listOf(
            "com.miui.gallery.editor.photo.screen.home.ScreenEditorActivity",
            "com.miui.gallery.editor.photo.screen.home.LongScreenshotActivity",
        ).forEach { className ->
            val activityClass = ScreenshotReflection.requireClass(className, loader)
            ScreenshotReflection.requireField(
                activityClass,
                RETAINED_FLAG_FIELD,
                Boolean::class.javaPrimitiveType!!,
                static = false,
            )
        }

        HookHelper.hookBefore(deleteSourceAndExportAndFinish) { param ->
            try {
                val args = param.args
                if (args.size != 9) return@hookBefore
                val shouldRetain = ScreenshotKeepOriginalPolicy.shouldRetainSource(
                    enabled = HookPrefs.getBoolean(key, false),
                    sourceUriPresent = args[2] != null,
                    deleteSource = args[4] == true,
                    deleteExport = args[5] == true,
                    thoroughSource = args[6] == true,
                    thoroughExport = args[7] == true,
                )
                if (!shouldRetain) return@hookBefore
                param.setArg(4, false)
                val activity = args[1]
                if (activity != null && !markSourceRetained(activity)) {
                    HookHelper.log("$tag: retained-source flag missing on ${activity.javaClass.name}")
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: keep original hook failed", t)
            }
        }
    }

    private fun markSourceRetained(activity: Any): Boolean {
        var current: Class<*>? = activity.javaClass
        while (current != null) {
            val field = runCatching { current.getDeclaredField(RETAINED_FLAG_FIELD) }.getOrNull()
            if (field != null) {
                check(field.type == Boolean::class.javaPrimitiveType && !Modifier.isStatic(field.modifiers)) {
                    "unexpected retained flag field: ${field.declaringClass.name}#$field"
                }
                field.isAccessible = true
                field.setBoolean(activity, true)
                return field.getBoolean(activity)
            }
            current = current.superclass
        }
        return false
    }

    companion object {
        internal const val RETAINED_FLAG_FIELD = "mIsExportedAndSourceDeleted"
    }
}
