package cn.ianzb.hyperrefine.hook.assistant

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.util.concurrent.atomic.AtomicInteger
import android.view.View

/**
 * 负一屏上滑返回：合并动画强制反向。
 *
 * 背景（思路参考 HyperAssistant，独立实现）：负一屏上滑返回时，系统会把返回并入既有过渡
 * （`handleMergeAnimation`，transition type 1021）；这条路径上官方实现可能继续按「打开方向」
 * 播放，表现为返回动画先播一半再跳回去。本 Hook 分两步：
 *
 * 1. `HyperViewScaleRemoteTransition.handleMergeAnimation` 命中「type=1021 且 mOpenScene=true」
 *    时举旗；
 * 2. 紧随其后的 `HyperViewScaleAnimationImpl.reverseAnimationWhenMerge` 把 `reverseToStart`
 *    参数（第 2 个实参）置 true，交给小米自己的实现按返回方向播放动画。
 *
 * 目标进程：`com.miui.personalassistant`。
 */
class AssistantForceReverseHook : BaseHook() {

    override val key: String = AssistantKeys.FORCE_REVERSE_MERGE

    private val reverseDuringMerge = ThreadLocal<Boolean>()
    private val logCount = AtomicInteger(0)

    override fun init() {
        val loader = target.classLoader
        AssistantHvsSupport.installWithRetry(tag) { install(loader) }
    }

    private fun install(loader: ClassLoader?): Boolean {
        val transition = AssistantHvsSupport.findClass(HVS_REMOTE_TRANSITION, loader) ?: return false
        val impl = AssistantHvsSupport.findClass(HVS_ANIMATION_IMPL, loader) ?: return false
        val merge = transition.declaredMethods.singleOrNull {
            it.name == "handleMergeAnimation" && it.parameterCount == 4 &&
                it.parameterTypes[0].name == "android.window.TransitionInfo"
        } ?: return false
        val reverse = impl.declaredMethods.singleOrNull {
            it.name == "reverseAnimationWhenMerge" && it.parameterCount == 5 &&
                it.parameterTypes[1] == Boolean::class.javaPrimitiveType && it.parameterTypes[3] == View::class.java
        } ?: return false

        HookHelper.intercept(merge) { chain ->
            val info = chain.args.firstOrNull()
            val type = info?.let { runCatching { Reflect.callMethod(it, "getType") as? Int }.getOrNull() }
            val openScene = chain.thisObject?.let { self ->
                runCatching { Reflect.getObjectField(self, "mOpenScene") as? Boolean }.getOrNull()
            } == true
            val previous = reverseDuringMerge.get()
            reverseDuringMerge.set(type == 1021 && openScene)
            try {
                chain.proceed()
            } finally {
                if (previous == null) reverseDuringMerge.remove() else reverseDuringMerge.set(previous)
            }
        }
        HookHelper.intercept(reverse) { chain ->
            val source = chain.args.getOrNull(3) as? View
            val forceReverse = source != null && reverseDuringMerge.get() == true
            val result = if (forceReverse && chain.args[1] != true) {
                val args = chain.args.toTypedArray()
                args[1] = true
                chain.proceed(args)
            } else {
                chain.proceed()
            }
            if (result == true && source != null) {
                source.post { AssistantReturnFlight.onNativeReverse(source) }
            }
            if (forceReverse && logCount.getAndIncrement() < 10) {
                HookHelper.log("$tag: native merge reversed=${result == true}")
            }
            result
        }
        return true
    }

    private companion object {
        const val HVS_REMOTE_TRANSITION = "android.app.hyperviewscale.HyperViewScaleRemoteTransition"
        const val HVS_ANIMATION_IMPL = "android.app.hyperviewscale.HyperViewScaleAnimationImpl"
    }
}
