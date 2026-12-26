/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.view.SurfaceControl
import android.view.View
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap

internal object ScreenshotHidePolicy {
    const val ACTION_IGNORE = 0
    const val ACTION_HIDE = 1
    const val ACTION_RESTORE = 2

    const val SCREENSHOT_ACTION = "miui.intent.TAKE_SCREENSHOT"
    const val EXTRA_IS_FINISHED = "IsFinished"

    fun decide(action: String?, isFinished: Boolean, enabled: Boolean): Int {
        if (action != SCREENSHOT_ACTION) return ACTION_IGNORE
        return if (isFinished || !enabled) ACTION_RESTORE else ACTION_HIDE
    }

    /** 只允许对本模块改过 alpha 的同一窗口 Surface 实例恢复，绝不写重建后的新窗口 Surface。 */
    fun canRestoreSurfaceAlpha(
        recordedSurface: Any?,
        currentSurface: Any?,
        recordedSurfaceValid: Boolean,
    ): Boolean = recordedSurface != null && recordedSurfaceValid && recordedSurface === currentSurface
}

/**
 * 安全超时令牌守卫（仅在 `STATE_LOCK` 下调用）：每次进入或维持隐藏态都签发新令牌，
 * 旧超时任务随即失效；取消或恢复后所有未触发令牌作废。
 */
internal class ScreenshotTimeoutGuard {
    private var generation = 0L
    private var active = false

    fun scheduleNew(): Long {
        active = true
        generation += 1L
        return generation
    }

    fun cancel() {
        active = false
        generation += 1L
    }

    fun consumeIfCurrent(token: Long): Boolean {
        if (!active || generation != token) return false
        active = false
        generation += 1L
        return true
    }
}

/** 截屏开始时隐藏 MiuiPhoneStatusBarView，结束或开关关闭时幂等恢复。 */
class HideBeforeScreenshotHook : BaseHook() {
    override val key: String = StatusBarExtraKeys.HIDE_BEFORE_SCREENSHOT

    private class HiddenInfo(
        val visibilityBefore: Int,
        val surface: SurfaceControl?,
    )

    override fun init() {
        val viewClass = findClassOrNull(
            "com.android.systemui.statusbar.phone.MiuiPhoneStatusBarView",
            target.classLoader,
        ) ?: throw IllegalStateException("MiuiPhoneStatusBarView not found")
        require(View::class.java.isAssignableFrom(viewClass)) { "MiuiPhoneStatusBarView is not a View" }

        val attachMethod = viewClass.methodOrNull("onAttachedToWindow")
            ?: throw IllegalStateException("MiuiPhoneStatusBarView.onAttachedToWindow not found")
        val detachMethod = viewClass.methodOrNull("onDetachedFromWindow")
            ?: throw IllegalStateException("MiuiPhoneStatusBarView.onDetachedFromWindow not found")
        require(attachMethod.returnType == Void.TYPE && attachMethod.parameterTypes.isEmpty()) {
            "onAttachedToWindow signature mismatch"
        }
        require(detachMethod.returnType == Void.TYPE && detachMethod.parameterTypes.isEmpty()) {
            "onDetachedFromWindow signature mismatch"
        }

        safeAfter(attachMethod, label = "screenshotAttach") { param ->
            val view = param.thisObject as? View ?: return@safeAfter
            if (viewClass.isInstance(view)) registerReceiverOnce(view)
        }
        safeAfter(detachMethod, label = "screenshotDetach") { param ->
            val view = param.thisObject as? View ?: return@safeAfter
            unregisterReceiver(view)
        }
    }

