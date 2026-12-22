package cn.ianzb.hyperrefine.hook.phone

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

/**
 * 让网络类型选择菜单不被隐藏。
 *
 * 电话进程属于特权系统进程，回调内出现任何异常都只记录日志并保留原方法结果。
 */
class NetworkModeMenuHook : BaseHook() {

    override val key: String = PhoneKeys.NETWORK_MODE_MENU

    override fun init() {
        val clazz = Reflect.findClass("com.android.phone.NetworkModeManager", target.classLoader)
        val methods = clazz.declaredMethods.filter { it.name == "isRemoveNetworkModeSettings" }
        check(methods.isNotEmpty()) { "$tag: isRemoveNetworkModeSettings not found" }
        methods.forEach { method ->
            method.isAccessible = true
            check(
                Modifier.isStatic(method.modifiers) &&
                    method.returnType == Boolean::class.javaPrimitiveType
            ) { "$tag: unexpected isRemoveNetworkModeSettings signature" }
        }

        // 所有重载校验通过后再安装回调。
        methods.forEach { method ->
            HookHelper.hookBefore(method) { param ->
                try {
                    if (HookPrefs.getBoolean(key, false)) param.setResultValue(false)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: isRemoveNetworkModeSettings failed", t)
                }
            }
        }
    }
}
