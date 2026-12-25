/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.screenshot

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.systemui.statusbar.ScreenshotHidePolicy
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Modifier

internal object ScreenshotHideStatusBarPolicy {
    const val TOUCH_ASSISTANT_KEY = "touch_assistant_enabled"
    const val SETTLE_DELAY_MS = 80L
    const val MIN_CAPTURE_HOOK_SDK = 37

    fun shouldOverrideTouchAssistant(key: String?, enabled: Boolean): Boolean =
        enabled && key == TOUCH_ASSISTANT_KEY

    fun shouldHookCaptureDisplay(sdkInt: Int): Boolean = sdkInt >= MIN_CAPTURE_HOOK_SDK

    fun shouldSendStart(enabled: Boolean, hasContext: Boolean): Boolean = enabled && hasContext

    fun buildStateIntent(finished: Boolean): Intent =
        Intent(ScreenshotHidePolicy.SCREENSHOT_ACTION).apply {
            putExtra(ScreenshotHidePolicy.EXTRA_IS_FINISHED, finished)
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        }

    fun sendState(context: Context, finished: Boolean) {
        try {
            context.sendBroadcast(buildStateIntent(finished))
        } catch (_: Throwable) {
            // 广播发送失败时保留截图原流程。
        }
    }
}

/**
 * 截屏进程侧发送状态栏隐藏 / 恢复广播。
 *
 * 部分系统版本只有开启触控助手时截屏链路才会发送 `miui.intent.TAKE_SCREENSHOT`；
 * 这里让截屏进程内读取 `touch_assistant_enabled` 返回 1，并在 SDK 37+ 的
 * `DisplayCapture.captureDisplay` 前后发送开始 / 结束广播，配合系统界面侧接收器
 * 在抓屏前隐藏状态栏、抓屏后恢复。
 */
class ScreenshotHideStatusBarHook : BaseHook() {

    override val key: String = StatusBarExtraKeys.HIDE_BEFORE_SCREENSHOT

    override fun init() {
        val systemClass = findClassOrNull("android.provider.Settings\$System", target.classLoader)
            ?: throw IllegalStateException("Settings.System not found")
        val getInt = systemClass.methodOrNull(
            "getInt",
            ContentResolver::class.java,
            String::class.java,
            Int::class.javaPrimitiveType!!,
        ) ?: throw IllegalStateException("Settings.System.getInt(ContentResolver, String, int) not found")
        check(
            Modifier.isStatic(getInt.modifiers) &&
                getInt.returnType == Int::class.javaPrimitiveType,
        ) { "Settings.System.getInt signature mismatch" }

        safeBefore(getInt, label = "screenshot_status_bar_touch_assistant") { param ->
            if (!isEnabled()) return@safeBefore
            val name = param.args.getOrNull(1) as? String
            if (ScreenshotHideStatusBarPolicy.shouldOverrideTouchAssistant(name, true)) {
                param.setResultValue(1)
            }
        }

        if (!ScreenshotHideStatusBarPolicy.shouldHookCaptureDisplay(Build.VERSION.SDK_INT)) return
        val captureClass = findClassOrNull(
            "com.miui.screenshot.core.util.DisplayCapture",
            target.classLoader,
        ) ?: throw IllegalStateException("DisplayCapture not found")
        val expectedParams = arrayOf(
            Context::class.java,
            Int::class.javaPrimitiveType!!,
            Rect::class.java,
            Array<String>::class.java,
        )
        val captureDisplay = captureClass.methodsNamed("captureDisplay") {
            it.parameterTypes.contentEquals(expectedParams)
        }.singleOrNull() ?: throw IllegalStateException(
            "DisplayCapture.captureDisplay(Context, int, Rect, String[]) not found",
        )

        safeBefore(captureDisplay, label = "screenshot_status_bar_capture_start") { param ->
            val context = param.args.getOrNull(0) as? Context
            if (!ScreenshotHideStatusBarPolicy.shouldSendStart(isEnabled(), context != null)) {
                return@safeBefore
            }
            ScreenshotHideStatusBarPolicy.sendState(context!!, false)
            try {
                SystemClock.sleep(ScreenshotHideStatusBarPolicy.SETTLE_DELAY_MS)
            } catch (_: Throwable) {
                // 忽略休眠中断。
            }
        }
        safeAfter(captureDisplay, label = "screenshot_status_bar_capture_end") { param ->
            if (!isEnabled()) return@safeAfter
            val context = param.args.getOrNull(0) as? Context ?: return@safeAfter
            ScreenshotHideStatusBarPolicy.sendState(context, true)
        }
    }

    private fun isEnabled(): Boolean =
        runCatching { HookPrefs.getBoolean(key, false) }.getOrDefault(false)
}
