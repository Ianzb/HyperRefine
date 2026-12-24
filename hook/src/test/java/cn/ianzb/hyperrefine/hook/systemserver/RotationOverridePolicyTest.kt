package cn.ianzb.hyperrefine.hook.systemserver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RotationOverridePolicyTest {

    @Test
    fun enabledForcesAllRotationsAllowed() {
        assertTrue(RotationOverridePolicy.shouldOverride(true))
        assertTrue(RotationOverridePolicy.booleanResult(enabled = true, nativeResult = false))
        assertTrue(RotationOverridePolicy.booleanResult(enabled = true, nativeResult = true))
        assertEquals(1, RotationOverridePolicy.intResult(enabled = true, nativeResult = 0))
        assertEquals(1, RotationOverridePolicy.intResult(enabled = true, nativeResult = 1))
    }

    @Test
    fun disabledPreservesNativeResultInBothDirections() {
        assertFalse(RotationOverridePolicy.shouldOverride(false))
        assertFalse(RotationOverridePolicy.booleanResult(enabled = false, nativeResult = false))
        assertTrue(RotationOverridePolicy.booleanResult(enabled = false, nativeResult = true))
        assertEquals(0, RotationOverridePolicy.intResult(enabled = false, nativeResult = 0))
        assertEquals(1, RotationOverridePolicy.intResult(enabled = false, nativeResult = 1))
    }
}
