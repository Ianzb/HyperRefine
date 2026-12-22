package cn.ianzb.hyperrefine.hook.powerkeeper

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 禁止恢复电池优化白名单：批量添加白名单时跳过写入，单项添加保持原行为。
 */
class PreventBatteryWhitelistHook : BaseHook() {

    override val key: String = PowerKeeperKeys.PREVENT_BATTERY_WHITELIST

    override fun useDexKit(): Boolean = true

    private var addWhitelistMethod: Method? = null

    override fun initDexKit(): Boolean {
        val method = requiredMember<Method>("device_idle_add_whitelist") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("addPowerSaveWhitelistApps: ")
                    paramTypes(Array<String>::class.java)
                    returnType(Void.TYPE)
                }
            }.singleOrNull() ?: throw NoSuchMethodException("$tag: addPowerSaveWhitelistApps caller not found")
        }
        check(!Modifier.isStatic(method.modifiers)) { "$tag: unexpected static add whitelist method" }
        check(method.returnType == Void.TYPE) { "$tag: unexpected add whitelist return type" }
        check(
            method.parameterTypes.size == 1 &&
                method.parameterTypes[0] == Array<String>::class.java
        ) { "$tag: unexpected add whitelist parameter types" }
        addWhitelistMethod = method
        return true
    }

    override fun init() {
        val method = addWhitelistMethod ?: error("$tag: add whitelist method not initialized")
        HookHelper.hookBefore(method) { param ->
            try {
                val args = param.args
                if (args.size != 1) {
                    HookHelper.log("$tag: unexpected add whitelist arg count=${args.size}")
                    return@hookBefore
                }
                val value = args[0] ?: return@hookBefore
                val packages = value as? Array<*>
                if (packages == null) {
                    HookHelper.log("$tag: unexpected add whitelist argument type=${value.javaClass.name}")
                    return@hookBefore
                }
                if (packages.size > 1) {
                    param.setResultValue(null)
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: add whitelist failed", t)
            }
        }
    }
}
