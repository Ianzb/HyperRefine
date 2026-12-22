package cn.ianzb.hyperrefine.hook.aivision

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

class AiCaptionsHook : BaseHook() {

    override val key: String = AiVisionKeys.FORCE_CAPTIONS

    override fun init() {
        val capabilities = Reflect.findClass("a6.f2", target.classLoader)
        val methods = listOf("r", "v", "x").map { name ->
            val method = Reflect.findMethod(capabilities, name)
            check(
                Modifier.isStatic(method.modifiers) &&
                    method.returnType == Boolean::class.javaObjectType
            ) { "$tag: unexpected capture capability signature $name" }
            method
        }
        methods.forEach { method ->
            HookHelper.hookBefore(method) { param -> param.setResultValue(true) }
        }
    }
}
