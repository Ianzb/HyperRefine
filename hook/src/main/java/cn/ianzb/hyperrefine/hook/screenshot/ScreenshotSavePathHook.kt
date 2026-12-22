package cn.ianzb.hyperrefine.hook.screenshot

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 截图保存到 `Pictures/Screenshots`。
 *
 * 同时覆盖两条保存链路：
 * - 旧链路：`Util.o()` 决定使用 Pictures 还是 DCIM，开启时固定返回 true；
 * - 新链路：混淆类 `g1.p.h()`（DexKit 通过 `gallery_screenshots_version` 字符串、静态无参返回 String 锚定），
 *   开启时固定返回 `Pictures/Screenshots`。
 * 两处锚点均校验失败时不挂载任何一处，保持原保存目录。
 */
class ScreenshotSavePathHook : BaseHook() {

    override val key: String = ScreenshotKeys.SAVE_TO_PICTURES

    override fun useDexKit(): Boolean = true

    private var modernSavePathMethod: Method? = null

    override fun initDexKit(): Boolean {
        val method = requiredMember<Method>("modern_save_path") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("gallery_screenshots_version")
                    returnType("java.lang.String")
                    paramCount(0)
                    modifiers(Modifier.PUBLIC or Modifier.STATIC)
                }
            }.singleOrNull()
                ?: throw IllegalStateException("$tag: modern screenshot save path method not found")
        }
        validateModernMethod(method)
        modernSavePathMethod = method
        HookHelper.log("$tag: resolved modern save path ${method.declaringClass.name}.${method.name}()")
        return true
    }

    override fun init() {
        val util = ScreenshotReflection.requireClass(
            "com.miui.screenshot.util.Util",
            target.classLoader,
        )
        val legacyMethod = ScreenshotReflection.requireMethod(
            util,
            "o",
            Boolean::class.javaPrimitiveType!!,
            static = true,
            public = true,
        )
        val modernMethod = modernSavePathMethod
            ?: throw IllegalStateException("$tag: modern screenshot save path method not resolved")
        validateModernMethod(modernMethod)
        check(modernMethod.declaringClass != util) {
            "$tag: modern save path anchor unexpectedly points to legacy Util"
        }

        HookHelper.hookBefore(legacyMethod) { param ->
            try {
                val override = ScreenshotSavePathPolicy.legacyUsePicturesOverride(
                    HookPrefs.getBoolean(key, false),
                )
                if (override != null) param.setResultValue(override)
            } catch (t: Throwable) {
                HookHelper.log("$tag: legacy save path hook failed", t)
            }
        }
        HookHelper.hookBefore(modernMethod) { param ->
            try {
                if (param.args.isNotEmpty()) return@hookBefore
                val override = ScreenshotSavePathPolicy.modernRelativePathOverride(
                    HookPrefs.getBoolean(key, false),
                )
                if (override != null) param.setResultValue(override)
            } catch (t: Throwable) {
                HookHelper.log("$tag: modern save path hook failed", t)
            }
        }
    }

    private fun validateModernMethod(method: Method) {
        check(
            Modifier.isPublic(method.modifiers) &&
                Modifier.isStatic(method.modifiers) &&
                method.returnType == String::class.java &&
                method.parameterCount == 0 &&
                !Modifier.isAbstract(method.modifiers) &&
                !Modifier.isNative(method.modifiers) &&
                !method.isBridge &&
                !method.isSynthetic,
        ) {
            "$tag: unexpected modern save path signature: ${method.declaringClass.name}.${method.name}"
        }
        method.isAccessible = true
    }
}
