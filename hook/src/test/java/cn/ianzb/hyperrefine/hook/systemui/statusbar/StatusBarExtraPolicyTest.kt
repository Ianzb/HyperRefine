package cn.ianzb.hyperrefine.hook.systemui.statusbar

import cn.ianzb.hyperrefine.hook.screenshot.ScreenshotHideStatusBarPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusBarExtraPolicyTest {

    private fun tap(d: StatusBarDoubleTapDetector, downAt: Long, upAt: Long, x: Float = 10f, y: Float = 20f): Boolean {
        d.onEvent(StatusBarDoubleTapPolicy.ACTION_DOWN, 1, x, y, downAt)
        return d.onEvent(StatusBarDoubleTapPolicy.ACTION_UP, 1, x, y, upAt)
    }

    @Test
    fun doubleTap_twoShortTapsWithinWindow_triggersOnceOnSecondUp() {
        val detector = StatusBarDoubleTapDetector()
        assertFalse(detector.onEvent(StatusBarDoubleTapPolicy.ACTION_DOWN, 1, 12f, 30f, 100L))
        assertFalse(detector.onEvent(StatusBarDoubleTapPolicy.ACTION_UP, 1, 12f, 30f, 150L))

        assertFalse(detector.onEvent(StatusBarDoubleTapPolicy.ACTION_DOWN, 1, 14f, 31f, 200L))
        assertTrue(detector.onEvent(StatusBarDoubleTapPolicy.ACTION_UP, 1, 13f, 32f, 240L))

        // 三击不连续触发两次；第四击与第三击重新配对后触发。
        assertFalse(tap(detector, 260L, 290L))
        assertTrue(tap(detector, 320L, 360L))
    }

    @Test
    fun doubleTap_rejectsLongPressAndChecksExactBoundaryDurations() {
        assertTrue(StatusBarDoubleTapPolicy.isTapDuration(0L))
        assertTrue(StatusBarDoubleTapPolicy.isTapDuration(250L))
        assertFalse(StatusBarDoubleTapPolicy.isTapDuration(251L))
        assertFalse(StatusBarDoubleTapPolicy.isTapDuration(-1L))

        // 第一次为长按：不记为候选第一击。
        val longFirst = StatusBarDoubleTapDetector()
        assertFalse(tap(longFirst, 0L, 260L))
        assertFalse(tap(longFirst, 280L, 300L))

        // 两次 UP 间隔恰好 250ms 触发，超过 250ms 不触发；第二次按压超 250ms 也不触发。
        val exactBoundary = StatusBarDoubleTapDetector()
        assertFalse(tap(exactBoundary, 0L, 100L))
        assertFalse(exactBoundary.onEvent(StatusBarDoubleTapPolicy.ACTION_DOWN, 1, 10f, 20f, 200L))
        assertTrue(exactBoundary.onEvent(StatusBarDoubleTapPolicy.ACTION_UP, 1, 10f, 20f, 350L))

        val overBoundary = StatusBarDoubleTapDetector()
        assertFalse(tap(overBoundary, 0L, 100L))
        assertFalse(tap(overBoundary, 200L, 351L))

        val slowSecondTap = StatusBarDoubleTapDetector()
        assertFalse(tap(slowSecondTap, 0L, 100L))
        assertFalse(tap(slowSecondTap, 120L, 371L))
    }

    @Test
    fun doubleTap_rejectsSwipeMovementAndCancel() {
        val detector = StatusBarDoubleTapDetector()
        assertFalse(tap(detector, 0L, 50L))

        // 第二次按下后滑动超出 slop：本次抬起不触发。
        assertFalse(detector.onEvent(StatusBarDoubleTapPolicy.ACTION_DOWN, 1, 10f, 20f, 80L))
        assertFalse(detector.onEvent(StatusBarDoubleTapPolicy.ACTION_MOVE, 1, 80f, 20f, 100L))
        assertFalse(detector.onEvent(StatusBarDoubleTapPolicy.ACTION_UP, 1, 80f, 20f, 120L))

        // 下一次干净双击恢复正常。
        assertFalse(tap(detector, 160L, 200L))
        assertTrue(tap(detector, 230L, 270L))

        // ACTION_CANCEL 清空第一击候选。
        assertFalse(tap(detector, 500L, 530L))
        assertFalse(detector.onEvent(StatusBarDoubleTapPolicy.ACTION_DOWN, 1, 10f, 20f, 560L))
        assertFalse(detector.onEvent(StatusBarDoubleTapPolicy.ACTION_CANCEL, 1, 10f, 20f, 570L))
        assertFalse(tap(detector, 580L, 610L))
    }

    @Test
    fun doubleTap_rejectsMultiPointerAndInvalidSlopInputs() {
        val detector = StatusBarDoubleTapDetector()
        assertFalse(tap(detector, 0L, 40L))
        assertFalse(detector.onEvent(StatusBarDoubleTapPolicy.ACTION_POINTER_DOWN, 2, 10f, 20f, 60L))
        assertFalse(detector.onEvent(StatusBarDoubleTapPolicy.ACTION_UP, 1, 10f, 20f, 80L))

        // 非单调时间戳安全拒绝。
        val timeJump = StatusBarDoubleTapDetector()
        assertFalse(tap(timeJump, 500L, 540L))
        assertFalse(timeJump.onEvent(StatusBarDoubleTapPolicy.ACTION_DOWN, 1, 10f, 20f, 510L))
        assertFalse(timeJump.onEvent(StatusBarDoubleTapPolicy.ACTION_UP, 1, 10f, 20f, 530L))

        // 非法 slop（0、负值、NaN）回退默认 slop：近距离双击仍触发，大偏移不触发。
        val badSlop = StatusBarDoubleTapDetector()
        badSlop.onEvent(StatusBarDoubleTapPolicy.ACTION_DOWN, 1, 0f, 0f, 100L, 0f)
        assertFalse(badSlop.onEvent(StatusBarDoubleTapPolicy.ACTION_UP, 1, 0f, 0f, 130L, Float.NaN))
        badSlop.onEvent(StatusBarDoubleTapPolicy.ACTION_DOWN, 1, 2f, 2f, 180L, -4f)
        assertTrue(badSlop.onEvent(StatusBarDoubleTapPolicy.ACTION_UP, 1, 2f, 2f, 210L, -4f))

        val wideOffset = StatusBarDoubleTapDetector()
        tap(wideOffset, 0L, 30L, 0f, 0f)
        assertFalse(wideOffset.onEvent(StatusBarDoubleTapPolicy.ACTION_DOWN, 1, 300f, 0f, 80L, 20f))
        assertFalse(wideOffset.onEvent(StatusBarDoubleTapPolicy.ACTION_UP, 1, 300f, 0f, 110L, 20f))
    }

    @Test
    fun batteryPolicy_mapsFourKeysToIndependentChildViews() {
        assertEquals(
            listOf(
                StatusBarExtraKeys.BATTERY_HIDE_ICON,
                StatusBarExtraKeys.BATTERY_HIDE_DIGITAL,
                StatusBarExtraKeys.BATTERY_HIDE_PERCENT_MARK,
                StatusBarExtraKeys.BATTERY_HIDE_CHARGE,
            ),
            BatteryDetailPolicy.keys,
        )
        BatteryDetailPolicy.keys.forEach { key ->
            assertTrue(key, BatteryDetailPolicy.fieldNamesForKey(key).isNotEmpty())
        }
        assertEquals(
            listOf("mBatteryIconView", "mHollowBatteryIconView"),
            BatteryDetailPolicy.fieldNamesForKey(StatusBarExtraKeys.BATTERY_HIDE_ICON),
        )
        assertEquals(
            listOf("mBatteryPercentView"),
            BatteryDetailPolicy.fieldNamesForKey(StatusBarExtraKeys.BATTERY_HIDE_DIGITAL),
        )
        assertEquals(
            listOf("mBatteryPercentMarkView"),
            BatteryDetailPolicy.fieldNamesForKey(StatusBarExtraKeys.BATTERY_HIDE_PERCENT_MARK),
        )
        assertEquals(
            listOf("mBatteryChargingView"),
            BatteryDetailPolicy.fieldNamesForKey(StatusBarExtraKeys.BATTERY_HIDE_CHARGE),
        )
        assertTrue(BatteryDetailPolicy.fieldNamesForKey("unknown_battery_key").isEmpty())

        // 隐藏数字绝不连带隐藏百分号或图标。
        val digitalFields = BatteryDetailPolicy.fieldNamesForKey(StatusBarExtraKeys.BATTERY_HIDE_DIGITAL)
        assertFalse("mBatteryPercentMarkView" in digitalFields)
        assertFalse("mBatteryIconView" in digitalFields)
    }

    @Test
    fun batteryPolicy_visibilityMatchesNativeRestoreRules() {
        // 开启时全部目标字段 GONE(8)。
        assertEquals(8, BatteryDetailPolicy.visibilityFor(StatusBarExtraKeys.BATTERY_HIDE_ICON, true, "mBatteryIconView", 3, false, false))
        assertEquals(8, BatteryDetailPolicy.visibilityFor(StatusBarExtraKeys.BATTERY_HIDE_DIGITAL, true, "mBatteryPercentView", 3, false, false))
        assertEquals(8, BatteryDetailPolicy.visibilityFor(StatusBarExtraKeys.BATTERY_HIDE_PERCENT_MARK, true, "mBatteryPercentMarkView", 3, true, false))
        assertEquals(8, BatteryDetailPolicy.visibilityFor(StatusBarExtraKeys.BATTERY_HIDE_CHARGE, true, "mBatteryChargingView", 1, true, false))

        // 关闭时按原生样式恢复图标二选一可见。
        assertEquals(8, BatteryDetailPolicy.visibilityFor(StatusBarExtraKeys.BATTERY_HIDE_ICON, false, "mBatteryIconView", 1, false, false))
        assertEquals(0, BatteryDetailPolicy.visibilityFor(StatusBarExtraKeys.BATTERY_HIDE_ICON, false, "mHollowBatteryIconView", 1, false, false))
        assertEquals(0, BatteryDetailPolicy.visibilityFor(StatusBarExtraKeys.BATTERY_HIDE_ICON, false, "mBatteryIconView", 0, false, false))
        assertEquals(8, BatteryDetailPolicy.visibilityFor(StatusBarExtraKeys.BATTERY_HIDE_ICON, false, "mHollowBatteryIconView", 0, false, false))

        // 充电闪电仅在原生会显示充电图标的条件下恢复可见。
        assertEquals(0, BatteryDetailPolicy.visibilityFor(StatusBarExtraKeys.BATTERY_HIDE_CHARGE, false, "mBatteryChargingView", 2, true, false))
        assertEquals(8, BatteryDetailPolicy.visibilityFor(StatusBarExtraKeys.BATTERY_HIDE_CHARGE, false, "mBatteryChargingView", 3, true, false))
        assertEquals(8, BatteryDetailPolicy.visibilityFor(StatusBarExtraKeys.BATTERY_HIDE_CHARGE, false, "mBatteryChargingView", 1, false, false))
        assertEquals(8, BatteryDetailPolicy.visibilityFor(StatusBarExtraKeys.BATTERY_HIDE_CHARGE, false, "mBatteryChargingView", 1, true, true))
    }

    @Test
    fun mobileTypeAndScreenshotPolicies_handleBlankAndBroadcastStates() {
        assertNull(MobileTypeTextPolicy.customOrNull(null))
        assertNull(MobileTypeTextPolicy.customOrNull(""))
        assertNull(MobileTypeTextPolicy.customOrNull("   \t\n"))
        assertEquals("5G+", MobileTypeTextPolicy.customOrNull("5G+"))
        assertEquals(" 极速 ", MobileTypeTextPolicy.customOrNull(" 极速 "))

        val action = ScreenshotHidePolicy.SCREENSHOT_ACTION
        assertEquals(ScreenshotHidePolicy.ACTION_HIDE, ScreenshotHidePolicy.decide(action, false, true))
        assertEquals(ScreenshotHidePolicy.ACTION_RESTORE, ScreenshotHidePolicy.decide(action, true, true))
        assertEquals(ScreenshotHidePolicy.ACTION_RESTORE, ScreenshotHidePolicy.decide(action, false, false))
        assertEquals(ScreenshotHidePolicy.ACTION_IGNORE, ScreenshotHidePolicy.decide("other.action", false, true))
        assertEquals(ScreenshotHidePolicy.ACTION_IGNORE, ScreenshotHidePolicy.decide(null, true, true))
    }

    @Test
    fun captureRestoresOnFailureAndPreservesOriginalError() {
        val events = mutableListOf<String>()
        val failure = IllegalStateException()
        val result = runCatching {
            ScreenshotHideStatusBarPolicy.captureWithRestore(
                send = { events.add("finished=$it") },
                settle = { events.add("settle") },
                capture = { events.add("capture"); throw failure },
            )
        }
        assertTrue(result.exceptionOrNull() === failure)
        assertEquals(listOf("finished=false", "settle", "capture", "finished=true"), events)
    }

    @Test
    fun failedHideDoesNotDelayOrRepeatCapture() {
        val events = mutableListOf<String>()
        val result = ScreenshotHideStatusBarPolicy.captureWithRestore(
            send = { events.add("finished=$it"); false },
            settle = { events.add("settle") },
            capture = { events.add("capture"); 17 },
        )
        assertEquals(17, result)
        assertEquals(listOf("finished=false", "capture"), events)
    }

    @Test
    fun screenshotSenderPolicy_onlyOverridesTouchAssistantWhenEnabled() {
        assertTrue(
            ScreenshotHideStatusBarPolicy.shouldOverrideTouchAssistant(
                "touch_assistant_enabled",
                true,
            ),
        )
        assertFalse(
            ScreenshotHideStatusBarPolicy.shouldOverrideTouchAssistant(
                "touch_assistant_enabled",
                false,
            ),
        )
        assertFalse(ScreenshotHideStatusBarPolicy.shouldOverrideTouchAssistant("other_setting", true))
        assertFalse(ScreenshotHideStatusBarPolicy.shouldOverrideTouchAssistant(null, true))

        assertTrue(ScreenshotHideStatusBarPolicy.shouldHookCaptureDisplay(37))
        assertFalse(ScreenshotHideStatusBarPolicy.shouldHookCaptureDisplay(36))
        assertTrue(ScreenshotHideStatusBarPolicy.shouldSendStart(true, true))
        assertFalse(ScreenshotHideStatusBarPolicy.shouldSendStart(false, true))
        assertFalse(ScreenshotHideStatusBarPolicy.shouldSendStart(true, false))
        assertEquals(80L, ScreenshotHideStatusBarPolicy.SETTLE_DELAY_MS)
    }

    @Test
    fun screenshotRestoreOnlyTouchesOriginalValidSurfaceInstance() {
        val original = Any()
        val replacement = Any()
        assertTrue(ScreenshotHidePolicy.canRestoreSurfaceAlpha(original, original, true))
        assertFalse(
            "重建后的新窗口 Surface 不是原实例，不得强制恢复透明度",
            ScreenshotHidePolicy.canRestoreSurfaceAlpha(original, replacement, true),
        )
        assertFalse(
            ScreenshotHidePolicy.canRestoreSurfaceAlpha(original, original, false),
        )
        assertFalse(ScreenshotHidePolicy.canRestoreSurfaceAlpha(null, original, true))
        assertFalse(ScreenshotHidePolicy.canRestoreSurfaceAlpha(original, null, true))
    }

    @Test
    fun screenshotTimeoutGuardConsecutiveHidesRestartDeadline() {
        val guard = ScreenshotTimeoutGuard()
        val first = guard.scheduleNew()
        assertFalse(guard.consumeIfCurrent(0L))

        val second = guard.scheduleNew()
        assertTrue(second > first)
        assertFalse("第二次截屏开始后第一次超时令牌必须失效", guard.consumeIfCurrent(first))
        assertTrue("第二次截屏的新超时令牌到时必须有效", guard.consumeIfCurrent(second))
        assertFalse("同一超时令牌只能消费一次", guard.consumeIfCurrent(second))

        val third = guard.scheduleNew()
        val fourth = guard.scheduleNew()
        val fifth = guard.scheduleNew()
        assertFalse(guard.consumeIfCurrent(third))
        assertFalse(guard.consumeIfCurrent(fourth))
        assertTrue(guard.consumeIfCurrent(fifth))

        val cancelled = guard.scheduleNew()
        guard.cancel()
        assertFalse("手动恢复/取消后未触发超时令牌不得再恢复", guard.consumeIfCurrent(cancelled))
        val afterCancel = guard.scheduleNew()
        assertTrue(guard.consumeIfCurrent(afterCancel))
    }
}