    private fun registerReceiverOnce(view: View) {
        synchronized(STATE_LOCK) {
            if (RECEIVERS.containsKey(view)) return
        }
        val context = view.context ?: return
        val viewRef = WeakReference(view)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                try {
                    val finished = intent?.getBooleanExtra(ScreenshotHidePolicy.EXTRA_IS_FINISHED, true) ?: true
                    val enabled = HookPrefs.getBoolean(StatusBarExtraKeys.HIDE_BEFORE_SCREENSHOT, false)
                    when (ScreenshotHidePolicy.decide(intent?.action, finished, enabled)) {
                        ScreenshotHidePolicy.ACTION_IGNORE -> Unit
                        ScreenshotHidePolicy.ACTION_RESTORE -> restoreAllHidden()
                        ScreenshotHidePolicy.ACTION_HIDE -> {
                            val targetView = viewRef.get()
                            if (targetView != null) hideView(targetView) else restoreAllHidden()
                        }
                    }
                } catch (_: Throwable) {
                    // 广播异常兜底，不崩溃 SystemUI。
                }
            }
        }
        val filter = IntentFilter(ScreenshotHidePolicy.SCREENSHOT_ACTION)
        val registered = runCatching {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            true
        }.getOrDefault(false)
        if (!registered) return

        val shouldUnregister = synchronized(STATE_LOCK) {
            if (RECEIVERS.containsKey(view)) {
                true
            } else {
                RECEIVERS[view] = receiver
                false
            }
        }
        val needPrefListener = synchronized(STATE_LOCK) {
            if (prefListenerRegistered) {
                false
            } else {
                prefListenerRegistered = true
                true
            }
        }
        if (needPrefListener) {
            HookPrefs.registerForKeys(setOf(StatusBarExtraKeys.HIDE_BEFORE_SCREENSHOT)) {
                if (!HookPrefs.getBoolean(StatusBarExtraKeys.HIDE_BEFORE_SCREENSHOT, false)) {
                    mainHandler.post { restoreAllHidden() }
                }
            }
        }
        if (shouldUnregister) {
            try {
                context.unregisterReceiver(receiver)
            } catch (_: Throwable) {
                // 已注销时忽略。
            }
        }
    }

    private fun unregisterReceiver(view: View) {
        val removedReceiver: BroadcastReceiver?
        val removedHidden: HiddenInfo?
        synchronized(STATE_LOCK) {
            removedReceiver = RECEIVERS.remove(view)
            removedHidden = HIDDEN_VIEWS.remove(view)
        }
        if (removedReceiver != null) {
            try {
                view.context.unregisterReceiver(removedReceiver)
            } catch (_: Throwable) {
                // 已注销时忽略。
            }
        }
        if (removedHidden != null) {
            restoreSingleView(view, removedHidden, restoreSurface = false)
        }
    }

    private fun hideView(view: View) {
        if (!runCatching { view.isAttachedToWindow }.getOrDefault(false)) return
        val tasks: Pair<Runnable?, Runnable> = synchronized(STATE_LOCK) {
            // 连续截屏再次收到开始广播时不覆盖首次 visibilityBefore，但必须重新计时安全超时。
            if (!HIDDEN_VIEWS.containsKey(view)) {
                val visibilityBefore = view.visibility
                val surface = findSurface(view)
                val alphaApplied = applySurfaceAlpha(surface, 0f)
                HIDDEN_VIEWS[view] = HiddenInfo(visibilityBefore, if (alphaApplied) surface else null)
            }
            try {
                view.visibility = View.INVISIBLE
            } catch (_: Throwable) {
                // 忽略 View 状态异常。
            }

            val stale = timeoutRunnable
            val token = timeoutGuard.scheduleNew()
            val task = Runnable {
                val shouldRestore = synchronized(STATE_LOCK) {
                    val valid = timeoutGuard.consumeIfCurrent(token)
                    if (valid) timeoutRunnable = null
                    valid && HIDDEN_VIEWS.isNotEmpty()
                }
                if (shouldRestore) restoreAllHidden()
            }
            timeoutRunnable = task
            Pair(stale, task)
        }
        tasks.first?.let { mainHandler.removeCallbacks(it) }
        mainHandler.postDelayed(tasks.second, SAFETY_TIMEOUT_MS)
    }

    private fun restoreAllHidden() {
        val entries: List<Map.Entry<View, HiddenInfo>>
        val pendingTimeout: Runnable?
        synchronized(STATE_LOCK) {
            entries = HIDDEN_VIEWS.entries.toList()
            HIDDEN_VIEWS.clear()
            pendingTimeout = timeoutRunnable
            timeoutRunnable = null
            timeoutGuard.cancel()
        }
        pendingTimeout?.let { mainHandler.removeCallbacks(it) }
        for ((view, info) in entries) {
            try {
                restoreSingleView(view, info, restoreSurface = true)
            } catch (_: Throwable) {
                // 单个 View 恢复失败不影响其余 View。
            }
        }
    }

    private fun restoreSingleView(view: View, info: HiddenInfo, restoreSurface: Boolean) {
        if (restoreSurface) {
            val recorded = info.surface
            if (recorded != null) {
                val current = findSurface(view)
                val recordedValid = runCatching { recorded.isValid() }.getOrDefault(false)
                if (ScreenshotHidePolicy.canRestoreSurfaceAlpha(recorded, current, recordedValid)) {
                    applySurfaceAlpha(recorded, 1f)
                }
            }
        }
        try {
            view.visibility = info.visibilityBefore
        } catch (_: Throwable) {
            // 忽略 View 状态异常。
        }
    }

    private fun findSurface(view: View): SurfaceControl? =
        runCatching {
            val viewRootImpl = View::class.java.methodOrNull("getViewRootImpl")?.invoke(view) ?: return null
            val surfaceObj = viewRootImpl.javaClass.methodOrNull("getSurfaceControl")?.invoke(viewRootImpl)
            val surface = surfaceObj as? SurfaceControl ?: return null
            if (surface.isValid()) surface else null
        }.getOrNull()

    private fun applySurfaceAlpha(surface: SurfaceControl?, alpha: Float): Boolean {
        if (surface == null || !runCatching { surface.isValid() }.getOrDefault(false)) return false
        return runCatching {
            val transaction = SurfaceControl.Transaction()
            try {
                transaction.setAlpha(surface, alpha)
                val appliedSync = runCatching {
                    val method: Method = SurfaceControl.Transaction::class.java
                        .methodOrNull("apply", Boolean::class.javaPrimitiveType!!)
                        ?: return@runCatching false
                    method.invoke(transaction, true)
                    true
                }.getOrDefault(false)
                if (!appliedSync) transaction.apply()
            } finally {
                try {
                    transaction.close()
                } catch (_: Throwable) {
                    // 忽略 close 异常。
                }
            }
            true
        }.getOrDefault(false)
    }

    companion object {
        private const val SAFETY_TIMEOUT_MS = 4000L
        private val STATE_LOCK = Any()
        private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
        private val HIDDEN_VIEWS = WeakHashMap<View, HiddenInfo>()
        private val RECEIVERS = WeakHashMap<View, BroadcastReceiver>()
        private var timeoutRunnable: Runnable? = null
        private val timeoutGuard = ScreenshotTimeoutGuard()

        @Volatile
        private var prefListenerRegistered = false
    }
}
