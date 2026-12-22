package cn.ianzb.hyperrefine.hook.camera

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 解锁超清画质：将 JPEG 画质映射路径依赖的设备能力检查固定为 true。
 *
 * DexKit 以 `pref_camera_jpegquality_key` 所在类的公开静态无参调用方为锚点，
 * 定位其调用的唯一无参布尔方法；方法签名不匹配或结果不唯一时拒绝挂载。
 */
class UnlockUltraQualityHook : BaseHook() {

    override val key: String = CameraKeys.UNLOCK_ULTRA_QUALITY

    override fun useDexKit(): Boolean = true

    private var supportMethod: Method? = null

    override fun initDexKit(): Boolean {
        supportMethod = requiredMember<Method>("jpeg_quality_support") { bridge ->
            val methods = bridge.findMethod {
                matcher {
                    returnType("boolean")
                    paramCount(0)
                    addCaller {
                        declaredClass { usingEqStrings("pref_camera_jpegquality_key") }
                        modifiers(Modifier.PUBLIC or Modifier.STATIC)
                        paramCount(0)
                        addInvoke("Landroid/content/res/Resources;->getString(I)Ljava/lang/String;")
                    }
                }
            }
            if (methods.size != 1) {
                throw NoSuchMethodException("$tag: expected 1 jpeg quality support method, got ${methods.size}")
            }
            methods[0]
        }
        return true
    }

    override fun init() {
        val method = checkNotNull(supportMethod) { "$tag: jpeg quality support method not resolved" }
        check(
            method.parameterCount == 0 &&
                method.returnType == Boolean::class.javaPrimitiveType
        ) { "$tag: unexpected jpeg quality support signature: ${method.name}" }

        HookHelper.hookBefore(method) { param ->
            try {
                if (HookPrefs.getBoolean(key, false)) {
                    param.setResultValue(true)
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: ${method.name} failed", t)
            }
        }
    }
}
