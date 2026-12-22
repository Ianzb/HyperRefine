package cn.ianzb.hyperrefine.hook.mediaeditor

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 去除最小裁剪尺寸限制：将裁剪下限计算方法固定返回 0。
 *
 * DexKit 锚点：无参、返回 `int`、`final`、使用常量 `0.5f` 且调用 `Math.max(int, int)` 的方法；
 * 命中方法签名不符时安装失败，保持宿主原下限。
 */
class UnlockMinimumCropHook : BaseHook() {

    override val key: String = MediaEditorKeys.UNLOCK_MIN_CROP

    override fun useDexKit(): Boolean = true

    private var limitMethods: List<Method> = emptyList()

    override fun initDexKit(): Boolean {
        limitMethods = requiredMemberList<Method>("minimum_crop_limit_methods") { bridge ->
            bridge.findMethod {
                matcher {
                    returnType("int")
                    paramCount(0)
                    usingNumbers(MIN_CROP_SIZE)
                    modifiers(Modifier.FINAL)
                    addInvoke(MATH_MAX_INVOKE)
                }
            }
        }
        limitMethods.forEach { method ->
            check(
                method.returnType == Int::class.javaPrimitiveType &&
                    method.parameterCount == 0 &&
                    Modifier.isFinal(method.modifiers)
            ) { "$tag: unexpected minimum crop limit signature: ${method.name}" }
        }
        return true
    }

    override fun init() {
        check(limitMethods.isNotEmpty()) { "$tag: no minimum crop limit methods resolved" }
        limitMethods.forEach { method ->
            HookHelper.hookBefore(method) { param ->
                try {
                    if (HookPrefs.getBoolean(key, false)) param.setResultValue(0)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: ${method.name} override failed", t)
                }
            }
        }
    }

    private companion object {
        const val MIN_CROP_SIZE = 0.5f
        const val MATH_MAX_INVOKE = "Ljava/lang/Math;->max(II)I"
    }
}
