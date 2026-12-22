package cn.ianzb.hyperrefine.hook.powerkeeper

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

/**
 * 尝试不要杀死后台应用：仅拦截当前进程内通过 ProcessManager.kill 发起的查杀。
 */
class DontKillAppsHook : BaseHook() {

    override val key: String = PowerKeeperKeys.DONT_KILL_APPS

    override fun init() {
        val loader = target.classLoader
        val processManager = Reflect.findClass("miui.process.ProcessManager", loader)
        val processConfig = Reflect.findClass("miui.process.ProcessConfig", loader)
        val killMethod = Reflect.findMethod(processManager, "kill", processConfig)
        check(
            Modifier.isStatic(killMethod.modifiers) &&
                killMethod.returnType == Boolean::class.javaPrimitiveType &&
                killMethod.parameterTypes.size == 1 &&
                killMethod.parameterTypes[0] == processConfig
        ) { "$tag: unexpected ProcessManager.kill signature" }

        HookHelper.hookBefore(killMethod) { param ->
            try {
                val args = param.args
                if (args.size != 1) {
                    HookHelper.log("$tag: unexpected kill arg count=${args.size}")
                    return@hookBefore
                }
                val config = args[0]
                if (config != null && !processConfig.isInstance(config)) {
                    HookHelper.log("$tag: unexpected kill argument type=${config.javaClass.name}")
                    return@hookBefore
                }
                param.setResultValue(false)
            } catch (t: Throwable) {
                HookHelper.log("$tag: kill failed", t)
            }
        }
    }
}
