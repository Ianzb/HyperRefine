/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemserver

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method

/** 移除「正在上层显示」常驻提醒：跳过 AlertWindowNotification.onPostNotification。 */
class OverlayNotificationHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.OVERLAY_NOTIFICATION_BLOCK

    override fun init() {
        val loader = target.classLoader
        val clazz = findClassOrNull("com.android.server.wm.AlertWindowNotification", loader)
            ?: throw ClassNotFoundException("com.android.server.wm.AlertWindowNotification")

        val method = clazz.methodOrNull("onPostNotification")
        if (method == null || method.returnType != Void.TYPE || method.parameterTypes.isNotEmpty()) {
            throw IllegalStateException("$tag: onPostNotification()V not found")
        }

        safeBefore(method, label = "${key}_onPostNotification") { param ->
            param.setResultValue(null)
        }
    }
}

/** 秒截图：将组合键截图长按时延方法返回值改为 0L（long 装箱 java.lang.Long）。 */
class QuickScreenshotHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.SCREENSHOT_CHORD_NO_DELAY

    override fun init() {
        val loader = target.classLoader
        val hosts = listOf(
            "com.android.server.input.KeyGestureController",
            "com.android.server.policy.PhoneWindowManager",
        )

        val targets = LinkedHashMap<String, Method>()
        for (host in hosts) {
            val clazz = findClassOrNull(host, loader) ?: continue
            for (m in clazz.methodsNamed("getScreenshotChordLongPressDelay", declaredOnly = true) { m ->
                !m.isSynthetic && m.returnType == Long::class.javaPrimitiveType
            }) {
                val sig = "${m.declaringClass.name}#${m.name}(${m.parameterTypes.joinToString { it.name }})"
                targets[sig] = m
            }
        }
        if (targets.isEmpty()) {
            throw IllegalStateException("$tag: getScreenshotChordLongPressDelay returning long not found")
        }

        for (m in targets.values) {
            safeBefore(m, label = "${key}_chordDelay") { param ->
                param.setResultValue(0L)
            }
        }
    }
}
