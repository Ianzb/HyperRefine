package cn.ianzb.hyperrefine.hook.joyose

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 开启性能调度（GPU Tuner）：读取 GPU Tuner 开关时固定返回开启。
 */
class EnableGpuTunerHook : BaseHook() {

    override val key: String = JoyoseKeys.ENABLE_GPU_TUNER

    override fun useDexKit(): Boolean = true

    private var switchMethod: Method? = null

    override fun initDexKit(): Boolean {
        val method = requiredMember<Method>("gpu_tuner_switch") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("GPUTUNER_SWITCH")
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramCount(0)
                }
            }.singleOrNull() ?: throw NoSuchMethodException("$tag: GPU Tuner switch getter not found")
        }
        switchMethod = method
        return true
    }

    override fun init() {
        val method = switchMethod ?: error("$tag: GPU Tuner switch getter not initialized")
        check(
            !Modifier.isStatic(method.modifiers) &&
                method.returnType == Boolean::class.javaPrimitiveType &&
                method.parameterTypes.isEmpty()
        ) { "$tag: unexpected GPU Tuner switch signature" }

        HookHelper.hookBefore(method) { param ->
            try {
                if (param.args.isNotEmpty()) {
                    HookHelper.log("$tag: unexpected GPU Tuner switch args")
                    return@hookBefore
                }
                param.setResultValue(true)
            } catch (t: Throwable) {
                HookHelper.log("$tag: GPU Tuner switch failed", t)
            }
        }
    }
}
