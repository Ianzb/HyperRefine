package cn.ianzb.hyperrefine.hook.systemui.statusbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationLimitPolicyTest {

    @Test fun allThreeNativeFieldsMustMatchTarget() {
        val synced = NotificationLimitPolicy.State(3, 3, 3)
        assertFalse(NotificationLimitPolicy.needsApply(synced, 3))

        val staticStuckAtOne = NotificationLimitPolicy.State(3, 1, 3)
        assertTrue(NotificationLimitPolicy.needsApply(staticStuckAtOne, 3))

        val showStuckAtOne = NotificationLimitPolicy.State(3, 3, 1)
        assertTrue(NotificationLimitPolicy.needsApply(showStuckAtOne, 3))

        val mainStuckAtOne = NotificationLimitPolicy.State(1, 1, 1)
        assertTrue(NotificationLimitPolicy.needsApply(mainStuckAtOne, 3))
    }

    @Test fun optionalNativeFieldsStillCompareMainField() {
        assertTrue(NotificationLimitPolicy.needsApply(NotificationLimitPolicy.State(1, null, null), 5))
        assertFalse(NotificationLimitPolicy.needsApply(NotificationLimitPolicy.State(5, null, null), 5))
    }

    @Test fun targetClampsAndBaseRejectsSentinel() {
        assertEquals(1, NotificationLimitPolicy.resolveTarget(0))
        assertEquals(16, NotificationLimitPolicy.resolveTarget(99))
        assertEquals(7, NotificationLimitPolicy.resolveTarget(7))
        assertEquals(3, NotificationLimitPolicy.resolveTarget(3))
        assertEquals(3, NotificationLimitPolicy.captureBase(Int.MAX_VALUE))
        assertEquals(3, NotificationLimitPolicy.captureBase(0))
        assertEquals(8, NotificationLimitPolicy.captureBase(8))
    }
}
