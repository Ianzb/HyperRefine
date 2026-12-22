package cn.ianzb.hyperrefine.hook.remotecontroller

import android.view.View
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 禁用推广：同时拦截遥控器两套 Activity 基类的营销位设置，并隐藏已关闭推广的判定。
 */
class DisableAdsHook : BaseHook() {

    override val key: String = RemoteControllerKeys.DISABLE_ADS

    override fun init() {
        val loader = target.classLoader
        val operationClass = Reflect.findClass(
            "com.duokan.phone.remotecontroller.operation.Operation",
            loader,
        )
        val baseActivity = Reflect.findClass(
            "com.xiaomi.mitv.phone.remotecontroller.common.activity.BaseActivity",
            loader,
        )
        val homeBaseActivity = Reflect.findClass(
            "com.xiaomi.mitv.phone.remotecontroller.common.activity.HomeBaseActivity",
            loader,
        )
        val businessManager = Reflect.findClass(
            "com.duokan.phone.remotecontroller.operation.SHBusinessManager",
            loader,
        )

        val clickListenerClass = View.OnClickListener::class.java
        val setActionMarks = listOf(baseActivity, homeBaseActivity).map { owner ->
            val method = Reflect.findMethod(owner, "setActionMark", operationClass, clickListenerClass)
            validateActionMark(method, operationClass, clickListenerClass)
            method
        }
        val isUserClosedBanner = Reflect.findMethod(businessManager, "isUserClosedBanner")
        check(
            !Modifier.isStatic(isUserClosedBanner.modifiers) &&
                isUserClosedBanner.returnType == Boolean::class.javaPrimitiveType &&
                isUserClosedBanner.parameterTypes.isEmpty()
        ) { "$tag: unexpected isUserClosedBanner signature" }

        setActionMarks.forEach { method ->
            HookHelper.hookBefore(method) { param ->
                try {
                    val args = param.args
                    if (args.size != 2) {
                        HookHelper.log("$tag: unexpected setActionMark arg count=${args.size}")
                        return@hookBefore
                    }
                    val operation = args[0]
                    val listener = args[1]
                    if ((operation != null && !operationClass.isInstance(operation)) ||
                        (listener != null && !clickListenerClass.isInstance(listener))
                    ) {
                        HookHelper.log("$tag: unexpected setActionMark argument types")
                        return@hookBefore
                    }
                    param.setResultValue(null)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: setActionMark failed", t)
                }
            }
        }

        HookHelper.hookBefore(isUserClosedBanner) { param ->
            try {
                if (param.args.isNotEmpty()) {
                    HookHelper.log("$tag: unexpected isUserClosedBanner args")
                    return@hookBefore
                }
                param.setResultValue(true)
            } catch (t: Throwable) {
                HookHelper.log("$tag: isUserClosedBanner failed", t)
            }
        }
    }

    private fun validateActionMark(
        method: Method,
        operationClass: Class<*>,
        clickListenerClass: Class<*>,
    ) {
        check(
            !Modifier.isStatic(method.modifiers) &&
                method.returnType == Void.TYPE &&
                method.parameterTypes.size == 2 &&
                method.parameterTypes[0] == operationClass &&
                method.parameterTypes[1] == clickListenerClass
        ) { "$tag: unexpected setActionMark signature on ${method.declaringClass.name}" }
    }
}
