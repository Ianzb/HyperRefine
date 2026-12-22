package cn.ianzb.hyperrefine.hook.securityadd

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityAddAdPolicyTest {

    @Test
    fun keysUseExpectedPrefixAndValues() {
        assertEquals("com.miui.securityadd", SecurityAddKeys.TARGET_PACKAGE)
        assertEquals("b3_securityadd_disable_game_ads", SecurityAddKeys.DISABLE_GAME_ADS)
        assertTrue(SecurityAddKeys.DISABLE_GAME_ADS.startsWith("b3_securityadd_"))
    }

    @Test
    fun suppressXunyouDialogFollowsSwitch() {
        assertTrue(SecurityAddAdPolicy.shouldSuppressXunyouNewUserDialog(true))
        assertFalse(SecurityAddAdPolicy.shouldSuppressXunyouNewUserDialog(false))
    }

    @Test
    fun forceInternationalConfigRewritesOnlyInternationalFlag() {
        val original =
            """{"is_international":false,"language":"zh_CN","device":"houji","gpu_enable":false,"vendor":"qcom","screenState":0,"oritation":1}"""
        val rewritten = SecurityAddAdPolicy.forceInternationalConfig(original, enabled = true)
        val config = JSONObject(requireNotNull(rewritten))
        assertTrue(config.getBoolean("is_international"))
        assertEquals("zh_CN", config.getString("language"))
        assertEquals("houji", config.getString("device"))
        assertFalse(config.getBoolean("gpu_enable"))
        assertEquals("qcom", config.getString("vendor"))
        assertTrue(config.getInt("screenState") == 0)
        assertTrue(config.getInt("oritation") == 1)
    }

    @Test
    fun forceInternationalConfigLeavesAlreadyTrueOrDisabledUnchanged() {
        assertNull(
            SecurityAddAdPolicy.forceInternationalConfig(
                """{"is_international":true}""",
                enabled = true,
            )
        )
        assertNull(
            SecurityAddAdPolicy.forceInternationalConfig(
                """{"is_international":false}""",
                enabled = false,
            )
        )
    }

    @Test
    fun forceInternationalConfigFailsClosedOnUnexpectedOrMalformedInput() {
        assertNull(SecurityAddAdPolicy.forceInternationalConfig(null, enabled = true))
        assertNull(SecurityAddAdPolicy.forceInternationalConfig("", enabled = true))
        assertNull(SecurityAddAdPolicy.forceInternationalConfig("   ", enabled = true))
        assertNull(SecurityAddAdPolicy.forceInternationalConfig("not-json", enabled = true))
        assertNull(
            SecurityAddAdPolicy.forceInternationalConfig(
                """{"language":"zh_CN"}""",
                enabled = true,
            )
        )
        assertNull(
            SecurityAddAdPolicy.forceInternationalConfig(
                """{"is_international":"false"}""",
                enabled = true,
            )
        )
        assertNull(
            SecurityAddAdPolicy.forceInternationalConfig(
                """{"is_international":1}""",
                enabled = true,
            )
        )
    }
}
