/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) 2026 HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import java.util.concurrent.Executors

/** 状态栏空白区域单击 / 双击自定义动作执行器：只走官方 API 或既有系统服务，不做输入注入。 */
object StatusBarTapActionExecutor {

    private const val TAG = "StatusBarTapAction"

    private val backgroundExecutor by lazy {
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "HyperRefineTapAction").apply { isDaemon = true }
        }
    }

    fun execute(context: Context?, action: String) {
        if (context == null) return
        runCatching {
            when (action) {
                StatusBarExtraKeys.ACTION_DISABLED -> Unit
                StatusBarExtraKeys.ACTION_NOTIFICATIONS -> expandStatusBar(context, quickSettings = false)
                StatusBarExtraKeys.ACTION_QUICK_SETTINGS -> expandStatusBar(context, quickSettings = true)
                StatusBarExtraKeys.ACTION_LOCK_SCREEN -> lockScreen(context)
                StatusBarExtraKeys.ACTION_SCREENSHOT -> takeScreenshot(context)
                StatusBarExtraKeys.ACTION_BACK -> sendSystemAction(context, "SYSTEM_ACTION_BACK")
                StatusBarExtraKeys.ACTION_HOME -> sendSystemAction(context, "SYSTEM_ACTION_HOME")
                StatusBarExtraKeys.ACTION_RECENTS -> sendSystemAction(context, "SYSTEM_ACTION_RECENTS")
                StatusBarExtraKeys.ACTION_SCREEN_RECOGNITION -> startVoiceAssist(context, screenRecognition = true)
                StatusBarExtraKeys.ACTION_XIAOAI -> startVoiceAssist(context, screenRecognition = false)
                StatusBarExtraKeys.ACTION_FLOATING_WINDOW -> startFloatingWindow(context)
                StatusBarExtraKeys.ACTION_SCROLL_TO_TOP -> submitBackground {
                    runCatching { scrollToTop() }
                        .onFailure { HookHelper.log("$TAG scrollToTop failed", it) }
                }
                else -> Unit
            }
        }.onFailure { HookHelper.log("$TAG action failed: $action", it) }
    }

    private fun lockScreen(context: Context) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        val now = SystemClock.uptimeMillis()
        val oneArg = runCatching {
            PowerManager::class.java.getMethod("goToSleep", Long::class.javaPrimitiveType!!)
        }.getOrNull()
        if (oneArg != null) {
            oneArg.invoke(pm, now)
            return
        }
        for (method in PowerManager::class.java.methods) {
            if (method.name != "goToSleep") continue
            val params = method.parameterTypes
            if (params.isEmpty() || params[0] != Long::class.javaPrimitiveType) continue
            when {
                params.size == 1 -> {
                    method.invoke(pm, now)
                    return
                }
                params.size == 3 &&
                    params[1] == Int::class.javaPrimitiveType &&
                    params[2] == Int::class.javaPrimitiveType -> {
                    method.invoke(pm, now, 4, 0)
                    return
                }
            }
        }
    }

    private fun takeScreenshot(context: Context) {
        val mainHandler = Handler(Looper.getMainLooper())
        val helperClass = Class.forName("com.android.internal.util.ScreenshotHelper")
        val helper = helperClass.getConstructor(Context::class.java).newInstance(context)
        for (method in helperClass.methods) {
            if (method.name != "takeScreenshot") continue
            val params = method.parameterTypes
            if (params.size == 3 &&
                params[0] == Int::class.javaPrimitiveType &&
                params[1] == Handler::class.java
            ) {
                method.invoke(helper, 0, mainHandler, null)
                return
            }
            if (params.size == 4 &&
                params[0] == Int::class.javaPrimitiveType &&
                params[1] == Int::class.javaPrimitiveType &&
                params[2] == Handler::class.java
            ) {
                method.invoke(helper, 1, 0, mainHandler, null)
                return
            }
        }
        HookHelper.log("$TAG takeScreenshot: no matching ScreenshotHelper method")
    }

    private fun expandStatusBar(context: Context, quickSettings: Boolean) {
        val statusBar = context.getSystemService("statusbar") ?: return
        val statusBarClass = Class.forName("android.app.StatusBarManager")
        if (quickSettings) {
            try {
                statusBarClass.getMethod("expandSettingsPanel").invoke(statusBar)
            } catch (_: Throwable) {
                statusBarClass.getMethod("expandSettingsPanel", String::class.java).invoke(statusBar, null)
            }
        } else {
            statusBarClass.getMethod("expandNotificationsPanel").invoke(statusBar)
        }
    }

    private fun sendSystemAction(context: Context, action: String) {
        val intent = Intent(action)
            .setPackage(StatusBarExtraKeys.TARGET)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        (context.applicationContext ?: context).sendBroadcast(intent)
    }

    private fun startVoiceAssist(context: Context, screenRecognition: Boolean) {
        val intent = Intent("android.intent.action.ASSIST").apply {
            setClassName("com.miui.voiceassist", "com.xiaomi.voiceassistant.VoiceService")
            putExtra("triggerFrom", "MiuiHome")
            if (screenRecognition) {
                putExtra("voice_assist_function_key", "start_screen_recognition")
                putExtra("triggerType", "NavLongPress")
                putExtra("voice_assist_start_from_key", "long_press_fullscreen_gesture_line")
            } else {
                putExtra("voice_assist_function_key", "wake_up_voice_assist")
                putExtra("triggerType", "NavDoubleClick")
                putExtra("voice_assist_start_from_key", "double_click_fullscreen_gesture_line")
            }
        }
        (context.applicationContext ?: context).startForegroundService(intent)
    }

    private fun startFloatingWindow(context: Context) {
        val appContext = context.applicationContext ?: context
        val utilsClass = Class.forName("android.util.MiuiMultiWindowUtils")
        val method = utilsClass.methodOrNull("startSmallFreeformForControlCenter", Context::class.java) ?: return
        method.invoke(null, appContext)
    }

    private fun submitBackground(task: () -> Unit) {
        runCatching { backgroundExecutor.execute(task) }
            .onFailure { HookHelper.log("$TAG background dispatch failed", it) }
    }

    private fun scrollToTop() {
        val managerClass = Class.forName("miui.hardware.input.MiuiInputManager")
        val manager = managerClass.methodOrNull("getInstance")?.invoke(null) ?: return
        managerClass.methodOrNull("scrollToTop")?.invoke(manager)
    }
}
