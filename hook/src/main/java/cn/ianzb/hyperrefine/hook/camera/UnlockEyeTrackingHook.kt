package cn.ianzb.hyperrefine.hook.camera

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 解锁眼部追踪：将相机能力检查中眼部追踪支持判定固定为 true。
 *
 * DexKit 锚点：使用 `applyTrackEyeEnable: ` 日志字符串的公开静态三参调用方
 * 所调用的唯一单参布尔静态方法。仅在实验室总开关与眼部追踪开关同时开启时生效。
 */
class UnlockEyeTrackingHook : BaseHook() {

    override val key: String = CameraKeys.UNLOCK_EYE_TRACKING

    override fun useDexKit(): Boolean = true

    private var supportMethod: Method? = null

    override fun initDexKit(): Boolean {
        supportMethod = requiredMember<Method>("track_eye_capability") { bridge ->
            val methods = bridge.findMethod {
                matcher {
                    returnType("boolean")
                    paramCount(1)
                    modifiers(Modifier.PUBLIC or Modifier.STATIC)
                    addCaller {
                        usingStrings("applyTrackEyeEnable: ")
                        modifiers(Modifier.PUBLIC or Modifier.STATIC)
                        paramCount(3)
                    }
                }
            }
            if (methods.size != 1) {
                throw NoSuchMethodException("$tag: expected 1 track-eye capability method, got ${methods.size}")
            }
            methods[0]
        }
        return true
    }

    override fun init() {
        val method = checkNotNull(supportMethod) { "$tag: track-eye capability method not resolved" }
        check(
            Modifier.isStatic(method.modifiers) &&
                Modifier.isPublic(method.modifiers) &&
                method.parameterCount == 1 &&
                method.returnType == Boolean::class.javaPrimitiveType
        ) { "$tag: unexpected track-eye capability signature: ${method.name}" }

        HookHelper.hookBefore(method) { param ->
            try {
                val active = CameraGatingPolicy.isEyeTrackingActive(
                    HookPrefs.getBoolean(CameraKeys.ENABLE_LAB, false),
                    HookPrefs.getBoolean(key, false),
                )
                if (active) {
                    param.setResultValue(true)
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: ${method.name} failed", t)
            }
        }
    }
}
