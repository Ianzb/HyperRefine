package cn.ianzb.hyperrefine.hook.assistant

import android.content.res.Configuration
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.rule.HookSkippedException
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.HookParam
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.util.concurrent.atomic.AtomicInteger

/**
 * 负一屏「返回缩回动画」的 system_server 侧关联。
 *
 * 系统在应用关闭时（`ActivityRecord` 记录了 102 / 103 圆角缩放启动参数）会写入 `dataForScale`
 * 并在关闭过渡的 `TransitionImpl.onReadyForScale` 中调用 `shouldApplyScaleDown`：只有当进入页
 * （如桌面 `Launcher`）的 `relatedActivity` 指向正在退出的应用 Activity 时才放行缩回动画。
 * 普通桌面图标启动会由 `ActivityRecordImpl.init` 通过 `sourceRecord` 建立该关联，但负一屏是
 * Launcher 上的悬浮窗（不是 Activity），启动时 `sourceRecord == null`，关联缺失导致关闭动画被跳过。
 *
 * 本 Hook 在 `shouldApplyScaleDown` 执行前，按系统相同的 `Transition.mTargets` / `info.changes`
 * 对应关系收集进入与退出 Activity；仅当进入页是桌面、退出应用由圆角缩放启动且没有来源 Activity
 * （即非应用内启动）时才把进入页关联到该退出应用，方向需一致；已有原生关联时不改写。
 * 随后系统原有判定逻辑照常校验并播放缩回动画，不复制系统动画逻辑。
 *
 * 目标进程：system_server（`system`）。开关变更需重启设备生效。
 */
class AssistantCloseScaleHook : BaseHook() {

    override val key: String = AssistantKeys.RETURN_FLIGHT

    override val keys: List<String> = listOf(AssistantKeys.RETURN_FLIGHT)

    private val logCount = AtomicInteger(0)

    override fun init() {
        val loader = target.classLoader ?: throw HookSkippedException("system_server class loader unavailable")
        val transitionImpl = Reflect.findClassIfExists(TRANSITION_IMPL, loader)
            ?: throw HookSkippedException("$TRANSITION_IMPL not found")
        val method = transitionImpl.declaredMethods.firstOrNull { candidate ->
            candidate.name == "shouldApplyScaleDown" &&
                candidate.parameterTypes.size == 1 &&
                candidate.parameterTypes[0].name == TRANSITION_INFO
        } ?: throw HookSkippedException("TransitionImpl.shouldApplyScaleDown(TransitionInfo) not found")

        // 校验关键反射结构，缺失时明确标记未生效而不是静默无效。
        val transitionClass = Reflect.findClassIfExists(TRANSITION, loader)
            ?: throw HookSkippedException("$TRANSITION not found")
        if (runCatching { Reflect.findField(transitionImpl, "mTransition") }.isFailure) {
            throw HookSkippedException("TransitionImpl.mTransition unavailable")
        }
        if (runCatching { Reflect.findField(transitionClass, "mTargets") }.isFailure) {
            throw HookSkippedException("Transition.mTargets unavailable")
        }
        val activityClass = Reflect.findClassIfExists(ACTIVITY_RECORD, loader)
            ?: throw HookSkippedException("$ACTIVITY_RECORD not found")
        if (runCatching { Reflect.findField(activityClass, "mHyperStub") }.isFailure) {
            throw HookSkippedException("ActivityRecord.mHyperStub unavailable")
        }
        if (!hasMethod(activityClass, "isActivityTypeHome", 0)) {
            throw HookSkippedException("ActivityRecord.isActivityTypeHome unavailable")
        }
        val stubClass = Reflect.findClassIfExists(ACTIVITY_RECORD_STUB, loader)
            ?: throw HookSkippedException("$ACTIVITY_RECORD_STUB not found")
        for (required in REQUIRED_STUB_METHODS) {
            if (!hasMethod(stubClass, required.first, required.second)) {
                throw HookSkippedException("ActivityRecordStub.${required.first} unavailable")
            }
        }
        val infoClass = Reflect.findClassIfExists(TRANSITION_INFO, loader)
            ?: throw HookSkippedException("$TRANSITION_INFO not found")
        if (!hasMethod(infoClass, "getChanges", 0)) {
            throw HookSkippedException("TransitionInfo.getChanges unavailable")
        }

        HookHelper.deoptimize(method)
        HookHelper.hookBefore(method) { param -> linkRelatedActivity(param) }
        // 整个 Task 退到后台时没有 finishIfPossible，系统也不会自动生成缩回数据。
        transitionImpl.declaredMethods.singleOrNull {
            it.name == "onReadyForScale" && it.parameterCount == 2 && it.parameterTypes[0] == infoClass &&
                it.parameterTypes[1].name == "com.android.server.wm.DisplayContent"
        }?.let { ready ->
            safeBefore(ready, "assistant_task_close") { param ->
                val display = param.args[1] ?: return@safeBefore
                val info = param.args[0] ?: return@safeBefore
                if (call(info, "getType") !in listOf(2, 4)) return@safeBefore
                val data = scaleData(display) ?: return@safeBefore
                if (data.getInt("type") != 0) return@safeBefore
                val exit = homeReturnExit(param) ?: return@safeBefore
                if (readField(exit, "mDisplayContent") !== display) return@safeBefore
                val stub = readField(exit, "mHyperStub") ?: return@safeBefore
                call(stub, "assignmentForScale", false)
            }
            // 分屏、旋转等路径会提前退出，不能把未消费的缩回数据带入下一次转场。
            safeAfter(ready, "assistant_clear_skipped_close") { param ->
                val data = scaleData(param.args[1] ?: return@safeAfter) ?: return@safeAfter
                if (data.getInt("type") == 102 && data.getBoolean(AssistantAnimPolicy.SCALE_SOURCE_MARKER)) {
                    data.clear()
                }
            }
        }
        safeAfter(method, "assistant_task_relation") { param ->
            if (param.result != false) return@safeAfter
            val exit = homeReturnExit(param) ?: return@safeAfter
            val data = scaleData(readField(exit, "mDisplayContent") ?: return@safeAfter) ?: return@safeAfter
            if (data.getInt("type") == 102 && data.getBoolean(AssistantAnimPolicy.SCALE_SOURCE_MARKER)) {
                param.setResultValue(true)
                if (logCount.getAndIncrement() < 12) HookHelper.log("$tag: verified task return to home")
            }
        }
        HookHelper.log("$tag: close scale relation hook installed")
    }

