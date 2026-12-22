package cn.ianzb.hyperrefine.hook.camera

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import org.json.JSONObject
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 强制云水印：跳过云水印分组过滤，并屏蔽水印 JSON 中 limitation 字段的解析。
 *
 * - 过滤方法：声明类使用字符串 `watermark_enable` 且返回 void、同时调用 `List.isEmpty` 与
 *   `Boolean.booleanValue` 的唯一方法；拦截后不执行设备/地区/主题等过滤逻辑。
 * - limitation：拦截 `JSONObject.optJSONObject(String)`，键名含 `limitation` 时返回 null。
 */
class ForceCloudWatermarkHook : BaseHook() {

    override val key: String = CameraKeys.FORCE_CLOUD_WATERMARK

    override fun useDexKit(): Boolean = true

    private var filterMethod: Method? = null

    override fun initDexKit(): Boolean {
        filterMethod = requiredMember<Method>("cloud_watermark_filter") { bridge ->
            val methods = bridge.findMethod {
                matcher {
                    declaredClass { usingEqStrings("watermark_enable") }
                    returnType("void")
                    addInvoke("Ljava/util/List;->isEmpty()Z")
                    addInvoke("Ljava/lang/Boolean;->booleanValue()Z")
                }
            }
            if (methods.size != 1) {
                throw NoSuchMethodException("$tag: expected 1 cloud watermark filter, got ${methods.size}")
            }
            methods[0]
        }
        return true
    }

    override fun init() {
        val filter = checkNotNull(filterMethod) { "$tag: cloud watermark filter not resolved" }
        val optJsonObject = Reflect.findMethod(JSONObject::class.java, "optJSONObject", String::class.java)
        check(
            filter.parameterCount == 1 &&
                filter.parameterTypes[0] == Boolean::class.javaPrimitiveType &&
                filter.returnType == Void.TYPE
        ) { "$tag: unexpected cloud watermark filter signature: ${filter.name}" }
        check(
            !Modifier.isStatic(optJsonObject.modifiers) &&
                optJsonObject.parameterCount == 1 &&
                optJsonObject.parameterTypes[0] == String::class.java &&
                optJsonObject.returnType == JSONObject::class.java
        ) { "$tag: unexpected JSONObject.optJSONObject signature" }

        HookHelper.hookBefore(filter) { param ->
            try {
                if (HookPrefs.getBoolean(key, false)) {
                    param.setResultValue(null)
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: cloud watermark filter failed", t)
            }
        }
        HookHelper.hookBefore(optJsonObject) { param ->
            try {
                if (!HookPrefs.getBoolean(key, false)) return@hookBefore
                val fieldName = param.args.getOrNull(0) as? String
                if (CameraGatingPolicy.isWatermarkLimitationKey(fieldName)) {
                    param.setResultValue(null)
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: limitation JSON hook failed", t)
            }
        }
    }
}
