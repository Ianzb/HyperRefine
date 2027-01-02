/*
 * Adapted from HyperOSKeyboardFix 1.6.0 (https://github.com/HMQYHM/HyperOSKeyboardFix)
 * Copyright (C) 2026 HMQYHM
 * Modified for HyperRefine in 2027-01. See NOTICE.md and LICENSES/HyperOSKeyboardFix.txt.
 *
 * This program is free software: you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by the Free
 * Software Foundation, version 3 of the License.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <https://www.gnu.org/licenses/gpl-3.0.html>.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package cn.ianzb.hyperrefine.hook.keyboard

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.provider.Settings
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** 进入白名单应用时切换输入法、离开后恢复，并发送可选提示通知。 */
internal object AutoImeController {
    private const val CHECK_INTERVAL_MS = 1_000L

    private var previousIme: String? = null
    private var switchedByModule = false
    private var switchAttemptedForSession = false
    private var lastAppliedIme: String? = null
    private var manuallyChangedAfterSwitch = false
    private var imeSessionPackage: String? = null
    private var lastForegroundPackage: String? = null

    private val started = AtomicBoolean(false)
    private val reportedErrors = ConcurrentHashMap.newKeySet<String>()

    fun initialize() {
        if (!started.compareAndSet(false, true)) return
        val thread = HandlerThread("HyperRefine-KeyboardIME").apply { start() }
        val worker = Handler(thread.looper)
        worker.post(object : Runnable {
            override fun run() {
                try {
                    update()
                } catch (error: Throwable) {
                    val key = error.javaClass.name
                    if (reportedErrors.add(key)) {
                        HookHelper.log("keyboard: auto_ime failed", error)
                    }
                } finally {
                    worker.postDelayed(this, CHECK_INTERVAL_MS)
                }
            }
        })
    }

    private fun update() {
        val config = KeyboardConfig.snapshot()
        val foreground = KeyboardForeground.lookupPackage()
        KeyboardForeground.updatePackage(foreground)
        val context = KeyboardContext.obtain() ?: return
        if (KeyboardPolicy.shouldNotifyAppOpen(config, lastForegroundPackage, foreground)) {
            KeyboardConfig.notifyEvent(KeyboardKeys.EVENT_APP_OPEN)
        }
        lastForegroundPackage = foreground

        val shouldSwitch = KeyboardPolicy.shouldAutoSwitch(config, foreground)
        val current = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.DEFAULT_INPUT_METHOD,
        ).orEmpty()

        if (shouldSwitch) {
            if (imeSessionPackage != foreground) {
                imeSessionPackage = foreground
                switchAttemptedForSession = false
                manuallyChangedAfterSwitch = false
                lastAppliedIme = null
            }
            if (!isEnabled(context, config.autoImeId)) return
            if (!switchedByModule) previousIme = current
            if (
                config.autoImeSwitchOnce && switchAttemptedForSession &&
                lastAppliedIme != null && current != lastAppliedIme
            ) {
                manuallyChangedAfterSwitch = true
            }
            if (config.autoImeSwitchOnce && switchAttemptedForSession) return
            if (current != config.autoImeId && setIme(context, config.autoImeId)) {
                HookHelper.log("keyboard: IME_SWITCHED package=$foreground")
                if (config.notificationsEnabled && config.notifyAutoIme) {
                    KeyboardConfig.notifyEvent(KeyboardKeys.EVENT_AUTO_IME)
                }
            }
            switchedByModule = true
            switchAttemptedForSession = true
            lastAppliedIme = config.autoImeId
        } else if (switchedByModule) {
            val restore = previousIme.orEmpty()
            if (!manuallyChangedAfterSwitch && restore.isNotBlank() && isEnabled(context, restore)) {
                setIme(context, restore)
                HookHelper.log("keyboard: IME_RESTORED")
            }
            previousIme = null
            switchedByModule = false
            switchAttemptedForSession = false
            manuallyChangedAfterSwitch = false
            lastAppliedIme = null
            imeSessionPackage = null
        }
    }

    private fun isEnabled(context: Context, id: String): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_INPUT_METHODS,
        ).orEmpty()
        return enabled.split(':').any { it.substringBefore(';') == id }
    }

    private fun setIme(context: Context, id: String): Boolean {
        try {
            val localServices = KeyboardRuntime.findClass("com.android.server.LocalServices")
            val internalClass = KeyboardRuntime.findClass(
                "com.android.server.inputmethod.InputMethodManagerInternal",
            )
            val service = KeyboardRuntime.callStaticMethod(localServices, "getService", internalClass)
            if (service != null) {
                val result = KeyboardRuntime.callMethod(service, "switchToInputMethod", id, currentUserId())
                if (result !is Boolean || result) return true
            }
        } catch (_: Throwable) {
            // 部分 HyperOS 版本缺少内部切换方法，回退到安全设置写入。
        }
        return Settings.Secure.putString(
            context.contentResolver,
            Settings.Secure.DEFAULT_INPUT_METHOD,
            id,
        )
    }

    private fun currentUserId(): Int = try {
        val activityManager = KeyboardRuntime.findClass("android.app.ActivityManager")
        (KeyboardRuntime.callStaticMethod(activityManager, "getCurrentUser") as? Int) ?: 0
    } catch (_: Throwable) {
        0
    }
}
