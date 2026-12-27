package cn.ianzb.hyperrefine.hook.systemui.statusbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusBarTapActionPolicyTest {

    private val maskAll = 0x800000 or 0x100000 or 0x20000

    @Test
    fun resolveAction_prefersDoublePrefForDoubleTapAndFallsBackToDefault() {
        assertEquals(
            StatusBarExtraKeys.ACTION_SCREENSHOT,
            StatusBarTapActionPolicy.resolveAction(
                isDoubleTap = false,
                single = StatusBarExtraKeys.ACTION_SCREENSHOT,
                double = StatusBarExtraKeys.ACTION_LOCK_SCREEN,
            ),
        )
        assertEquals(
            StatusBarExtraKeys.ACTION_LOCK_SCREEN,
            StatusBarTapActionPolicy.resolveAction(
                isDoubleTap = true,
                single = StatusBarExtraKeys.ACTION_SCREENSHOT,
                double = StatusBarExtraKeys.ACTION_LOCK_SCREEN,
            ),
        )

        // 缺失或未知值一律回退默认，不执行自定义动作。
        assertEquals(
            StatusBarExtraKeys.ACTION_DEFAULT,
            StatusBarTapActionPolicy.resolveAction(false, null, StatusBarExtraKeys.ACTION_LOCK_SCREEN),
        )
        assertEquals(
            StatusBarExtraKeys.ACTION_DEFAULT,
            StatusBarTapActionPolicy.resolveAction(true, StatusBarExtraKeys.ACTION_SCREENSHOT, null),
        )
        assertEquals(
            StatusBarExtraKeys.ACTION_DEFAULT,
            StatusBarTapActionPolicy.resolveAction(false, "unknown_action", null),
        )
        assertEquals(
            StatusBarExtraKeys.ACTION_DEFAULT,
            StatusBarTapActionPolicy.resolveAction(true, null, "unknown_action"),
        )
    }

    @Test
    fun disabledMask_requiresAllThreeBitsAndPartialBitsDoNotBlock() {
        assertTrue(StatusBarTapActionPolicy.isDisabledMask(maskAll))
        assertTrue(StatusBarTapActionPolicy.isDisabledMask(maskAll or 0x1))
        assertFalse(StatusBarTapActionPolicy.isDisabledMask(null))
        assertFalse(StatusBarTapActionPolicy.isDisabledMask(0))
        assertFalse(StatusBarTapActionPolicy.isDisabledMask(0x800000))
        assertFalse(StatusBarTapActionPolicy.isDisabledMask(0x100000))
        assertFalse(StatusBarTapActionPolicy.isDisabledMask(0x20000))
        assertFalse(StatusBarTapActionPolicy.isDisabledMask(0x800000 or 0x100000))
        assertFalse(StatusBarTapActionPolicy.isDisabledMask(0x800000 or 0x20000))
        assertFalse(StatusBarTapActionPolicy.isDisabledMask(0x100000 or 0x20000))
    }

    @Test
    fun debounce_swallowsWithinWindowAndAllowsExactBoundaryOrClockReset() {
        assertEquals(600L, StatusBarTapActionPolicy.DEBOUNCE_MS)

        assertFalse(StatusBarTapActionPolicy.isDebounced(null, 10_000L))
        assertTrue(StatusBarTapActionPolicy.isDebounced(1_000L, 1_001L))
        assertTrue(StatusBarTapActionPolicy.isDebounced(1_000L, 1_599L))
        assertFalse(StatusBarTapActionPolicy.isDebounced(1_000L, 1_600L))
        assertFalse(StatusBarTapActionPolicy.isDebounced(1_000L, 1_601L))

        // elapsedRealtime 回退（重启 / 时钟重置）视为允许，不吞点击。
        assertFalse(StatusBarTapActionPolicy.isDebounced(1_000L, 999L))
        assertFalse(StatusBarTapActionPolicy.isDebounced(1_000L, 0L))
    }

    @Test
    fun decide_defaultOrUnavailableFlowProceedsNative() {
        assertEquals(
            TapDecision.PROCEED,
            StatusBarTapActionPolicy.decide(
                action = StatusBarExtraKeys.ACTION_DEFAULT,
                disableState = maskAll,
                flowAvailable = true,
                lastClickMs = 1_000L,
                nowMs = 1_100L,
            ),
        )
        assertEquals(
            TapDecision.PROCEED,
            StatusBarTapActionPolicy.decide(
                action = "unknown_action",
                disableState = maskAll,
                flowAvailable = true,
                lastClickMs = 1_000L,
                nowMs = 1_100L,
            ),
        )
        // 状态流不可读时必须放行原生，不得误吞点击。
        assertEquals(
            TapDecision.PROCEED,
            StatusBarTapActionPolicy.decide(
                action = StatusBarExtraKeys.ACTION_SCREENSHOT,
                disableState = maskAll,
                flowAvailable = false,
                lastClickMs = null,
                nowMs = 1_000L,
            ),
        )
    }

    @Test
    fun decide_maskBlockSwallowsWithoutOtherConditionsBeingRelevant() {
        for (action in StatusBarExtraKeys.ACTION_VALUES.filter { it != StatusBarExtraKeys.ACTION_DEFAULT }) {
            assertEquals(
                action,
                TapDecision.SWALLOW,
                StatusBarTapActionPolicy.decide(
                    action = action,
                    disableState = maskAll,
                    flowAvailable = true,
                    lastClickMs = null,
                    nowMs = 5_000L,
                ),
            )
        }
    }

    @Test
    fun decide_partialMaskDoesNotSwallowAndDebounceUses600ExactBoundary() {
        assertEquals(
            TapDecision.HANDLE,
            StatusBarTapActionPolicy.decide(
                action = StatusBarExtraKeys.ACTION_LOCK_SCREEN,
                disableState = 0x800000 or 0x100000,
                flowAvailable = true,
                lastClickMs = null,
                nowMs = 5_000L,
            ),
        )
        assertEquals(
            TapDecision.SWALLOW,
            StatusBarTapActionPolicy.decide(
                action = StatusBarExtraKeys.ACTION_LOCK_SCREEN,
                disableState = 0,
                flowAvailable = true,
                lastClickMs = 1_000L,
                nowMs = 1_599L,
            ),
        )
        assertEquals(
            TapDecision.HANDLE,
            StatusBarTapActionPolicy.decide(
                action = StatusBarExtraKeys.ACTION_LOCK_SCREEN,
                disableState = 0,
                flowAvailable = true,
                lastClickMs = 1_000L,
                nowMs = 1_600L,
            ),
        )
        assertEquals(
            TapDecision.HANDLE,
            StatusBarTapActionPolicy.decide(
                action = StatusBarExtraKeys.ACTION_LOCK_SCREEN,
                disableState = 0,
                flowAvailable = true,
                lastClickMs = 1_000L,
                nowMs = 900L,
            ),
        )
    }

    @Test
    fun decide_disabledActionStillHandlesSoCallerRecordsClick() {
        assertEquals(
            TapDecision.HANDLE,
            StatusBarTapActionPolicy.decide(
                action = StatusBarExtraKeys.ACTION_DISABLED,
                disableState = 0,
                flowAvailable = true,
                lastClickMs = null,
                nowMs = 2_000L,
            ),
        )
    }
}
