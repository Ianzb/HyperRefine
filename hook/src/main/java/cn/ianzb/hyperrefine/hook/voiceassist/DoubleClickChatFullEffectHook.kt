package cn.ianzb.hyperrefine.hook.voiceassist

import android.os.SystemClock
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

/**
 * 双击小白条打开超级小爱聊天时，补上与长按电源键相同的 PowerWake 全屏光效。
 *
 * 8.3.50 的动画管理器内置 AI 键 PowerWake，可直接复用聊天窗口里的渲染和清理。
 * 8.3.30 仍使用旧版电源键的 PowerWake 实现。
 */
class DoubleClickChatFullEffectHook : BaseHook() {

    override val key: String = KEY

    @Volatile
    private var handledAt = 0L

    override fun init() {
        val loader = target.classLoader ?: return
        if (installChatPowerWake(loader)) return

        val method = runCatching {
            Reflect.findClassIfExists(LEGACY_UI_CLASS, loader)
                ?.declaredMethods
                ?.firstOrNull { it.name == "playAnimForUpdateStatus" && it.parameterCount == 3 }
                ?.also { it.isAccessible = true }
        }.onFailure { HookHelper.log("$tag: resolve playAnimForUpdateStatus failed", it) }
            .getOrNull()

        if (method == null) {
            HookHelper.log("$tag: playAnimForUpdateStatus not resolved")
            return
        }

        runCatching {
            HookHelper.hookAfter(method) { _ ->
                if (!HookPrefs.getBoolean(KEY, true)) return@hookAfter
                VoiceAssistLaunchState.refreshFromApp(target.classLoader)
                if (!VoiceAssistLaunchState.isDoubleClickGestureLine()) return@hookAfter

                val stamp = VoiceAssistLaunchState.updatedAt
                if (!reserveLaunch(stamp)) return@hookAfter
                if (VoiceAssistLaunchState.startPowerWake()) {
                    HookHelper.log("$tag: legacy PowerWake effect invoked")
                } else {
                    allowRetry(stamp)
                }
            }
        }.onFailure { HookHelper.log("$tag: hook playAnimForUpdateStatus failed", it) }
    }

    private fun installChatPowerWake(loader: ClassLoader): Boolean = runCatching {
        val owner = Reflect.findClassIfExists(CHAT_ANIMATOR_CLASS, loader) ?: return false
        val state = Reflect.findClassIfExists(CHAT_STATE_CLASS, loader) ?: return false
        val widget = Reflect.findClassIfExists(CHAT_WIDGET_CLASS, loader) ?: return false
        val update = Reflect.findMethodIfExists(
            owner, "playAnimForUpdateStatus", state, state, java.lang.Boolean.TYPE,
        ) ?: return false
        val start = Reflect.findMethodIfExists(owner, "a1") ?: return false
        val editing = Reflect.findMethodIfExists(state, "isEditing") ?: return false
        val recognizing = Reflect.findMethodIfExists(state, "isRecognizing") ?: return false
        val isPowerWakeMode = Reflect.findMethodIfExists(widget, "isPowerWakeMode") ?: return false
        val setPowerWakeMode = Reflect.findMethodIfExists(widget, "setPowerWakeMode", java.lang.Boolean.TYPE)
            ?: return false
        val controller = Reflect.findField(owner, "K")
        if (update.returnType != Void.TYPE || start.returnType != Void.TYPE ||
            controller.type.name != POWER_WAKE_CONTROLLER_CLASS ||
            editing.returnType != java.lang.Boolean.TYPE || recognizing.returnType != java.lang.Boolean.TYPE ||
            isPowerWakeMode.returnType != java.lang.Boolean.TYPE || setPowerWakeMode.returnType != Void.TYPE ||
            !Modifier.isStatic(isPowerWakeMode.modifiers) || !Modifier.isStatic(setPowerWakeMode.modifiers)
        ) return false

        HookHelper.hookAfter(update) { param ->
            if (!VoiceAssistLaunchState.isDoubleClickGestureLine()) return@hookAfter
            if (!HookPrefs.getBoolean(KEY, true)) return@hookAfter
            val stamp = VoiceAssistLaunchState.updatedAt
            if (!canHandleLaunch(stamp)) return@hookAfter

            val manager = param.thisObject ?: return@hookAfter
            val current = param.args.getOrNull(0) ?: return@hookAfter
            if (param.args.getOrNull(2) == true) return@hookAfter
            if (editing.invoke(current) != true && recognizing.invoke(current) != true) return@hookAfter
            if (isPowerWakeMode.invoke(null) == true || !reserveLaunch(stamp)) return@hookAfter

            val started = runCatching {
                setPowerWakeMode.invoke(null, true)
                start.invoke(manager)
                controller.get(manager) != null
            }.onFailure { HookHelper.log("$tag: chat PowerWake failed", it) }.getOrDefault(false)

            if (started) {
                HookHelper.log("$tag: chat PowerWake started")
            } else {
                runCatching { setPowerWakeMode.invoke(null, false) }
                allowRetry(stamp)
            }
        }
        HookHelper.log("$tag: chat PowerWake installed")
        true
    }.onFailure { HookHelper.log("$tag: resolve chat PowerWake failed", it) }.getOrDefault(false)

    @Synchronized
    private fun reserveLaunch(stamp: Long): Boolean {
        if (!canHandleLaunch(stamp)) return false
        handledAt = stamp
        return true
    }

    private fun canHandleLaunch(stamp: Long): Boolean =
        stamp != 0L && stamp != handledAt && stamp == VoiceAssistLaunchState.updatedAt &&
            SystemClock.uptimeMillis() - stamp <= EFFECT_WINDOW_MS

    @Synchronized
    private fun allowRetry(stamp: Long) {
        if (handledAt == stamp) handledAt = 0L
    }

    companion object {
        const val KEY = VoiceAssistKeys.DOUBLE_CLICK_CHAT_FULL_EFFECT
        private const val LEGACY_UI_CLASS = "com.xiaomi.voiceassistant.mainui.a1"
        private const val CHAT_ANIMATOR_CLASS = "com.xiaomi.voiceassistant.mainui.b1"
        private const val CHAT_STATE_CLASS = "com.xiaomi.voiceassistant.widget.h2"
        private const val CHAT_WIDGET_CLASS = "com.xiaomi.voiceassistant.widget.b2"
        private const val POWER_WAKE_CONTROLLER_CLASS = "rs1.n"
        private const val EFFECT_WINDOW_MS = 8000L
    }
}
