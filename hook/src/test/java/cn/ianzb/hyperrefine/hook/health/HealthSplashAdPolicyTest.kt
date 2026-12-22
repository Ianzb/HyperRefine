package cn.ianzb.hyperrefine.hook.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthSplashAdPolicyTest {

    @Test
    fun resolveResultOnlyOverridesWhenEnabled() {
        assertEquals(false, HealthSplashAdPolicy.resolveResult(enabled = true))
        assertNull(HealthSplashAdPolicy.resolveResult(enabled = false))
    }

    @Test
    fun acceptsOnlyZeroArgInstanceBooleanMethod() {
        assertTrue(
            HealthSplashAdPolicy.isSupportedMethod(
                isStatic = false,
                parameterCount = 0,
                returnsBoolean = true,
            )
        )
        assertFalse(
            HealthSplashAdPolicy.isSupportedMethod(
                isStatic = true,
                parameterCount = 0,
                returnsBoolean = true,
            )
        )
        assertFalse(
            HealthSplashAdPolicy.isSupportedMethod(
                isStatic = false,
                parameterCount = 1,
                returnsBoolean = true,
            )
        )
        assertFalse(
            HealthSplashAdPolicy.isSupportedMethod(
                isStatic = false,
                parameterCount = 0,
                returnsBoolean = false,
            )
        )
    }
}
