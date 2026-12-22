package cn.ianzb.hyperrefine.hook.milink

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 强制允许摄像头设备发现与流转。
 *
 * 当前版本以设备白名单校验方法为主锚点；旧版云规则方法如存在则一并覆盖；
 * 两者均不可用时视为锚点缺失并拒绝挂载。
 */
class AllowCameraDevicesHook : BaseHook() {

    override val key: String = MiLinkKeys.ALLOW_CAMERA_DEVICES

    override fun useDexKit(): Boolean = true

    private var currentAllowMethod: Method? = null

    override fun initDexKit(): Boolean {
        val found = optionalMember<Method>("camera_allow_current") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass { usingEqStrings("isDeviceAllow:CAR_BUILD_REGION=") }
                    paramTypes(Context::class.java)
                    returnType("boolean")
                }
            }.singleOrNull() ?: throw NoSuchMethodException("camera allow-list method not found")
        }
        if (found != null) {
            check(
                !Modifier.isStatic(found.modifiers) &&
                    found.returnType == Boolean::class.javaPrimitiveType &&
                    found.parameterCount == 1 &&
                    found.parameterTypes[0] == Context::class.java
            ) {
                "$tag: unexpected camera allow-list signature"
            }
            currentAllowMethod = found
        }
        return true
    }

    override fun init() {
        val loader = target.classLoader
        val legacyConfig = Reflect.findClassIfExists("com.xiaomi.vtcamera.cloud.RulesConfig", loader)
        val legacyMethods = mutableListOf<Method>()
        if (legacyConfig != null) {
            Reflect.findMethodIfExists(
                legacyConfig,
                "isDeviceInAllowList",
                Context::class.java,
                String::class.java,
            )?.takeIf { Modifier.isStatic(it.modifiers) && it.returnType == Boolean::class.javaPrimitiveType }?.let { legacyMethods.add(it) }
            Reflect.findMethodIfExists(
                legacyConfig,
                "isDeviceAllowedToBeDiscoverable",
                Context::class.java,
                String::class.java,
                String::class.java,
            )?.takeIf { Modifier.isStatic(it.modifiers) && it.returnType == Boolean::class.javaPrimitiveType }?.let { legacyMethods.add(it) }
            Reflect.findMethodIfExists(
                legacyConfig,
                "isDeviceAllowed",
                String::class.java,
            )?.takeIf { Modifier.isStatic(it.modifiers) && it.returnType == Boolean::class.javaPrimitiveType }?.let { legacyMethods.add(it) }
        }

        val current = currentAllowMethod
        if (current == null && legacyMethods.isEmpty()) {
            throw IllegalStateException("$tag: no camera allow-list anchor resolved")
        }

        if (current != null) {
            HookHelper.hookBefore(current) { param ->
                runCatching {
                    if (param.args.getOrNull(0) is Context) param.setResultValue(true)
                }.onFailure { HookHelper.log("$tag: current camera allow hook failed", it) }
            }
        }

        legacyMethods.forEach { method ->
            val params = method.parameterTypes
            HookHelper.hookBefore(method) { param ->
                runCatching {
                    val args = param.args
                    val first = args.getOrNull(0)
                    val second = args.getOrNull(1)
                    val third = args.getOrNull(2)
                    val valid = when (params.size) {
                        1 -> first is String && first.isNotBlank()
                        2 -> first is Context && second is String && second.isNotBlank()
                        3 -> first is Context &&
                            second is String &&
                            second.isNotBlank() &&
                            third is String &&
                            third.isNotBlank()
                        else -> false
                    }
                    if (valid) param.setResultValue(true)
                }.onFailure { HookHelper.log("$tag: legacy camera allow hook failed", it) }
            }
        }
    }
}
