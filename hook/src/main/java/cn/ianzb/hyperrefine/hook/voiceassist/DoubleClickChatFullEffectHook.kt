package cn.ianzb.hyperrefine.hook.voiceassist

import android.os.SystemClock
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 双击小白条打开超级小爱聊天时，补上与长按电源键相同的 PowerWake 全屏光效。
 *
 * 8.4.30 使用 `FloatWakeupAnimManager`（`b1` 更新状态、`I1` 启动 PowerWake），
 * 8.3.50 / 8.3.30 使用旧版动画管理器与电源键 PowerWake 实现作为回退。
 */
class DoubleClickChatFullEffectHook : BaseHook() {

    override val key: String = KEY

    @Volatile
    private var handledAt = 0L

    override fun init() {
        val loader = target.classLoader ?: return
        if (installModernChatPowerWake(loader)) return
        if (installLegacyChatPowerWake(loader)) return
        installLegacyUiPowerWake(loader)
    }

    private fun installModernChatPowerWake(loader: ClassLoader): Boolean {
        val owner = Reflect.findClassIfExists(MODERN_ANIMATOR_CLASS, loader) ?: return false
        val resolved = runCatching {
            val state = Reflect.findClassIfExists(MODERN_STATE_CLASS, loader)
                ?: throw IllegalStateException("$MODERN_STATE_CLASS not found")
            val widget = Reflect.findClassIfExists(MODERN_WIDGET_CLASS, loader)
                ?: throw IllegalStateException("$MODERN_WIDGET_CLASS not found")
            val update = Reflect.findMethodIfExists(owner, "b1", state, state, java.lang.Boolean.TYPE)
                ?: throw IllegalStateException("update method b1 not found")
            val start = Reflect.findMethodIfExists(owner, "I1")
                ?: throw IllegalStateException("PowerWake start I1 not found")
            val editing = Reflect.findMethodIfExists(state, "g")
                ?: throw IllegalStateException("state editing predicate g not found")
            val recognizing = Reflect.findMethodIfExists(state, "l")
                ?: throw IllegalStateException("state recognizing predicate l not found")
            val isPowerWakeMode = Reflect.findMethodIfExists(widget, "P6")
                ?: throw IllegalStateException("PowerWake mode getter P6 not found")
            val setPowerWakeMode = Reflect.findMethodIfExists(widget, "qa", java.lang.Boolean.TYPE)
                ?: throw IllegalStateException("PowerWake mode setter qa not found")
            val controller = Reflect.findField(owner, MODERN_CONTROLLER_FIELD)
            val triggered = Reflect.findField(owner, MODERN_TRIGGERED_FIELD)
            require(update.returnType == Void.TYPE && start.returnType == Void.TYPE) {
                "unexpected void signatures"
            }
            require(!Modifier.isStatic(update.modifiers)) { "unexpected static update" }
            require(start.parameterCount == 0) { "unexpected start parameters" }
            require(controller.type.name == MODERN_CONTROLLER_CLASS) {
                "unexpected controller type ${controller.type.name}"
            }
            require(triggered.type == java.lang.Boolean.TYPE && !Modifier.isStatic(triggered.modifiers)) {
                "unexpected triggered flag"
            }
            require(
                editing.returnType == java.lang.Boolean.TYPE &&
                    editing.parameterCount == 0 &&
                    !Modifier.isStatic(editing.modifiers),
            ) { "unexpected editing predicate" }
            require(
                recognizing.returnType == java.lang.Boolean.TYPE &&
                    recognizing.parameterCount == 0 &&
                    !Modifier.isStatic(recognizing.modifiers),
            ) { "unexpected recognizing predicate" }
            require(
                isPowerWakeMode.returnType == java.lang.Boolean.TYPE &&
                    Modifier.isStatic(isPowerWakeMode.modifiers),
            ) { "unexpected mode getter" }
            require(
                setPowerWakeMode.returnType == Void.TYPE &&
                    Modifier.isStatic(setPowerWakeMode.modifiers),
            ) { "unexpected mode setter" }
            ModernPowerWake(
                update,
                start,
                editing,
                recognizing,
                isPowerWakeMode,
                setPowerWakeMode,
                controller,
                triggered,
            )
        }.onFailure { HookHelper.log("$tag: resolve modern chat PowerWake failed", it) }.getOrNull()
            ?: return false

        HookHelper.hookAfter(resolved.update) { param ->
            if (!HookPrefs.getBoolean(KEY, true)) return@hookAfter
            if (!VoiceAssistLaunchState.hasRecentLaunch(RECORD_REUSE_MS)) {
                VoiceAssistLaunchState.refreshFromApp(target.classLoader)
            }
            if (!VoiceAssistLaunchState.isDoubleClickGestureLine()) return@hookAfter
            val stamp = VoiceAssistLaunchState.updatedAt
            if (!canHandleLaunch(stamp)) return@hookAfter
            val manager = param.thisObject ?: return@hookAfter
            val current = param.args.getOrNull(0) ?: return@hookAfter
            if (param.args.getOrNull(2) == true) return@hookAfter
            if (resolved.editing.invoke(current) != true &&
                resolved.recognizing.invoke(current) != true
            ) return@hookAfter
            if (resolved.isPowerWakeMode.invoke(null) == true || !reserveLaunch(stamp)) {
                return@hookAfter
            }

            val started = runCatching {
                resolved.setPowerWakeMode.invoke(null, true)
                resolved.triggered.setBoolean(manager, true)
                resolved.start.invoke(manager)
                resolved.controller.get(manager) != null &&
                    resolved.isPowerWakeMode.invoke(null) == true
            }.onFailure { HookHelper.log("$tag: modern chat PowerWake failed", it) }.getOrDefault(false)

            if (started) {
                HookHelper.log("$tag: chat PowerWake started")
            } else {
                runCatching { resolved.setPowerWakeMode.invoke(null, false) }
                runCatching { resolved.triggered.setBoolean(manager, false) }
                allowRetry(stamp)
            }
        }
        HookHelper.log("$tag: modern chat PowerWake installed")
        return true
    }

