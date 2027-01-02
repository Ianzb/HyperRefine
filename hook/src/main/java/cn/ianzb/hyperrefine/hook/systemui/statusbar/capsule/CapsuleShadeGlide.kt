/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 7b8a0b8f779f585f10773902127f5c60f2e1ed93.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: shade glide crossover mutex driven by the actual host attach lifecycle and
 * parent alpha chain (no panel-expansion hook, bounded to the transition window).
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import android.view.View
import android.view.ViewParent
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

/**
 * 「下拉连贯过渡动画」：控制中心顶栏与桌面状态栏胶囊在过渡重叠时，
 * 根据各自宿主父容器的实际透明度只保留更清晰的一份绘制，减少重影。
 *
 * 仅在开关开启且桌面 / 控制中心宿主同时存在时运行，过渡窗口最长约 1.8 秒，
 * 宿主卸载或关闭开关会立即恢复全部视图。
 */
object CapsuleShadeGlide {

    private const val TAG = "CapsuleBar glide"
    private const val MAX_TRANSITION_FRAMES = 108
    private const val SETTLE_FRAMES = 26
    private const val WATCHDOG_INTERVAL_MS = 150L

    private val mainHandler = Handler(Looper.getMainLooper())
    private var choreographer: Choreographer? = null
    private var running = false
    private var frameCount = 0
    private var settledFrames = 0
    private var lastWinner = 0
    private val suppressed = ArrayList<CircularStatusView>()

    private val frameCallback = Choreographer.FrameCallback { frameTimeNanos ->
        runCatching { onFrame() }.onFailure { HookHelper.log("$TAG frame failed", it) }
    }

    /** 过渡窗口结束后仍有抑制中的胶囊时，低频观察两侧可见性，面板收起后立即恢复。 */
    private val settleWatchdog = object : Runnable {
        override fun run() {
            watchdogScheduled = false
            if (!enabled() || !hasBothSides() || !bothSidesVisible()) {
                restoreAll()
                return
            }
            scheduleWatchdog()
        }
    }
    private var watchdogScheduled = false

    private fun scheduleWatchdog() {
        if (watchdogScheduled) return
        watchdogScheduled = true
        mainHandler.postDelayed(settleWatchdog, WATCHDOG_INTERVAL_MS)
    }

    private fun cancelWatchdog() {
        if (!watchdogScheduled) return
        watchdogScheduled = false
        mainHandler.removeCallbacks(settleWatchdog)
    }

    private fun bothSidesVisible(): Boolean {
        val homeAlpha = maxEffectiveParentAlpha(capsuleViews(CapsuleLocation.HOME))
        val shadeAlpha = maxEffectiveParentAlpha(
            capsuleViews(CapsuleLocation.QS) + capsuleViews(CapsuleLocation.QS_FAKE)
        )
        return homeAlpha > 0.05f && shadeAlpha > 0.05f
    }

    fun enabled(): Boolean {
        val cfg = CapsuleBarRuntime.config
        return CapsuleBarRuntime.enabled && cfg.shadeGlideAnim
    }

