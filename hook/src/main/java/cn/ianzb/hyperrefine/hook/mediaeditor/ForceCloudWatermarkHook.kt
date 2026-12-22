package cn.ianzb.hyperrefine.hook.mediaeditor

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

/**
 * 云控水印放行：忽略云控水印元数据中的 `limitation` 限制（有效期 / 机型 / 区域等）。
 *
 * 当前版本的水印元数据解析在读取 `JSONObject.optJSONObject("limitation")` 后对 null 有
 * 显式分支，因此拦截 `JSONObject.optJSONObject(String)`，键名含 `limitation` 时返回 null，
 * 其余键保持宿主原行为。开关关闭或异常时均不修改结果。
 */
class ForceCloudWatermarkHook : BaseHook() {

    override val key: String = MediaEditorKeys.FORCE_CLOUD_WATERMARK

    override fun init() {
        val jsonObjectClass = Reflect.findClass("org.json.JSONObject", target.classLoader)
        val optJsonObject = Reflect.findMethod(
            jsonObjectClass,
            "optJSONObject",
            String::class.java,
        )
        check(
            !Modifier.isStatic(optJsonObject.modifiers) &&
                optJsonObject.returnType == jsonObjectClass &&
                optJsonObject.parameterCount == 1 &&
                optJsonObject.parameterTypes[0] == String::class.java
        ) { "$tag: unexpected JSONObject.optJSONObject signature" }

        HookHelper.hookBefore(optJsonObject) { param ->
            try {
                if (!HookPrefs.getBoolean(key, false)) return@hookBefore
                val fieldName = param.args.getOrNull(0) as? String
                if (MediaEditorPolicy.isWatermarkLimitationKey(fieldName)) {
                    param.setResultValue(null)
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: limitation JSON hook failed", t)
            }
        }
    }
}
