package cn.ianzb.hyperrefine.hook.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthWatchFaceTrialPolicyTest {

    @Test
    fun timestampIsShiftedByOneHundredYears() {
        val now = 1_800_000_000_000L
        assertEquals(
            (now + HealthWatchFaceTrialPolicy.TRIAL_OFFSET_MS).toDouble(),
            HealthWatchFaceTrialPolicy.resolveTimestamp(now),
            0.0,
        )
        assertEquals(3_153_600_000_000L, HealthWatchFaceTrialPolicy.TRIAL_OFFSET_MS)
    }

    @Test
    fun methodSignatureMustMatchExpectedShape() {
        assertTrue(
            HealthWatchFaceTrialPolicy.isSupportedMethod(
                isStatic = false,
                returnTypeIsVoid = true,
                firstParameterIsString = true,
                secondParameterIsPromise = true,
                parameterCount = 2,
            )
        )
        assertFalse(
            HealthWatchFaceTrialPolicy.isSupportedMethod(
                isStatic = true,
                returnTypeIsVoid = true,
                firstParameterIsString = true,
                secondParameterIsPromise = true,
                parameterCount = 2,
            )
        )
        assertFalse(
            HealthWatchFaceTrialPolicy.isSupportedMethod(
                isStatic = false,
                returnTypeIsVoid = false,
                firstParameterIsString = true,
                secondParameterIsPromise = true,
                parameterCount = 2,
            )
        )
        assertFalse(
            HealthWatchFaceTrialPolicy.isSupportedMethod(
                isStatic = false,
                returnTypeIsVoid = true,
                firstParameterIsString = true,
                secondParameterIsPromise = false,
                parameterCount = 3,
            )
        )
    }
}
