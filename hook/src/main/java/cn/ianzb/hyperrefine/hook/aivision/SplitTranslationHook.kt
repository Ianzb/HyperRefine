package cn.ianzb.hyperrefine.hook.aivision

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

class SplitTranslationHook : BaseHook() {

    override val key: String = AiVisionKeys.UNLOCK_SPLIT_TRANSLATION

    override fun init() {
        val loader = target.classLoader
        val capabilities = Reflect.findClass("a6.f2", loader)
        val splitScreen = Reflect.findClass("a6.c2", loader)
        val splitTranslation = Reflect.findMethod(capabilities, "w")
        val skipSplit = Reflect.findMethod(splitScreen, "j")
        listOf(splitTranslation, skipSplit).forEach { method ->
            check(
                Modifier.isStatic(method.modifiers) &&
                    method.returnType == Boolean::class.javaPrimitiveType
            ) { "$tag: unexpected split translation signature ${method.name}" }
            HookHelper.hookBefore(method) { param -> param.setResultValue(true) }
        }
    }
}
