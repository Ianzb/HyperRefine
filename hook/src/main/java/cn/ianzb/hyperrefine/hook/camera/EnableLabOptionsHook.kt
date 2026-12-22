package cn.ianzb.hyperrefine.hook.camera

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 开启实验室选项：拦截系统属性读取方法，对 `camera.lab.options` 返回 true。
 *
 * 定位特征为同时使用 `getBoolean`、`SystemProperties` 与异常日志字符串的属性读取方法；
 * 仅覆盖该特定属性，其它属性读取保持原行为。
 */
class EnableLabOptionsHook : BaseHook() {

    override val key: String = CameraKeys.ENABLE_LAB

    override fun useDexKit(): Boolean = true

    private var propertyReader: Method? = null

    override fun initDexKit(): Boolean {
        propertyReader = requiredMember<Method>("system_property_reader") { bridge ->
            val methods = bridge.findMethod {
                matcher {
                    usingStrings(
                        "getBoolean",
                        "SystemProperties",
                        "Exception while getting system property: ",
                    )
                }
            }
            if (methods.size != 1) {
                throw NoSuchMethodException("$tag: expected 1 system property reader, got ${methods.size}")
            }
            methods[0]
        }
        return true
    }

    override fun init() {
        val method = checkNotNull(propertyReader) { "$tag: system property reader not resolved" }
        check(
            Modifier.isStatic(method.modifiers) &&
                Modifier.isPublic(method.modifiers) &&
                method.parameterCount == 2 &&
                method.parameterTypes[0] == String::class.java &&
                method.parameterTypes[1] == Boolean::class.javaPrimitiveType &&
                method.returnType == Boolean::class.javaPrimitiveType
        ) { "$tag: unexpected system property reader signature: ${method.name}" }

        HookHelper.hookBefore(method) { param ->
            try {
                val enabled = HookPrefs.getBoolean(key, false)
                val propertyName = param.args.getOrNull(0) as? String
                if (CameraGatingPolicy.shouldForceLabOption(enabled, propertyName)) {
                    param.setResultValue(true)
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: ${method.name} failed", t)
            }
        }
    }
}
