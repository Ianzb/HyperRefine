package cn.ianzb.hyperrefine.hook.guardprovider

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 禁用环境检查：仅拦截 root 管理器检测结果，固定返回未发现。
 */
class DisableEnvCheckHook : BaseHook() {

    override val key: String = GuardProviderKeys.DISABLE_ENV_CHECK

    override fun useDexKit(): Boolean = true

    private var envCheckMethod: Method? = null

    override fun initDexKit(): Boolean {
        val method = requiredMember<Method>("root_manager_check") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("root manager found: ")
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramCount(1)
                }
            }.singleOrNull() ?: throw NoSuchMethodException("$tag: root manager check not found")
        }
        envCheckMethod = method
        return true
    }

    override fun init() {
        val method = envCheckMethod ?: error("$tag: env check method not initialized")
        val guardApplication = Reflect.findClass(
            "com.miui.guardprovider.GuardApplication",
            target.classLoader,
        )
        check(
            Modifier.isStatic(method.modifiers) &&
                method.returnType == Boolean::class.javaPrimitiveType &&
                method.parameterTypes.size == 1 &&
                method.parameterTypes[0] == guardApplication
        ) { "$tag: unexpected root manager check signature" }

        HookHelper.hookBefore(method) { param ->
            try {
                val args = param.args
                if (args.size != 1) {
                    HookHelper.log("$tag: unexpected root check arg count=${args.size}")
                    return@hookBefore
                }
                val application = args[0]
                if (application != null && !guardApplication.isInstance(application)) {
                    HookHelper.log("$tag: unexpected root check arg type=${application.javaClass.name}")
                    return@hookBefore
                }
                param.setResultValue(false)
            } catch (t: Throwable) {
                HookHelper.log("$tag: root manager check failed", t)
            }
        }
    }
}
