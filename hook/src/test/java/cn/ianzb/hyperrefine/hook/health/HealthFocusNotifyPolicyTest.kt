package cn.ianzb.hyperrefine.hook.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthFocusNotifyPolicyTest {

    @Test
    fun resolveWhitelistResultOnlyOverridesWhenEnabled() {
        assertEquals(true, HealthFocusNotifyPolicy.resolveWhitelistResult(enabled = true))
        assertNull(HealthFocusNotifyPolicy.resolveWhitelistResult(enabled = false))
    }

    @Test
    fun acceptsOnlyStringToBooleanInstanceMethod() {
        assertTrue(
            HealthFocusNotifyPolicy.isSupportedMethod(
                isStatic = false,
                parameterCount = 1,
                firstParameterIsString = true,
                returnsBoolean = true,
            )
        )
        assertFalse(
            HealthFocusNotifyPolicy.isSupportedMethod(
                isStatic = true,
                parameterCount = 1,
                firstParameterIsString = true,
                returnsBoolean = true,
            )
        )
        assertFalse(
            HealthFocusNotifyPolicy.isSupportedMethod(
                isStatic = false,
                parameterCount = 0,
                firstParameterIsString = false,
                returnsBoolean = true,
            )
        )
        assertFalse(
            HealthFocusNotifyPolicy.isSupportedMethod(
                isStatic = false,
                parameterCount = 1,
                firstParameterIsString = false,
                returnsBoolean = true,
            )
        )
        assertFalse(
            HealthFocusNotifyPolicy.isSupportedMethod(
                isStatic = false,
                parameterCount = 1,
                firstParameterIsString = true,
                returnsBoolean = false,
            )
        )
    }
}
