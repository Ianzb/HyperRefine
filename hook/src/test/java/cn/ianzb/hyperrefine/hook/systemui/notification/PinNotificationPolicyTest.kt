package cn.ianzb.hyperrefine.hook.systemui.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinNotificationPolicyTest {

    private fun info(
        tail: Boolean = false,
        warning: Boolean = false,
        focus: Boolean = false,
        priority: Int = Int.MAX_VALUE,
    ) = PinEntryInfo(tail, warning, focus, priority)

    @Test
    fun defaults_areNeutralUnpinned() {
        val default = PinEntryInfo()
        assertEquals(false, default.isShowAtTail)
        assertEquals(false, default.isSystemWarning)
        assertEquals(false, default.isFocus)
        assertEquals(Int.MAX_VALUE, default.pinnedPriority)
        assertEquals(PinEntryInfo.DEFAULT, default)
        assertEquals(17, PinNotificationPolicy.compare(default, PinEntryInfo(), 17))
    }

    @Test
    fun tailAlwaysSortedLast() {
        val tail = info(tail = true, warning = true, focus = true, priority = 0)
        val normal = info(tail = false, warning = false, focus = false, priority = 100)
        assertTrue(PinNotificationPolicy.compare(normal, tail, 99) < 0)
        assertTrue(PinNotificationPolicy.compare(tail, normal, -99) > 0)
        // tail differs wins over warning/focus/pinned priority
        assertTrue(
            PinNotificationPolicy.compare(
                info(tail = true, warning = false),
                info(tail = false, warning = true),
                0,
            ) > 0,
        )
    }

    @Test
    fun systemWarningComesBeforeFocusAndPinned() {
        val warning = info(warning = true, priority = 10)
        val focus = info(focus = true, priority = 5)
        assertTrue(PinNotificationPolicy.compare(warning, focus, 1) < 0)
        assertTrue(PinNotificationPolicy.compare(focus, warning, -1) > 0)
        // same warning status -> focus decides
        assertTrue(
            PinNotificationPolicy.compare(
                info(warning = true, focus = true, priority = 50),
                info(warning = true, focus = false, priority = 0),
                5,
            ) < 0,
        )
    }

    @Test
    fun focusComesBeforePinnedPriority() {
        val focus = info(focus = true, priority = 100)
        val plainPinned = info(focus = false, priority = 0)
        assertTrue(PinNotificationPolicy.compare(focus, plainPinned, 12) < 0)
        assertTrue(PinNotificationPolicy.compare(plainPinned, focus, -12) > 0)
    }

    @Test
    fun pinnedPriorityOrdersOnlyWithinEqualTiers() {
        val higher = info(priority = 10)
        val lower = info(priority = 20)
        assertTrue(PinNotificationPolicy.compare(higher, lower, 7) < 0)
        assertTrue(PinNotificationPolicy.compare(lower, higher, -7) > 0)
        // unpinned has MAX priority and comes after pinned
        assertTrue(PinNotificationPolicy.compare(higher, PinEntryInfo(), 3) < 0)
        // pinned priority does not override higher-tier differences
        assertTrue(
            PinNotificationPolicy.compare(
                info(tail = false, priority = 1000),
                info(tail = true, priority = 0),
                1,
            ) < 0,
        )
        assertTrue(
            PinNotificationPolicy.compare(
                info(warning = true, priority = 0),
                info(warning = false, priority = 1000),
                1,
            ) < 0,
        )
        assertTrue(
            PinNotificationPolicy.compare(
                info(focus = true, priority = 0),
                info(focus = false, priority = 1000),
                1,
            ) < 0,
        )
    }

    @Test
    fun tieFallsBackToOriginalComparatorResult() {
        val a = info(warning = true, focus = true, priority = 10)
        val b = info(warning = true, focus = true, priority = 10)
        assertEquals(0, PinNotificationPolicy.compare(a, b, 0))
        assertEquals(42, PinNotificationPolicy.compare(a, b, 42))
        assertEquals(-123, PinNotificationPolicy.compare(a, b, -123))
        // distinct packages with same pinned priority also keep native order
        assertEquals(9, PinNotificationPolicy.compare(info(priority = 5), info(priority = 5), 9))
    }
}