    private fun scaleData(display: Any): android.os.Bundle? {
        val stub = readField(display, "mDisplayContentStub") ?: return null
        return call(stub, "getDataForScale") as? android.os.Bundle
    }

    private fun homeReturnExit(param: HookParam): Any? {
        val info = param.args.firstOrNull() ?: return null
        val transition = readField(param.thisObject ?: return null, "mTransition") ?: return null
        val targets = readField(transition, "mTargets") as? List<*> ?: return null
        val changes = call(info, "getChanges") as? List<*> ?: return null
        if (changes.size != targets.size) return null
        var home: Any? = null
        var exit: Any? = null
        for (i in changes.indices) {
            val mode = call(changes[i] ?: continue, "getMode") as? Int ?: continue
            if (mode !in 1..4) continue
            val container = readField(targets[i] ?: continue, "mContainer") ?: continue
            val ar = call(container, "asActivityRecord")
                ?: call(container, "asTask")?.let { call(it, "getTopMostActivity") } ?: continue
            if (mode == 1 || mode == 3) {
                if (call(ar, "isActivityTypeHome") != true) return null
                home = ar
            } else {
                if (exit != null && exit !== ar) return null
                exit = ar
            }
        }
        val source = exit ?: return null
        if (home == null || !isRoundedLaunch(source) || fromActivityForScale(source) != null) return null
        val orientation = orientationOf(source)
        if (orientation <= 0 || orientation != orientationOf(home)) return null
        return source
    }

    private fun linkRelatedActivity(param: HookParam) {
        val info = param.args.getOrNull(0) ?: return
        val impl = param.thisObject ?: return
        val transition = readField(impl, "mTransition") ?: return
        val targets = readField(transition, "mTargets") as? List<*> ?: return
        val changes = call(info, "getChanges") as? List<*> ?: return
        if (changes.isEmpty() || changes.size != targets.size) return

        val enter = ArrayList<Any>(2)
        val exit = ArrayList<Any>(2)
        for (index in changes.indices) {
            val change = changes[index] ?: continue
            val target = targets[index] ?: continue
            val container = readField(target, "mContainer") ?: continue
            val activity = call(container, "asActivityRecord") ?: continue
            val mode = call(change, "getMode") as? Int ?: continue
            when (mode) {
                2, 4 -> exit.add(activity)
                1, 3 -> enter.add(activity)
            }
        }
        if (enter.isEmpty() || exit.isEmpty()) return

        val roundedExit = exit.filter { isRoundedLaunch(it) }
        if (roundedExit.isEmpty()) return

        for (enterActivity in enter) {
            val enterIsHome = runCatching {
                Reflect.callMethod(enterActivity, "isActivityTypeHome") as? Boolean ?: false
            }.onFailure {
                logFailOnce("read isActivityTypeHome failed", it)
            }.getOrDefault(false)
            if (!enterIsHome) continue
            val relatedResult = runCatching { relatedActivityOf(enterActivity) }
            if (relatedResult.isFailure) {
                logFailOnce("read relatedActivity failed", relatedResult.exceptionOrNull())
                continue
            }
            val related = relatedResult.getOrNull()
            val alreadyLinked = related != null && exit.any { it === related }
            val enterOrientation = orientationOf(enterActivity)
            for (exitActivity in roundedExit) {
                val exitHasSource = runCatching { fromActivityForScale(exitActivity) != null }
                    .onFailure {
                        logFailOnce("read fromActivityForScale failed", it)
                    }
                    .getOrDefault(true)
                if (exitHasSource) continue
                val exitOrientation = orientationOf(exitActivity)
                if (!AssistantAnimPolicy.shouldLinkCloseScale(
                        enterIsHome = true,
                        enterOrientation = enterOrientation,
                        exitOrientation = exitOrientation,
                        alreadyLinkedToExit = alreadyLinked,
                        exitRounded = true,
                        exitHasSourceActivity = false,
                    )
                ) {
                    continue
                }
                if (setRelatedActivity(enterActivity, exitActivity)) {
                    if (logCount.getAndIncrement() < 12) {
                        HookHelper.log("$tag: linked enter=$enterActivity <- exit=$exitActivity orientation=$enterOrientation")
                    }
                    break
                }
            }
        }
    }

