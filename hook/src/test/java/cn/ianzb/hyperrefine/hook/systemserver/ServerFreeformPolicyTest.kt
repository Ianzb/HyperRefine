package cn.ianzb.hyperrefine.hook.systemserver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerFreeformPolicyTest {

    @Test
    fun relaxedStackLimitCoercesSmallValuesToSix() {
        assertEquals(6, FreeformPolicy.relaxedStackLimit(-10))
        assertEquals(6, FreeformPolicy.relaxedStackLimit(0))
        assertEquals(6, FreeformPolicy.relaxedStackLimit(4))
        assertEquals(6, FreeformPolicy.relaxedStackLimit(5))
        assertEquals(6, FreeformPolicy.relaxedStackLimit(6))
        assertEquals(FreeformPolicy.DEFAULT_RELAXED_STACK, 6)
    }

    @Test
    fun relaxedStackLimitNeverReturnsReference256AndHardCapsAtEight() {
        assertEquals(7, FreeformPolicy.relaxedStackLimit(7))
        assertEquals(8, FreeformPolicy.relaxedStackLimit(8))
        assertEquals(8, FreeformPolicy.relaxedStackLimit(256))
        assertEquals(8, FreeformPolicy.relaxedStackLimit(Int.MAX_VALUE))
        assertEquals(8, FreeformPolicy.relaxedStackLimit(2, targetCap = 256))
        val lowTarget = FreeformPolicy.relaxedStackLimit(-5, targetCap = 0)
        assertTrue(lowTarget in 1..FreeformPolicy.MAX_SAFE_STACK)
    }

    @Test
    fun originalLaunchOptionsMustBeClonedBeforeReplacement() {
        assertTrue(FreeformJumpPolicy.canApplyOptions(hasOriginalOptions = false, cloned = false))
        assertTrue(FreeformJumpPolicy.canApplyOptions(hasOriginalOptions = true, cloned = true))
        assertTrue(!FreeformJumpPolicy.canApplyOptions(hasOriginalOptions = true, cloned = false))
    }
}
