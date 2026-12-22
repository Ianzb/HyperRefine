package cn.ianzb.hyperrefine.hook.huanji

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 允许迁移所有应用：仅取消路径跳过判定，不修改其他过滤逻辑。
 */
class AllowMoveAllAppsHook : BaseHook() {

    override val key: String = HuanjiKeys.ALLOW_MOVE_ALL_APPS

    override fun useDexKit(): Boolean = true

    private var pathSkipMethod: Method? = null

    override fun initDexKit(): Boolean {
        val method = requiredMember<Method>("file_path_skip") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings(" skip file path ")
                    paramTypes(String::class.java)
                    returnType(Boolean::class.javaPrimitiveType!!)
                }
            }.singleOrNull() ?: throw NoSuchMethodException("$tag: file path skip method not found")
        }
        pathSkipMethod = method
        return true
    }

    override fun init() {
        val method = pathSkipMethod ?: error("$tag: file path skip method not initialized")
        check(
            Modifier.isStatic(method.modifiers) &&
                method.returnType == Boolean::class.javaPrimitiveType &&
                method.parameterTypes.size == 1 &&
                method.parameterTypes[0] == String::class.java
        ) { "$tag: unexpected file path skip signature" }

        HookHelper.hookBefore(method) { param ->
            try {
                val args = param.args
                if (args.size != 1) {
                    HookHelper.log("$tag: unexpected file path skip arg count=${args.size}")
                    return@hookBefore
                }
                val path = args[0]
                if (path != null && path !is String) {
                    HookHelper.log("$tag: unexpected file path skip arg type=${path.javaClass.name}")
                    return@hookBefore
                }
                param.setResultValue(false)
            } catch (t: Throwable) {
                HookHelper.log("$tag: file path skip failed", t)
            }
        }
    }
}
