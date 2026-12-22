package cn.ianzb.hyperrefine.hook.contentextension

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

/**
 * 开放双指长按识别能力。
 */
class DoublePressHook : BaseHook() {

    override val key: String = ContentExtensionKeys.DOUBLE_PRESS

    override fun init() {
        val loader = target.classLoader
        val catcherUtilClass = Reflect.findClass(
            "com.miui.contentextension.utils.ContentCatcherUtil",
            loader,
        )
        val supportMethod = Reflect.findMethod(
            catcherUtilClass,
            "isCatcherSupportDoublePress",
            Context::class.java,
        )
        check(
            Modifier.isStatic(supportMethod.modifiers) &&
                supportMethod.returnType == Boolean::class.javaPrimitiveType
        ) {
            "$tag: unexpected isCatcherSupportDoublePress signature"
        }

        HookHelper.hookBefore(supportMethod) { param ->
            runCatching {
                if (param.args.getOrNull(0) is Context) {
                    param.setResultValue(true)
                }
            }.onFailure { HookHelper.log("$tag: unlock double press failed", it) }
        }
    }
}
