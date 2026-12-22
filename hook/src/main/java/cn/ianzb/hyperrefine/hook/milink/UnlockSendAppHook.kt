package cn.ianzb.hyperrefine.hook.milink

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 解锁全部应用流转（MiLink 侧）。
 *
 * 覆盖协同 SDK 的能力判断、设备能力判断，以及副屏白名单与流转应用辅助判定。
 */
class UnlockSendAppHook : BaseHook() {

    override val key: String = MiLinkKeys.UNLOCK_SEND_APP

    override fun useDexKit(): Boolean = true

    private var subScreenMethods: List<Method> = emptyList()
    private var circulateMethod: Method? = null

    override fun initDexKit(): Boolean {
        val subScreen = requiredMemberList<Method>("sub_screen_apps") { bridge ->
            val classes = bridge.findClass {
                matcher { usingEqStrings("ML::SubScreenApps") }
            }
            if (classes.isEmpty()) {
                throw IllegalStateException("ML::SubScreenApps class not found")
            }
            classes.flatMap { classData ->
                classData.findMethod {
                    matcher { returnType("boolean") }
                }
            }
        }
        check(
            subScreen.all { method ->
                Modifier.isStatic(method.modifiers) &&
                    Modifier.isPublic(method.modifiers) &&
                    method.returnType == Boolean::class.javaPrimitiveType &&
                    (method.parameterCount == 0 ||
                        (method.parameterCount == 1 && method.parameterTypes[0] == String::class.java))
            } &&
                subScreen.any { it.parameterCount == 0 } &&
                subScreen.any { it.parameterCount == 1 }
        ) {
            "$tag: unexpected ML::SubScreenApps methods"
        }
        subScreenMethods = subScreen

        val circulate = requiredMember<Method>("circulate_helper") { bridge ->
            val classes = bridge.findClass {
                matcher { usingStrings("AppCirculateClientHelper") }
            }
            if (classes.isEmpty()) {
                throw IllegalStateException("AppCirculateClientHelper class not found")
            }
            classes.flatMap { classData ->
                classData.findMethod {
                    matcher {
                        addInvoke("Ljava/lang/StringBuilder;->toString()Ljava/lang/String;")
                        modifiers(Modifier.PUBLIC)
                        returnType("boolean")
                    }
                }
            }.singleOrNull() ?: throw IllegalStateException("AppCirculateClientHelper method not found")
        }
        check(
            !Modifier.isStatic(circulate.modifiers) &&
                Modifier.isPublic(circulate.modifiers) &&
                circulate.returnType == Boolean::class.javaPrimitiveType &&
                circulate.parameterCount == 3 &&
                circulate.parameterTypes[2] == String::class.java
        ) {
            "$tag: unexpected AppCirculateClientHelper method"
        }
        circulateMethod = circulate
        return true
    }

    override fun init() {
        val loader = target.classLoader

        val sdkClass = Reflect.findClass("com.xiaomi.mirror.synergy.MiuiSynergySdk", loader)
        val sendAppMethods = listOf(
            Reflect.findMethod(sdkClass, "isSupportSendApp", Context::class.java, String::class.java),
            Reflect.findMethod(
                sdkClass,
                "isSupportSendApp",
                Context::class.java,
                String::class.java,
                String::class.java,
            ),
        )
        val sendAppToPhone = Reflect.findMethod(
            sdkClass,
            "isSupportSendAppToPhone",
            Context::class.java,
            String::class.java,
        )
        (sendAppMethods + sendAppToPhone).forEach { method ->
            check(
                Modifier.isPublic(method.modifiers) &&
                    !Modifier.isStatic(method.modifiers) &&
                    method.returnType == Boolean::class.javaPrimitiveType
            ) {
                "$tag: unexpected ${method.name} signature"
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

        val resolvedSubScreen = subScreenMethods
        val resolvedCirculate = circulateMethod
            ?: throw IllegalStateException("$tag: AppCirculateClientHelper method not resolved")

        (sendAppMethods + sendAppToPhone).forEach { method ->
            val expectedArgs = method.parameterCount
            HookHelper.hookBefore(method) { param ->
                runCatching {
                    val args = param.args
                    val valid = args.size == expectedArgs &&
                        args[0] is Context &&
                        args[1] is String &&
                        (expectedArgs == 2 || args[2] is String)
                    if (valid) param.setResultValue(true)
                }.onFailure { HookHelper.log("$tag: ${method.name} hook failed", it) }
            }
        }

        remoteMethods.forEach { method ->
            HookHelper.hookBefore(method) { param ->
                runCatching { param.setResultValue(true) }
                    .onFailure { HookHelper.log("$tag: ${method.name} hook failed", it) }
            }
        }

        resolvedSubScreen.forEach { method ->
            val takesArg = method.parameterCount == 1
            HookHelper.hookBefore(method) { param ->
                runCatching {
                    if (!takesArg || param.args.getOrNull(0) is String) {
                        param.setResultValue(true)
                    }
                }.onFailure { HookHelper.log("$tag: sub screen hook failed", it) }
            }
        }

        HookHelper.hookBefore(resolvedCirculate) { param ->
            runCatching {
                val args = param.args
                if (args.size == 3 && args[0] != null && args[1] != null && args[2] is String) {
                    param.setResultValue(true)
                }
            }.onFailure { HookHelper.log("$tag: circulate helper hook failed", it) }
        }
    }
}
