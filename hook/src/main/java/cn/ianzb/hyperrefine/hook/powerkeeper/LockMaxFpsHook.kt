package cn.ianzb.hyperrefine.hook.powerkeeper

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

/**
 * 锁定当前刷新率上限：跳过 PowerKeeper 的屏幕刷新率策略计算与下发。
 */
class LockMaxFpsHook : BaseHook() {

    override val key: String = PowerKeeperKeys.LOCK_MAX_FPS

    override fun init() {
        val clazz = Reflect.findClass(
            "com.miui.powerkeeper.statemachine.DisplayFrameSetting",
            target.classLoader,
        )
        val method = Reflect.findMethod(
            clazz,
            "setScreenEffect",
            String::class.java,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
        )
        check(
            !Modifier.isStatic(method.modifiers) &&
                method.returnType == Void.TYPE &&
                method.parameterTypes.size == 3
        ) { "$tag: unexpected setScreenEffect signature" }

        HookHelper.hookBefore(method) { param ->
            try {
                val args = param.args
                if (args.size != 3 || args[0] !is String || args[1] !is Int || args[2] !is Int) {
                    HookHelper.log("$tag: unexpected setScreenEffect args")
                    return@hookBefore
                }
                param.setResultValue(null)
            } catch (t: Throwable) {
                HookHelper.log("$tag: setScreenEffect failed", t)
            }
        }
    }
}
