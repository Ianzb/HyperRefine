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

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.abs

internal object StatusBarDoubleTapPolicy {
    const val ACTION_DOWN = 0
    const val ACTION_UP = 1
    const val ACTION_MOVE = 2
    const val ACTION_CANCEL = 3
    const val ACTION_POINTER_DOWN = 5
    const val ACTION_POINTER_UP = 6

    const val TAP_MAX_DURATION_MS = 250L
    const val DOUBLE_TAP_MAX_INTERVAL_MS = 250L
    const val DEFAULT_TOUCH_SLOP_PX = 32f

    fun isTapDuration(durationMs: Long): Boolean =
        durationMs in 0L..TAP_MAX_DURATION_MS
}

/** 单指短按双击状态机：纯数值输入，不持有任何 Android 对象，非双击不产生任何消费。 */
internal class StatusBarDoubleTapDetector {
    private var lastTapValid = false
    private var lastTapTimeMs = 0L
    private var lastTapX = 0f
    private var lastTapY = 0f

    private var trackingDown = false
    private var downTimeMs = 0L
    private var downX = 0f
    private var downY = 0f

    fun reset() {
        lastTapValid = false
        trackingDown = false
    }

    fun onEvent(
        actionMasked: Int,
        pointerCount: Int,
        x: Float,
        y: Float,
        eventTimeMs: Long,
        touchSlop: Float = StatusBarDoubleTapPolicy.DEFAULT_TOUCH_SLOP_PX,
    ): Boolean {
        if (pointerCount > 1 ||
            actionMasked == StatusBarDoubleTapPolicy.ACTION_POINTER_DOWN ||
            actionMasked == StatusBarDoubleTapPolicy.ACTION_POINTER_UP
        ) {
            reset()
            return false
        }
        val slop = touchSlop.takeIf { it.isFinite() && it > 0f }
            ?: StatusBarDoubleTapPolicy.DEFAULT_TOUCH_SLOP_PX

        return when (actionMasked) {
            StatusBarDoubleTapPolicy.ACTION_DOWN -> {
                if (trackingDown) {
                    // 上一次手势缺少 UP/CANCEL，丢弃旧候选避免跨手势误配对。
                    lastTapValid = false
                }
                trackingDown = pointerCount == 1
                downTimeMs = eventTimeMs
                downX = x
                downY = y
                false
            }

            StatusBarDoubleTapPolicy.ACTION_MOVE -> {
                if (!trackingDown) return false
                if (pointerCount != 1 || !withinSlop(x, y, downX, downY, slop)) {
                    // 滑动/下拉超出 slop：取消本次按压并清空上一击，绝不触发息屏。
                    reset()
                }
                false
            }

            StatusBarDoubleTapPolicy.ACTION_CANCEL -> {
                reset()
                false
            }

            StatusBarDoubleTapPolicy.ACTION_UP -> {
                val validTap = trackingDown &&
                    pointerCount == 1 &&
                    StatusBarDoubleTapPolicy.isTapDuration(eventTimeMs - downTimeMs) &&
                    withinSlop(x, y, downX, downY, slop)
                trackingDown = false
                if (!validTap) {
                    lastTapValid = false
                    return false
                }
                val matched = lastTapValid &&
                    StatusBarDoubleTapPolicy.isTapDuration(eventTimeMs - lastTapTimeMs) &&
                    withinSlop(x, y, lastTapX, lastTapY, slop)
                if (matched) {
                    // 触发后清空，避免三击连续触发两次。
                    lastTapValid = false
                    true
                } else {
                    lastTapValid = true
                    lastTapTimeMs = eventTimeMs
                    lastTapX = x
                    lastTapY = y
                    false
                }
            }

            else -> false
        }
    }

    private fun withinSlop(x1: Float, y1: Float, x2: Float, y2: Float, slop: Float): Boolean =
        abs(x1 - x2) <= slop && abs(y1 - y2) <= slop
}

/** 仅双击状态栏（MiuiPhoneStatusBarView 空白处触摸回调），不改返回值、不设置 OnTouchListener。 */
class DoubleTapSleepHook : BaseHook() {
    override val key: String = StatusBarExtraKeys.DOUBLE_TAP_SLEEP

    override fun init() {
        val miuiViewClass = findClassOrNull(
            "com.android.systemui.statusbar.phone.MiuiPhoneStatusBarView",
            target.classLoader,
        ) ?: throw IllegalStateException("MiuiPhoneStatusBarView not found")
        require(View::class.java.isAssignableFrom(miuiViewClass)) { "MiuiPhoneStatusBarView is not a View" }

        val touchMethod = miuiViewClass.methodOrNull("onTouchEvent", MotionEvent::class.java)
            ?: throw IllegalStateException("PhoneStatusBarView.onTouchEvent not found")
        require(touchMethod.returnType == Boolean::class.javaPrimitiveType) { "onTouchEvent return type mismatch" }

        val goToSleepMethod = PowerManager::class.java.methodOrNull("goToSleep", Long::class.javaPrimitiveType!!)
            ?: throw IllegalStateException("PowerManager.goToSleep not found")
        require(
            goToSleepMethod.returnType == Void.TYPE &&
                !Modifier.isStatic(goToSleepMethod.modifiers)
        ) { "PowerManager.goToSleep signature mismatch" }

        val detectors = Collections.synchronizedMap(WeakHashMap<View, StatusBarDoubleTapDetector>())

        safeAfter(touchMethod, label = "doubleTapSleep") { param ->
            val view = param.thisObject as? View ?: return@safeAfter
            if (view.javaClass != miuiViewClass) return@safeAfter
            if (!HookPrefs.getBoolean(StatusBarExtraKeys.DOUBLE_TAP_SLEEP, false)) return@safeAfter
            val event = param.args.firstOrNull() as? MotionEvent ?: return@safeAfter

            val actionMasked = event.actionMasked
            val pointerCount = event.pointerCount
            val x = event.x
            val y = event.y
            val eventTimeMs = event.eventTime
            val slop = runCatching {
                ViewConfiguration.get(view.context).scaledTouchSlop.toFloat()
            }.getOrDefault(StatusBarDoubleTapPolicy.DEFAULT_TOUCH_SLOP_PX)

            val triggered = synchronized(detectors) {
                val detector = detectors[view] ?: StatusBarDoubleTapDetector().also { detectors[view] = it }
                detector.onEvent(actionMasked, pointerCount, x, y, eventTimeMs, slop)
            }
            if (triggered) {
                try {
                    val powerManager = view.context.getSystemService(Context.POWER_SERVICE)
                    if (powerManager != null) {
                        goToSleepMethod.invoke(powerManager, SystemClock.uptimeMillis())
                    }
                } catch (_: Throwable) {
                    // 息屏调用失败静默忽略，不向状态栏抛异常。
                }
            }
        }
    }
}
