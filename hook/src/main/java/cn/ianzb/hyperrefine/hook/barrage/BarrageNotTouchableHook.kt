package cn.ianzb.hyperrefine.hook.barrage

import android.view.View
import android.view.WindowManager
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Method
import java.lang.reflect.Modifier

class BarrageNotTouchableHook : BaseHook() {

    override val key: String = BarrageKeys.NOT_TOUCHABLE

    override fun init() {
        val loader = target.classLoader
        val windowClass = Reflect.findClass("com.xiaomi.barrage.utils.BarrageWindowUtils", loader)
        val handlerClass = Reflect.findClass(
            "com.xiaomi.barrage.utils.BarrageWindowUtils\$ComputeInternalInsetsHandler",
            loader,
        )
        val invoke = Reflect.findMethod(
            handlerClass,
            "invoke",
            Any::class.java,
            Method::class.java,
            Array<Any>::class.java,
        )
        check(!Modifier.isStatic(invoke.modifiers) && invoke.returnType == Any::class.java) {
            "$tag: unexpected ComputeInternalInsetsHandler.invoke signature"
        }

        val outerField = Reflect.findField(handlerClass, "this\$0")
        check(!Modifier.isStatic(outerField.modifiers) && windowClass.isAssignableFrom(outerField.type)) {
            "$tag: unexpected this\$0 field"
        }
        val paramsField = Reflect.findField(windowClass, "mWindowParams")
        check(
            !Modifier.isStatic(paramsField.modifiers) &&
                paramsField.type == WindowManager.LayoutParams::class.java
        ) {
            "$tag: unexpected mWindowParams field"
        }
        val windowManagerField = Reflect.findField(windowClass, "mWindowManager")
        check(
            !Modifier.isStatic(windowManagerField.modifiers) &&
                windowManagerField.type == WindowManager::class.java
        ) {
            "$tag: unexpected mWindowManager field"
        }
        val viewField = Reflect.findField(windowClass, "mView")
        check(!Modifier.isStatic(viewField.modifiers) && viewField.type == View::class.java) {
            "$tag: unexpected mView field"
        }
        val touchableField = Reflect.findField(windowClass, "mWindowTouchable")
        check(
            !Modifier.isStatic(touchableField.modifiers) &&
                touchableField.type == Boolean::class.javaPrimitiveType
        ) {
            "$tag: unexpected mWindowTouchable field"
        }

        HookHelper.hookBefore(invoke) { param ->
            val method = param.args.getOrNull(1) as? Method ?: return@hookBefore
            if (method.name != "onComputeInternalInsets") return@hookBefore
            val outer = runCatching { outerField.get(param.thisObject) }.getOrNull() ?: return@hookBefore
            val updated = runCatching {
                val params = paramsField.get(outer) as? WindowManager.LayoutParams
                    ?: error("mWindowParams unavailable")
                val windowManager = windowManagerField.get(outer) as? WindowManager
                    ?: error("mWindowManager unavailable")
                val view = viewField.get(outer) as? View ?: error("mView unavailable")
                val touchable = touchableField.getBoolean(outer)
                if (touchable ||
                    params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE == 0
                ) {
                    touchableField.setBoolean(outer, false)
                    params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    windowManager.updateViewLayout(view, params)
                }
                true
            }.onFailure { error ->
                HookHelper.log("$tag: make barrage non-touchable failed", error)
            }.getOrDefault(false)
            if (updated) param.setResultValue(null)
        }
    }
}
