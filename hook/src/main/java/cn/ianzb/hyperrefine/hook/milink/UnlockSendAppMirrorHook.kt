package cn.ianzb.hyperrefine.hook.milink

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 解锁全部应用流转（镜像侧）。
 *
 * 解除协议应用条目的隐藏/流转/副屏限制、全应用副屏开关、云端白名单判断，
 * 并修正二次生成的流转消息字段。
 */
class UnlockSendAppMirrorHook : BaseHook() {

    override val key: String = MiLinkKeys.UNLOCK_SEND_APP

    override fun useDexKit(): Boolean = true

    private lateinit var supportAllAppSubScreenMethod: Method
    private lateinit var cloudMethods: List<Method>
    private lateinit var whitelistMethod: Method

    override fun initDexKit(): Boolean {
        supportAllAppSubScreenMethod = requiredMember<Method>("support_all_app_sub_screen") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("support_all_app_sub_screen")
                    returnType("boolean")
                }
            }.singleOrNull() ?: throw IllegalStateException("support_all_app_sub_screen not found")
        }
        check(
            Modifier.isStatic(supportAllAppSubScreenMethod.modifiers) &&
                supportAllAppSubScreenMethod.returnType == Boolean::class.javaPrimitiveType &&
                supportAllAppSubScreenMethod.parameterCount == 2 &&
                supportAllAppSubScreenMethod.parameterTypes[0] == Context::class.java &&
                supportAllAppSubScreenMethod.parameterTypes[1] == Boolean::class.javaPrimitiveType
        ) {
            "$tag: unexpected support_all_app_sub_screen signature"
        }

        val cloud = requiredMemberList<Method>("mi_cloud_utils") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("MiCloudUtils")
                    returnType("boolean")
                    paramCount(1)
                }
            }
        }
        check(
            cloud.all { method ->
                Modifier.isStatic(method.modifiers) &&
                    Modifier.isPublic(method.modifiers) &&
                    method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterCount == 1 &&
                    method.parameterTypes[0] == String::class.java
            }
        ) {
            "$tag: unexpected MiCloudUtils methods"
        }
        cloudMethods = cloud

        whitelistMethod = requiredMember<Method>("mi_cloud_whitelist") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass { usingEqStrings("MiCloudUtils") }
                    addInvoke("Ljava/lang/Long;->longValue()J")
                    paramCount(1)
                    returnType("boolean")
                }
            }.singleOrNull() ?: throw IllegalStateException("MiCloudUtils whitelist method not found")
        }
        check(
            Modifier.isStatic(whitelistMethod.modifiers) &&
                Modifier.isPublic(whitelistMethod.modifiers) &&
                whitelistMethod.returnType == Boolean::class.javaPrimitiveType &&
                whitelistMethod.parameterCount == 1 &&
                whitelistMethod.parameterTypes[0] == String::class.java
        ) {
            "$tag: unexpected MiCloudUtils whitelist signature"
        }
        return true
    }

    override fun init() {
        val loader = target.classLoader

        val getterValues = linkedMapOf(
            "getIsHideIcon" to false,
            "getSupportHandOff" to true,
            "getSupportSubScreen" to true,
        )
        val relayApplicationClass = Reflect.findClass(
            "com.xiaomi.mirror.message.proto.RelayApp\$RelayApplication",
            loader,
        )
        val mainGetters = getterValues.map { (name, value) ->
            val method = Reflect.findMethod(relayApplicationClass, name)
            check(
                !Modifier.isStatic(method.modifiers) &&
                    method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterCount == 0
            ) {
                "$tag: unexpected RelayApplication.$name signature"
            }
            method to value
        }

        val globalClasses = listOf(
            "com.xiaomi.mirror.message.global.proto.RelayApp\$RelayApplication",
            "com.xiaomi.mirror.message.global.proto.RelayAppGlobal\$RelayApplication",
        ).mapNotNull { Reflect.findClassIfExists(it, loader) }
        val optionalGetters = globalClasses.flatMap { clazz ->
            clazz.declaredMethods.filter { method ->
                getterValues[method.name] != null &&
                    method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterCount == 0 &&
                    !Modifier.isStatic(method.modifiers)
            }.map { method ->
                method.isAccessible = true
                method to getterValues.getValue(method.name)
            }
        }

        val remoteClass = Reflect.findClass("com.xiaomi.mirror.RemoteDeviceInfo", loader)
        val remoteMethods = listOf("isSupportSendApp", "isSupportSubScreen").map { name ->
            val method = Reflect.findMethod(remoteClass, name)
            check(
                Modifier.isPublic(method.modifiers) &&
                    !Modifier.isStatic(method.modifiers) &&
                    method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterCount == 0
            ) {
                "$tag: unexpected RemoteDeviceInfo.$name signature"
            }
            method
        }

        val relayMessageClass = Reflect.findClass("com.xiaomi.mirror.message.RelayAppMessage", loader)
        val relayFields = listOf(
            "isHideIcon" to false,
            "supportHandoff" to true,
            "supportSubScreen" to true,
        ).map { (name, value) ->
            val field: Field = Reflect.findField(relayMessageClass, name)
            check(field.type == Boolean::class.javaPrimitiveType) {
                "$tag: unexpected RelayAppMessage.$name type"
            }
            field to value
        }
        val relayMessageMethods = relayMessageClass.declaredMethods.filter {
            it.returnType == relayMessageClass
        }
        check(relayMessageMethods.isNotEmpty()) {
            "$tag: RelayAppMessage factory methods not found"
        }
        relayMessageMethods.forEach { it.isAccessible = true }

        val generatorClass = Reflect.findClass(
            "com.xiaomi.mirror.message.RelayAppMessageGenerator",
            loader,
        )
        val generatorMethods = generatorClass.declaredMethods.filter {
            it.returnType == relayMessageClass
        }
        check(generatorMethods.isNotEmpty()) {
            "$tag: RelayAppMessageGenerator methods not found"
        }
        generatorMethods.forEach { it.isAccessible = true }

        val resolvedSupportAll = supportAllAppSubScreenMethod
        val resolvedCloud = cloudMethods
        val resolvedWhitelist = whitelistMethod

        (mainGetters + optionalGetters).forEach { (method, value) ->
            HookHelper.hookBefore(method) { param ->
                runCatching { param.setResultValue(value) }
                    .onFailure { HookHelper.log("$tag: ${method.name} hook failed", it) }
            }
        }

        HookHelper.hookBefore(resolvedSupportAll) { param ->
            runCatching {
                val args = param.args
                if (args.size == 2 && args[0] is Context && args[1] is Boolean) {
                    param.setResultValue(true)
                }
            }.onFailure { HookHelper.log("$tag: support_all_app_sub_screen hook failed", it) }
        }

        (resolvedCloud + resolvedWhitelist).forEach { method ->
            HookHelper.hookBefore(method) { param ->
                runCatching {
                    if (param.args.getOrNull(0) is String) param.setResultValue(true)
                }.onFailure { HookHelper.log("$tag: MiCloudUtils hook failed", it) }
            }
        }

        remoteMethods.forEach { method ->
            HookHelper.hookBefore(method) { param ->
                runCatching { param.setResultValue(true) }
                    .onFailure { HookHelper.log("$tag: ${method.name} hook failed", it) }
            }
        }

        (relayMessageMethods + generatorMethods).forEach { method ->
            HookHelper.hookAfter(method) { param ->
                runCatching {
                    val result = param.result ?: return@runCatching
                    if (!relayMessageClass.isInstance(result)) return@runCatching
                    relayFields.forEach { (field, value) ->
                        runCatching { field.setBoolean(result, value) }
                            .onFailure { HookHelper.log("$tag: unlock ${field.name} failed", it) }
                    }
                }.onFailure { HookHelper.log("$tag: unlock relay message failed", it) }
            }
        }
    }
}
