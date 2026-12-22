package cn.ianzb.hyperrefine.hook.powerkeeper

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

/**
 * 禁止获取显示控制码：温控模块查询显示控制码时固定返回 0。
 */
class DisableGetDisplayCtrlCodeHook : BaseHook() {

    override val key: String = PowerKeeperKeys.DISABLE_GET_DISPLAY_CTRL_CODE

    override fun init() {
        val clazz = Reflect.findClass(
            "com.miui.powerkeeper.feedbackcontrol.ThermalManager",
            target.classLoader,
        )
        val method = Reflect.findMethod(clazz, "getDisplayCtrlCode")
        check(
            !Modifier.isStatic(method.modifiers) &&
                method.parameterTypes.isEmpty() &&
                method.returnType == Int::class.javaPrimitiveType
        ) { "$tag: unexpected getDisplayCtrlCode signature" }

        HookHelper.hookBefore(method) { param ->
            try {
                if (param.args.isNotEmpty()) {
                    HookHelper.log("$tag: unexpected getDisplayCtrlCode args")
                    return@hookBefore
                }
                param.setResultValue(0)
            } catch (t: Throwable) {
                HookHelper.log("$tag: getDisplayCtrlCode failed", t)
            }
        }
    }
}
