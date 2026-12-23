package cn.ianzb.hyperrefine.hook.misettings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MiSettingsRefreshPolicyTest {

    @Test
    fun categoryMethodSignaturesAndIsAddIndexAreStrict() {
        val legacySig = listOf(java.lang.Boolean.TYPE)
        assertTrue(
            MiSettingsRefreshPolicy.isLegacyBooleanVoidCategoryMethodSig(legacySig, java.lang.Void.TYPE),
        )
        assertFalse(
            MiSettingsRefreshPolicy.isLegacyBooleanVoidCategoryMethodSig(legacySig, java.lang.Boolean.TYPE),
        )
        assertEquals(-1, MiSettingsRefreshPolicy.isAddArgIndexOrMinusOne(legacySig, java.lang.Void.TYPE))

        val currentSig = listOf(Integer.TYPE, String::class.java, java.lang.Boolean.TYPE)
        assertTrue(MiSettingsRefreshPolicy.isCustomFpsCategoryMethodSig(currentSig, java.lang.Void.TYPE))
        assertEquals(2, MiSettingsRefreshPolicy.isAddArgIndexOrMinusOne(currentSig, java.lang.Void.TYPE))

        val wrongBooleanPos = listOf(java.lang.Boolean.TYPE, String::class.java, Integer.TYPE)
        assertFalse(
            MiSettingsRefreshPolicy.isCustomFpsCategoryMethodSig(wrongBooleanPos, java.lang.Void.TYPE),
        )
        assertFalse(
            MiSettingsRefreshPolicy.isCustomFpsCategoryMethodSig(currentSig, Integer.TYPE),
        )
        assertFalse(
            MiSettingsRefreshPolicy.isCustomFpsCategoryMethodSig(null, java.lang.Void.TYPE),
        )
    }

    @Test
    fun smartFpsFeatureQueryMatchesOnlySupportSmartFps() {
        assertTrue(
            MiSettingsRefreshPolicy.isFeatureQueryMethodSig(
                listOf(String::class.java),
                java.lang.Boolean.TYPE,
            ),
        )
        assertFalse(
            MiSettingsRefreshPolicy.isFeatureQueryMethodSig(
                listOf(String::class.java),
                Integer.TYPE,
            ),
        )
        assertFalse(MiSettingsRefreshPolicy.isFeatureQueryMethodSig(emptyList(), java.lang.Boolean.TYPE))

        assertTrue(MiSettingsRefreshPolicy.shouldForceSmartFpsFeature("support_smart_fps"))
        assertTrue(MiSettingsRefreshPolicy.shouldForceSmartFpsFeature(MiSettingsRefreshPolicy.SMART_FPS_FEATURE))
        assertFalse(MiSettingsRefreshPolicy.shouldForceSmartFpsFeature("support_high_refresh_rate"))
        assertFalse(MiSettingsRefreshPolicy.shouldForceSmartFpsFeature("SUPPORT_SMART_FPS"))
        assertFalse(MiSettingsRefreshPolicy.shouldForceSmartFpsFeature(null))
    }
}
