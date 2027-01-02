package cn.ianzb.hyperrefine.hook.assistant

import android.os.Bundle
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.rule.HookSkippedException
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.util.concurrent.atomic.AtomicInteger

/**
 * 负一屏圆角缩放过渡过滤放行（系统界面 / WindowManager Shell）。
 *
 * 桌面（Launcher）注册了通用的远程过渡过滤，会接管所有「桌面 → 标准应用」的打开与返回过渡
 * （`RemoteTransitionHandler` 优先于 `MiuiTransitionHandler`），导致负一屏注入的 202 圆角缩放
 * 动画被桌面远程过渡抢占。这里在 `TransitionFilter.matches(TransitionInfo)` 前检查过渡数据：
 * 带 `SCALE_SOURCE_MARKER` 标记且类型为 101 / 102 的过渡不匹配任何远程过滤，交给系统
 * `MiuiTransitionHandler` 使用缩放数据播放打开 / 缩回动画；普通桌面图标过渡没有标记，不受影响。
 *
 * 目标进程：系统界面（`com.android.systemui`）。
 */
class AssistantShellScaleHook : BaseHook() {

    override val key: String = AssistantKeys.OPEN_ANIM

    override val keys: List<String> = listOf(AssistantKeys.OPEN_ANIM)

    private val logCount = AtomicInteger(0)
    private val failCount = AtomicInteger(0)

    override fun init() {
        val loader = target.classLoader ?: throw HookSkippedException("systemui class loader unavailable")
        val filterClass = Reflect.findClassIfExists(TRANSITION_FILTER, loader)
            ?: throw HookSkippedException("$TRANSITION_FILTER not found")
        val method = filterClass.declaredMethods.firstOrNull { candidate ->
            candidate.name == "matches" &&
                candidate.parameterTypes.size == 1 &&
                candidate.parameterTypes[0].name == TRANSITION_INFO
        } ?: throw HookSkippedException("TransitionFilter.matches(TransitionInfo) not found")

        HookHelper.deoptimize(method)
        HookHelper.hookBefore(method) { param ->
            val info = param.args.getOrNull(0) ?: return@hookBefore
            if (isAssistantScaleTransition(info)) {
                param.setResultValue(false)
                if (logCount.getAndIncrement() < 12) {
                    HookHelper.log("$tag: bypass remote filter for assistant scale transition")
                }
            }
        }
        val controller = Reflect.findClassIfExists(
            "com.android.wm.shell.common.transition.MiuiScaleUpDownController", loader
        )
        controller?.declaredMethods?.singleOrNull {
            it.name == "prepareScaleAnimation" && it.parameterCount == 3 &&
                it.parameterTypes[0].name == TRANSITION_INFO
        }?.let { prepare ->
            HookHelper.deoptimize(prepare)
            HookHelper.intercept(prepare) { chain ->
                val adjustment = runCatching { prepareChange(chain.args.firstOrNull()) }.getOrNull()
                try {
                    chain.proceed()
                } finally {
                    adjustment?.let { (change, mode) -> Reflect.setObjectField(change, "mMode", mode) }
                }
            }
        }
        HookHelper.log("$tag: shell scale filter hook installed")
    }

    // 仅在系统构建背景层期间适配模式，后续分发和手势仍使用原始任务模式。
    private fun prepareChange(info: Any?): Pair<Any, Int>? {
        if (info == null || !isAssistantScaleTransition(info)) return null
        val stub = Reflect.callMethod(info, "getMiuiTransitionInfo") ?: return null
        val data = Reflect.callMethod(stub, "getDataForScale") as? Bundle ?: return null
        val type = data.getInt("type")
        val changes = Reflect.callMethod(info, "getChanges") as? List<*> ?: return null
        var candidate: Pair<Any, Int>? = null
        for (change in changes.filterNotNull()) {
            val mode = Reflect.callMethod(change, "getMode") as? Int ?: return null
            if (mode == type - 100) return null
            if (AssistantAnimPolicy.prepareMode(type, mode) == null) continue
            val task = Reflect.callMethod(change, "getTaskInfo") as? android.app.ActivityManager.RunningTaskInfo ?: continue
            if (task.baseActivity?.packageName == "com.miui.home") continue
            if (candidate != null) return null
            candidate = change to mode
        }
        val (change, mode) = candidate ?: return null
        val normalized = AssistantAnimPolicy.prepareMode(type, mode) ?: return null
        Reflect.setObjectField(change, "mMode", normalized)
        return candidate
    }

    private fun isAssistantScaleTransition(info: Any): Boolean = runCatching {
        val stub = Reflect.callMethod(info, "getMiuiTransitionInfo") ?: return@runCatching false
        val data = Reflect.callMethod(stub, "getDataForScale") as? Bundle ?: return@runCatching false
        if (!data.getBoolean(AssistantAnimPolicy.SCALE_SOURCE_MARKER, false)) return@runCatching false
        val type = data.getInt("type")
        type == SCALE_UP_TYPE || type == SCALE_DOWN_TYPE
    }.onFailure {
        if (failCount.getAndIncrement() < 8) HookHelper.log("$tag: inspect transition failed", it)
    }.getOrDefault(false)

    private companion object {
        const val TRANSITION_FILTER = "android.window.TransitionFilter"
        const val TRANSITION_INFO = "android.window.TransitionInfo"
        const val SCALE_UP_TYPE = 101
        const val SCALE_DOWN_TYPE = 102
    }
}
