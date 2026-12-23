/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemui.notification

import android.app.NotificationManager
import android.content.Context
import android.os.PowerManager
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Modifier

internal object NotificationMutePolicy {
    const val MODE_NONE = 0
    const val MODE_SCREEN_ON = 1
    const val MODE_ZEN_FILTER = 2

    // 对应 SDK NotificationManager.INTERRUPTION_FILTER_PRIORITY（常量值 2），勿扰优先级 2/无 3/仅闹钟 4 均拦截。
    const val INTERRUPTION_FILTER_PRIORITY_VALUE = 2

    fun modeForKey(key: String): Int = when (key) {
        NotificationExtraKeys.SCREEN_ON_SILENT -> MODE_SCREEN_ON
        NotificationExtraKeys.ZEN_SOUND_FIX -> MODE_ZEN_FILTER
        else -> MODE_NONE
    }

    fun shouldSuppressScreenOn(isInteractive: Boolean): Boolean = isInteractive

    fun shouldSuppressZenFilter(interruptionFilter: Int): Boolean =
        interruptionFilter >= INTERRUPTION_FILTER_PRIORITY_VALUE
}

/** 通知提醒声振抑制：亮屏静音（isInteractive）与勿扰修复（interruptionFilter>=2）各自独立实例。 */
class AlertBuzzSuppressHook(
    override val key: String,
) : BaseHook() {

    override fun init() {
        val mode = NotificationMutePolicy.modeForKey(key)
        require(mode != NotificationMutePolicy.MODE_NONE) { "Unsupported alert suppress key" }

        val loader = target.classLoader
        val alertClass = findClassOrNull(
            "com.android.systemui.statusbar.notification.policy.MiuiAlertManager",
            loader,
        ) ?: throw IllegalStateException("MiuiAlertManager not found")
        val entryClass = findClassOrNull(
            "com.android.systemui.statusbar.notification.collection.NotificationEntry",
            loader,
        ) ?: throw IllegalStateException("NotificationEntry class not found")

        val buzzMethod = alertClass.methodOrNull("buzzBeepBlink", entryClass)
            ?: throw IllegalStateException("MiuiAlertManager.buzzBeepBlink not found")
        require(
            buzzMethod.returnType == Void.TYPE &&
                buzzMethod.parameterTypes.size == 1 &&
                !Modifier.isStatic(buzzMethod.modifiers)
        ) { "buzzBeepBlink signature mismatch" }

        val contextField = alertClass.fieldOrNull("mContext")
            ?: throw IllegalStateException("MiuiAlertManager.mContext not found")
        require(Context::class.java.isAssignableFrom(contextField.type) && !Modifier.isStatic(contextField.modifiers)) {
            "mContext field type mismatch"
        }

        safeBefore(buzzMethod, label = "buzzSuppress_${key}") { param ->
            val self = param.thisObject ?: return@safeBefore
            val context = contextField.get(self) as? Context ?: return@safeBefore
            when (mode) {
                NotificationMutePolicy.MODE_SCREEN_ON -> {
                    val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                    if (powerManager != null &&
                        NotificationMutePolicy.shouldSuppressScreenOn(powerManager.isInteractive)
                    ) {
                        param.setResultValue(null)
                    }
                }

                NotificationMutePolicy.MODE_ZEN_FILTER -> {
                    val notificationManager =
                        context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    if (notificationManager != null &&
                        NotificationMutePolicy.shouldSuppressZenFilter(notificationManager.currentInterruptionFilter)
                    ) {
                        param.setResultValue(null)
                    }
                }

                else -> Unit
            }
        }
    }
}