    private fun installLegacyUiPowerWake(loader: ClassLoader) {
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

    private fun installLegacyChatPowerWake(loader: ClassLoader): Boolean = runCatching {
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

    private class ModernPowerWake(
        val update: Method,
        val start: Method,
        val editing: Method,
        val recognizing: Method,
        val isPowerWakeMode: Method,
        val setPowerWakeMode: Method,
        val controller: Field,
        val triggered: Field,
    )

    companion object {
        const val KEY = VoiceAssistKeys.DOUBLE_CLICK_CHAT_FULL_EFFECT
        private const val LEGACY_UI_CLASS = "com.xiaomi.voiceassistant.mainui.a1"
        private const val MODERN_ANIMATOR_CLASS =
            "com.xiaomi.voiceassistant.mainui.FloatWakeupAnimManager"
        private const val MODERN_STATE_CLASS = "com.xiaomi.voiceassistant.widget.d2"
        private const val MODERN_WIDGET_CLASS = "com.xiaomi.voiceassistant.widget.x1"
        private const val MODERN_CONTROLLER_CLASS = "xs0.n"
        private const val MODERN_CONTROLLER_FIELD = "J"
        private const val MODERN_TRIGGERED_FIELD = "I"
        private const val CHAT_ANIMATOR_CLASS = "com.xiaomi.voiceassistant.mainui.b1"
        private const val CHAT_STATE_CLASS = "com.xiaomi.voiceassistant.widget.h2"
        private const val CHAT_WIDGET_CLASS = "com.xiaomi.voiceassistant.widget.b2"
        private const val POWER_WAKE_CONTROLLER_CLASS = "rs1.n"
        private const val EFFECT_WINDOW_MS = 8000L
        private const val RECORD_REUSE_MS = 2000L
    }
}