    /** 配置或宿主会话变化后调用（主线程）。 */
    fun onStateChanged() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { onStateChanged() }
            return
        }
        if (!enabled()) {
            stopAndRestore()
            return
        }
        if (!hasBothSides()) {
            stopAndRestore()
            return
        }
        startIfNeeded()
    }

    /** 宿主卸载时调用，确保被抑制的桌面胶囊恢复绘制。 */
    fun onHostDetached() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { onHostDetached() }
            return
        }
        if (!hasShadeSide()) {
            stopAndRestore()
        } else if (!enabled()) {
            stopAndRestore()
        }
    }

    private fun startIfNeeded() {
        if (running) return
        cancelWatchdog()
        running = true
        frameCount = 0
        settledFrames = 0
        lastWinner = 0
        val instance = choreographer ?: runCatching { Choreographer.getInstance() }
            .onFailure { HookHelper.log("$TAG choreographer unavailable", it) }
            .getOrNull()
            .also { choreographer = it } ?: run {
            running = false
            return
        }
        instance.postFrameCallback(frameCallback)
    }

    private fun stop() {
        if (!running) return
        running = false
        choreographer?.let { runCatching { it.removeFrameCallback(frameCallback) } }
        if (suppressed.isNotEmpty()) scheduleWatchdog()
    }

    private fun stopAndRestore() {
        stop()
        restoreAll()
    }

    private fun restoreAll() {
        cancelWatchdog()
        if (suppressed.isEmpty()) return
        for (view in suppressed) {
            runCatching {
                if (view.suppressDrawForGlide) {
                    view.suppressDrawForGlide = false
                    view.invalidate()
                }
                if (view.alpha != 1f) view.alpha = 1f
            }
        }
        suppressed.clear()
    }

    private fun suppress(view: CircularStatusView) {
        if (!view.suppressDrawForGlide) {
            view.suppressDrawForGlide = true
            view.invalidate()
        }
        if (view.alpha != 0f) view.alpha = 0f
        if (suppressed.none { it === view }) suppressed.add(view)
    }

    private fun release(view: CircularStatusView) {
        if (view.suppressDrawForGlide) {
            view.suppressDrawForGlide = false
            view.invalidate()
        }
        if (view.alpha != 1f) view.alpha = 1f
        suppressed.removeAll { it === view }
    }

    private fun onFrame() {
        if (!running) return
        if (!enabled() || !hasBothSides()) {
            stopAndRestore()
            return
        }
        frameCount++
        val homeViews = capsuleViews(CapsuleLocation.HOME)
        val shadeViews = capsuleViews(CapsuleLocation.QS) + capsuleViews(CapsuleLocation.QS_FAKE)
        val homeAlpha = maxEffectiveParentAlpha(homeViews)
        val shadeAlpha = maxEffectiveParentAlpha(shadeViews)

        val bothVisible = homeAlpha > 0.05f && shadeAlpha > 0.05f
        if (bothVisible) {
            val winner = if (shadeAlpha > homeAlpha + 0.02f) 2 else 1
            if (winner == 1) {
                for (v in shadeViews) suppress(v)
                for (v in homeViews) release(v)
            } else {
                for (v in homeViews) suppress(v)
                for (v in shadeViews) release(v)
            }
            if (winner == lastWinner) settledFrames++ else settledFrames = 0
            lastWinner = winner
        } else {
            // 非重叠期完全跟随原生可见性，保持两侧正常绘制。
            for (v in homeViews) release(v)
            for (v in shadeViews) release(v)
            if (lastWinner == 0) settledFrames++ else {
                lastWinner = 0
                settledFrames = 0
            }
        }

        if (frameCount >= MAX_TRANSITION_FRAMES || settledFrames >= SETTLE_FRAMES) {
            stop()
            if (bothVisible && shadeAlpha > homeAlpha + 0.02f) {
                // 控制中心仍在前台时保持桌面胶囊让位，待宿主卸载或状态变化时恢复。
                for (v in homeViews) suppress(v)
            } else if (!bothVisible) {
                restoreAll()
            }
            return
        }
        choreographer?.postFrameCallback(frameCallback)
    }

    private fun hasBothSides(): Boolean =
        capsuleViews(CapsuleLocation.HOME).isNotEmpty() && hasShadeSide()

    private fun hasShadeSide(): Boolean =
        capsuleViews(CapsuleLocation.QS).isNotEmpty() || capsuleViews(CapsuleLocation.QS_FAKE).isNotEmpty()

    private fun capsuleViews(location: CapsuleLocation): List<CircularStatusView> {
        val sessions = CapsuleHostManager.sessionsSnapshot()
        if (sessions.isEmpty()) return emptyList()
        val result = ArrayList<CircularStatusView>(2)
        for (session in sessions) {
            if (session.location != location) continue
            val view = session.capsuleViewOrNull() ?: continue
            if (!isCandidate(view)) continue
            result.add(view)
        }
        return result
    }

    private fun isCandidate(view: CircularStatusView): Boolean =
        view.isAttachedToWindow && view.isShown && view.width > 0 && view.height > 0

    private fun maxEffectiveParentAlpha(views: List<CircularStatusView>): Float {
        var max = 0f
        for (view in views) {
            val alpha = parentChainAlpha(view)
            if (alpha > max) max = alpha
        }
        return max
    }

    private fun parentChainAlpha(view: View): Float {
        var alpha = 1f
        var current: ViewParent? = view.parent
        var depth = 0
        while (current is View && depth < 24) {
            if (current.visibility != View.VISIBLE) return 0f
            alpha *= current.alpha
            alpha *= current.transitionAlpha
            if (alpha <= 0.01f) return 0f
            current = current.parent
            depth++
        }
        return alpha.coerceIn(0f, 1f)
    }
}
