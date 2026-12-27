package cn.ianzb.hyperrefine.hook.systemserver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerFreeformPolicyTest {

    @Test
    fun relaxedStackLimitUnconditionallyAllows255() {
        assertEquals(255, FreeformPolicy.MAX_STACK)
        assertEquals(255, FreeformPolicy.relaxedStackLimit(-10))
        assertEquals(255, FreeformPolicy.relaxedStackLimit(0))
        assertEquals(255, FreeformPolicy.relaxedStackLimit(4))
        assertEquals(255, FreeformPolicy.relaxedStackLimit(6))
        assertEquals(255, FreeformPolicy.relaxedStackLimit(8))
        assertEquals(255, FreeformPolicy.relaxedStackLimit(256))
        assertEquals(255, FreeformPolicy.relaxedStackLimit(Int.MAX_VALUE))
    }

    @Test
    fun originalLaunchOptionsMustBeClonedBeforeReplacement() {
        assertTrue(FreeformJumpPolicy.canApplyOptions(hasOriginalOptions = false, cloned = false))
        assertTrue(FreeformJumpPolicy.canApplyOptions(hasOriginalOptions = true, cloned = true))
        assertTrue(!FreeformJumpPolicy.canApplyOptions(hasOriginalOptions = true, cloned = false))
    }
}
