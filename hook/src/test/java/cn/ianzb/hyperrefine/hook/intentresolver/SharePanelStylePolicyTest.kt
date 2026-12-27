package cn.ianzb.hyperrefine.hook.intentresolver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharePanelStylePolicyTest {

    @Test
    fun mapsKnownStylesAndFallsBackToOriginal() {
        assertEquals(true, SharePanelStylePolicy.resolveOverride(IntentResolverKeys.STYLE_AOSP))
        assertEquals(false, SharePanelStylePolicy.resolveOverride(IntentResolverKeys.STYLE_MIUI))
        assertNull(SharePanelStylePolicy.resolveOverride(IntentResolverKeys.STYLE_DEFAULT))
        assertNull(SharePanelStylePolicy.resolveOverride(null))
        assertNull(SharePanelStylePolicy.resolveOverride("9"))
    }
}
