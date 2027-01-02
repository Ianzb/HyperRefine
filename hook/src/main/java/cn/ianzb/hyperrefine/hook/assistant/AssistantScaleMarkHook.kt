package cn.ianzb.hyperrefine.hook.assistant

import android.os.Bundle
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.rule.HookSkippedException
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.HookParam
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.util.concurrent.atomic.AtomicInteger

/**
 * 负一屏圆角缩放过渡来源标记（system_server）。
 *
 * 负一屏启动应用时已注入 202 圆角缩放数据，但桌面（Launcher）注册的远程过渡过滤会接管
 * 「桌面 → 应用」的打开 / 关闭过渡，导致系统自带的 202 缩放动画不执行。在
 * `ActivityRecordImpl.assignmentForScale` 写入过渡数据后，仅为负一屏发起且没有来源 Activity
 * （`mFromActivityForScale == null`）的圆角缩放启动 / 关闭打上标记；Shell 侧据此跳过桌面
 * 远程过渡过滤，交由系统 `MiuiTransitionHandler` 播放缩放动画。普通桌面图标启动有来源
 * Activity，不打标记，保持原有过渡。
 *
 * 目标进程：system_server（`system`）。开关变更需重启设备生效。
 */
class AssistantScaleMarkHook : BaseHook() {

    override val key: String = AssistantKeys.OPEN_ANIM

    override val keys: List<String> = listOf(AssistantKeys.OPEN_ANIM)

    private val logCount = AtomicInteger(0)

    override fun init() {
        val loader = target.classLoader ?: throw HookSkippedException("system_server class loader unavailable")
        val implClass = Reflect.findClassIfExists(ACTIVITY_RECORD_IMPL, loader)
            ?: throw HookSkippedException("$ACTIVITY_RECORD_IMPL not found")
        val method = implClass.declaredMethods.firstOrNull { candidate ->
            candidate.name == "assignmentForScale" &&
                candidate.parameterTypes.size == 1 &&
                candidate.parameterTypes[0] == java.lang.Boolean.TYPE
        } ?: throw HookSkippedException("ActivityRecordImpl.assignmentForScale(boolean) not found")
        val activityClass = Reflect.findClassIfExists(ACTIVITY_RECORD, loader)
            ?: throw HookSkippedException("$ACTIVITY_RECORD not found")
        // Android 17 的 mDisplayContent 声明在 WindowContainer，预检与读取均须沿继承链查找。
        if (activityClass.fieldOrNull("mDisplayContent") == null) {
            throw HookSkippedException("ActivityRecord.mDisplayContent unavailable")
        }
        for (field in REQUIRED_IMPL_FIELDS) {
            if (implClass.fieldOrNull(field) == null) {
                throw HookSkippedException("ActivityRecordImpl.$field unavailable")
            }
        }

        safeAfter(method, label = "assistant_scale_source", callback = ::markSource)
        implClass.declaredMethods.singleOrNull {
            it.name == "applyOptionsAnimation" &&
                it.parameterTypes.map { t -> t.name } == listOf("android.app.ActivityOptions", "android.content.Intent")
        }?.let { method ->
            safeBefore(method, "assistant_refresh_scale") { param ->
                val opts = param.args.firstOrNull() ?: return@safeBefore
                val type = Reflect.callMethod(opts, "getAnimationType") as? Int ?: return@safeBefore
                if (!AssistantAnimPolicy.isRoundedAnimationType(type)) return@safeBefore
                if (Reflect.callMethod(opts, "getPackageName") != AssistantKeys.TARGET_PACKAGE) return@safeBefore
                val impl = param.thisObject ?: return@safeBefore
                val activity = Reflect.getObjectField(impl, "mAr") ?: return@safeBefore
                if (!isAssistantCaller(activity) || Reflect.getObjectField(impl, "mFromActivityForScale") != null ||
                    Reflect.getObjectField(impl, "mAnimationType") != type ||
                    Reflect.getObjectField(impl, "mLaunchedFromRoundedView") != true
                ) return@safeBefore
                refreshScale(impl, opts)
            }
        }
        HookHelper.log("$tag: scale source marker hook installed")
    }

    // 热启动不会重走 ActivityRecordImpl.init。同步本次点击位置和缩略图，供打开和返回共用。
    private fun refreshScale(impl: Any, opts: Any) {
        val values = arrayOf(
            Reflect.callMethod(opts, "getStartX"), Reflect.callMethod(opts, "getStartY"),
            Reflect.callMethod(opts, "getWidth"), Reflect.callMethod(opts, "getHeight"),
            Reflect.callMethod(opts, "getRadius"), Reflect.callMethod(opts, "getThumbnail"),
        )
        if (values[5] == null || (values[2] as Int) <= 0 || (values[3] as Int) <= 0) return
        val old = SCALE_FIELDS.map { Reflect.getObjectField(impl, it) }
        if (old.indices.all { old[it] == values[it] }) return
        var written = 0
        try {
            for (i in values.indices) {
                Reflect.setObjectField(impl, SCALE_FIELDS[i], values[i])
                written++
            }
        } catch (failure: Throwable) {
            for (i in written - 1 downTo 0) runCatching { Reflect.setObjectField(impl, SCALE_FIELDS[i], old[i]) }
            throw failure
        }
    }

    private fun markSource(param: HookParam) {
        val impl = param.thisObject ?: return
        val activity = Reflect.getObjectField(impl, "mAr") ?: return
        val displayContent = Reflect.getObjectField(activity, "mDisplayContent") ?: return
        val displayStub = Reflect.getObjectField(displayContent, "mDisplayContentStub") ?: return
        val data = Reflect.callMethod(displayStub, "getDataForScale") as? Bundle ?: return
        // 同一显示器会复用 Bundle，原生重写缩放数据时一并撤销旧标记。
        data.remove(AssistantAnimPolicy.SCALE_SOURCE_MARKER)
        val open = param.args.firstOrNull() as? Boolean ?: return
        val animationType = Reflect.getObjectField(impl, "mAnimationType") as? Int ?: return
        if (!AssistantAnimPolicy.matchesScaleData(animationType, open, data.getInt("animation"), data.getInt("type"))) return
        if (Reflect.getObjectField(impl, "mLaunchedFromRoundedView") != true) return
        if (Reflect.getObjectField(impl, "mFromActivityForScale") != null) return
        if (!isAssistantCaller(activity)) {
            if (logCount.getAndIncrement() < 12) HookHelper.log("$tag: skipped unconfirmed scale caller open=$open")
            return
        }
        data.putBoolean(AssistantAnimPolicy.SCALE_SOURCE_MARKER, true)
        if (logCount.getAndIncrement() < 12) {
            HookHelper.log("$tag: marked scale source open=$open animation=$animationType")
        }
    }

    private companion object {
        const val ACTIVITY_RECORD_IMPL = "com.android.server.wm.ActivityRecordImpl"
        const val ACTIVITY_RECORD = "com.android.server.wm.ActivityRecord"

        val SCALE_FIELDS = listOf("mStartX", "mStartY", "mWidth", "mHeight", "mRadius", "mThumbnailGraphicBuffer")
        val REQUIRED_IMPL_FIELDS = listOf(
            "mLaunchedFromRoundedView",
            "mAnimationType",
            "mFromActivityForScale",
            "mAr",
        )
    }
}

internal fun isAssistantCaller(activity: Any): Boolean =
    Reflect.getObjectField(activity, "launchedFromPackage") == AssistantKeys.TARGET_PACKAGE
