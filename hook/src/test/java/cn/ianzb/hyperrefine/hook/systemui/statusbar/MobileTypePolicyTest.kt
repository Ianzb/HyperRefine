package cn.ianzb.hyperrefine.hook.systemui.statusbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MobileTypePolicyTest {

    @Test
    fun gaSuffixDetectionIsCaseInsensitiveAndNeedsTwoChars() {
        assertTrue(MobileTypePolicy.isGaText("5GA"))
        assertTrue(MobileTypePolicy.isGaText("5ga"))
        assertTrue(MobileTypePolicy.isGaText("4GA"))
        assertFalse(MobileTypePolicy.isGaText("5G"))
        assertFalse(MobileTypePolicy.isGaText("GA"))
        assertFalse(MobileTypePolicy.isGaText("A"))
        assertFalse(MobileTypePolicy.isGaText(""))
        assertFalse(MobileTypePolicy.isGaText("5GA+"))
    }

    @Test
    fun splitSubscriptSeparatesOnlyTrailingA() {
        assertEquals("5G" to "A", MobileTypePolicy.splitSubscript("5GA"))
        assertEquals("5g" to "a", MobileTypePolicy.splitSubscript("5ga"))
        assertNull(MobileTypePolicy.splitSubscript("5G"))
        assertNull(MobileTypePolicy.splitSubscript(""))
    }

    @Test
    fun effectiveStyleHonorsOverridesAndClamps() {
        val off = StatusBarIconComponentConfig(fontSizeEnabled = false, fontSize = 18f)
        assertEquals(13.5f, MobileTypePolicy.effectiveFontSize(off))
        assertEquals(
            18f,
            MobileTypePolicy.effectiveFontSize(
                StatusBarIconComponentConfig(fontSizeEnabled = true, fontSize = 18f),
            ),
        )
        assertEquals(
            MobileTypePolicy.MAX_FONT_SIZE,
            MobileTypePolicy.effectiveFontSize(
                StatusBarIconComponentConfig(fontSizeEnabled = true, fontSize = 99f),
            ),
        )
        assertEquals(
            MobileTypePolicy.MIN_FONT_SIZE,
            MobileTypePolicy.effectiveFontSize(
                StatusBarIconComponentConfig(fontSizeEnabled = true, fontSize = 1f),
            ),
        )
        assertEquals(
            MobileTypePolicy.DEFAULT_FONT_SIZE,
            MobileTypePolicy.effectiveFontSize(
                StatusBarIconComponentConfig(fontSizeEnabled = true, fontSize = 0f),
            ),
        )

        assertEquals(400, MobileTypePolicy.effectiveFontWeight(StatusBarIconComponentConfig()))
        assertEquals(
            600,
            MobileTypePolicy.effectiveFontWeight(
                StatusBarIconComponentConfig(fontWeightEnabled = true, fontWeight = 600),
            ),
        )
        assertEquals(
            400,
            MobileTypePolicy.effectiveFontWeight(
                StatusBarIconComponentConfig(fontWeightEnabled = true, fontWeight = 1000),
            ),
        )
    }

    @Test
    fun subscriptAndGaMarginClampToSupportedRanges() {
        val config = StatusBarIconComponentConfig(
            subscriptSize = 99f,
            subscriptDrop = -3f,
            gaRightMargin = 99f,
        )
        assertEquals(MobileTypePolicy.MAX_SUBSCRIPT_SIZE, MobileTypePolicy.effectiveSubscriptSize(config))
        assertEquals(MobileTypePolicy.MIN_SUBSCRIPT_DROP, MobileTypePolicy.effectiveSubscriptDrop(config))
        assertEquals(MobileTypePolicy.MAX_GA_RIGHT_MARGIN, MobileTypePolicy.effectiveGaRightMargin(config))
        val defaults = StatusBarIconComponentConfig()
        assertEquals(11f, MobileTypePolicy.effectiveSubscriptSize(defaults))
        assertEquals(3.5f, MobileTypePolicy.effectiveSubscriptDrop(defaults))
        assertEquals(0f, MobileTypePolicy.effectiveGaRightMargin(defaults))
    }
}
