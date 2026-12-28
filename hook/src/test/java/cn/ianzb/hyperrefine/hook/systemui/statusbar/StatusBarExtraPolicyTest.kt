package cn.ianzb.hyperrefine.hook.systemui.statusbar

import cn.ianzb.hyperrefine.hook.screenshot.ScreenshotHideStatusBarPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusBarExtraPolicyTest {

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
    fun screenshotIslandLayerOnlyAppendsWhenBothSwitchesEnabledOnDefaultDisplay() {
        val existing = listOf("StatusBar")
        assertTrue(
            ScreenshotHideStatusBarPolicy.shouldAppendIslandLayer(
                0,
                hideStatusBar = true,
                hideIsland = true,
                existingLayers = existing,
            ),
        )
        assertEquals(
            listOf("StatusBar", ScreenshotHideStatusBarPolicy.DYNAMIC_ISLAND_LAYER),
            ScreenshotHideStatusBarPolicy.appendIslandLayer(0, true, true, existing),
        )
        assertFalse(ScreenshotHideStatusBarPolicy.shouldAppendIslandLayer(0, true, false, existing))
        assertFalse(ScreenshotHideStatusBarPolicy.shouldAppendIslandLayer(0, false, true, existing))
        assertFalse(ScreenshotHideStatusBarPolicy.shouldAppendIslandLayer(1, true, true, existing))
        assertFalse(
            ScreenshotHideStatusBarPolicy.shouldAppendIslandLayer(
                0,
                true,
                true,
                listOf(ScreenshotHideStatusBarPolicy.DYNAMIC_ISLAND_LAYER),
            ),
        )
        assertEquals(
            existing,
            ScreenshotHideStatusBarPolicy.appendIslandLayer(0, true, false, existing),
        )
        assertEquals(
            listOf(ScreenshotHideStatusBarPolicy.DYNAMIC_ISLAND_LAYER),
            ScreenshotHideStatusBarPolicy.appendIslandLayer(0, true, true, emptyList()),
        )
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
