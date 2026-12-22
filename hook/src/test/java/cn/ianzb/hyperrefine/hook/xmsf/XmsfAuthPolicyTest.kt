package cn.ianzb.hyperrefine.hook.xmsf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XmsfAuthPolicyTest {

    @Test
    fun interceptRequiresEnabledSwitchAndErrorArgument() {
        assertTrue(XmsfAuthPolicy.shouldIntercept(enabled = true, hasError = true))
        assertFalse(XmsfAuthPolicy.shouldIntercept(enabled = false, hasError = true))
        assertFalse(XmsfAuthPolicy.shouldIntercept(enabled = true, hasError = false))
        assertFalse(XmsfAuthPolicy.shouldIntercept(enabled = false, hasError = false))
    }

    @Test
    fun successResultShapeMatchesHostFields() {
        assertEquals("result_code", XmsfAuthPolicy.RESULT_CODE)
        assertEquals("result_msg", XmsfAuthPolicy.RESULT_MSG)
        assertEquals("result_auth_params", XmsfAuthPolicy.RESULT_PARAMS)
        assertEquals(0, XmsfAuthPolicy.SUCCESS_CODE)
        assertEquals("Auth is successful", XmsfAuthPolicy.SUCCESS_MESSAGE)
    }
}