    private fun isRoundedLaunch(activity: Any): Boolean = runCatching {
        val stub = Reflect.getObjectField(activity, "mHyperStub") ?: return@runCatching false
        val rounded = Reflect.callMethod(stub, "isLaunchedFromRoundedView") as? Boolean ?: return@runCatching false
        if (!rounded || !isAssistantCaller(activity)) return@runCatching false
        val type = Reflect.callMethod(stub, "getAnimationType") as? Int ?: return@runCatching false
        AssistantAnimPolicy.isRoundedAnimationType(type)
    }.onFailure {
        logFailOnce("read rounded launch failed", it)
    }.getOrDefault(false)

    private fun fromActivityForScale(activity: Any): Any? {
        val stub = Reflect.getObjectField(activity, "mHyperStub") ?: return null
        return Reflect.callMethod(stub, "getFromActivityForScale")
    }

    private fun orientationOf(activity: Any): Int = runCatching {
        (Reflect.callMethod(activity, "getConfiguration") as? Configuration)?.orientation ?: -1
    }.onFailure {
        logFailOnce("read configuration failed", it)
    }.getOrDefault(-1)

    private fun relatedActivityOf(activity: Any): Any? {
        val stub = Reflect.getObjectField(activity, "mHyperStub") ?: return null
        return Reflect.callMethod(stub, "getRelatedActivity")
    }

    private fun setRelatedActivity(enter: Any, exit: Any): Boolean = runCatching {
        val stub = Reflect.getObjectField(enter, "mHyperStub") ?: return@runCatching false
        Reflect.callMethod(stub, "setRelatedActivity", exit)
        true
    }.onFailure {
        logFailOnce("setRelatedActivity failed", it)
    }.getOrDefault(false)

    private fun readField(instance: Any, name: String): Any? = runCatching {
        Reflect.getObjectField(instance, name)
    }.onFailure {
        logFailOnce("read $name failed", it)
    }.getOrNull()

    private fun call(instance: Any, name: String, vararg args: Any?): Any? = runCatching {
        Reflect.callMethod(instance, name, *args)
    }.onFailure {
        logFailOnce("call $name failed", it)
    }.getOrNull()

    private fun hasMethod(clazz: Class<*>, name: String, argc: Int): Boolean {
        var current: Class<*>? = clazz
        while (current != null) {
            if (current.declaredMethods.any { it.name == name && it.parameterTypes.size == argc }) return true
            current = current.superclass
        }
        return false
    }

    private fun logFailOnce(message: String, error: Throwable?) {
        if (logCount.getAndIncrement() < 12) {
            if (error == null) HookHelper.log("$tag: $message") else HookHelper.log("$tag: $message", error)
        }
    }

    private companion object {
        const val TRANSITION_IMPL = "com.android.server.wm.TransitionImpl"
        const val TRANSITION = "com.android.server.wm.Transition"
        const val ACTIVITY_RECORD = "com.android.server.wm.ActivityRecord"
        const val ACTIVITY_RECORD_STUB = "com.android.server.wm.ActivityRecordStub"
        const val TRANSITION_INFO = "android.window.TransitionInfo"

        val REQUIRED_STUB_METHODS = listOf(
            "isLaunchedFromRoundedView" to 0,
            "getAnimationType" to 0,
            "getRelatedActivity" to 0,
            "setRelatedActivity" to 1,
            "getFromActivityForScale" to 0,
        )
    }
}
