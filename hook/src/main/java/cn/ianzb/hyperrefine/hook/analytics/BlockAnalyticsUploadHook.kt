package cn.ianzb.hyperrefine.hook.analytics

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import org.json.JSONObject
import java.lang.reflect.Modifier

class BlockAnalyticsUploadHook : BaseHook() {

    override val key: String = AnalyticsKeys.BLOCK_UPLOAD

    override fun init() {
        val loader = target.classLoader ?: return
        val usageClass = Reflect.findClass("a.b.a.e.h0.y", loader)
        val usageJson = Reflect.findMethod(
            usageClass,
            "g",
            Long::class.javaPrimitiveType!!,
            Long::class.javaPrimitiveType!!,
            Boolean::class.javaPrimitiveType!!,
        )
        check(
            !Modifier.isStatic(usageJson.modifiers) &&
                usageJson.returnType == JSONObject::class.java
        ) {
            "$tag: unexpected usage json processor signature"
        }

        val processorClass = Reflect.findClass("a.b.a.f.f.m", loader)
        val processedJson = Reflect.findMethod(
            processorClass,
            "f",
            Long::class.javaPrimitiveType!!,
            Long::class.javaPrimitiveType!!,
        )
        check(
            !Modifier.isStatic(processedJson.modifiers) &&
                processedJson.returnType == JSONObject::class.java
        ) {
            "$tag: unexpected processed json processor signature"
        }

        HookHelper.hookBefore(usageJson) { param -> param.setResultValue(null) }
        HookHelper.hookBefore(processedJson) { param -> param.setResultValue(null) }

        runCatching { hookNetworkHelpers(loader) }
            .onFailure { HookHelper.log("$tag: optional network hooks unavailable", it) }
    }

    private fun hookNetworkHelpers(loader: ClassLoader) {
        val networkClass = Reflect.findClass("a.b.a.a.a.c.a", loader)
        val networkType = Reflect.findMethodIfExists(networkClass, "W", Context::class.java)
            ?.takeIf {
                Modifier.isStatic(it.modifiers) && it.returnType == String::class.java
            }
        val networkConnected = Reflect.findMethodIfExists(networkClass, "m0")
            ?.takeIf {
                Modifier.isStatic(it.modifiers) && it.returnType == Boolean::class.javaPrimitiveType
            }
        if (networkType != null) {
            HookHelper.hookBefore(networkType) { param -> param.setResultValue("NONE") }
        }
        if (networkConnected != null) {
            HookHelper.hookBefore(networkConnected) { param -> param.setResultValue(false) }
        }
    }
}
