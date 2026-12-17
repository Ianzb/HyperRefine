package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CapsuleColorUtilsTest {

    @Test fun parseAcceptsSixOrEightDigitHexWithOptionalHash() {
        assertEquals(0xFF60A5FA.toInt(), CapsuleColorUtils.parse("#60A5FA"))
        assertEquals(0xFF60A5FA.toInt(), CapsuleColorUtils.parse("60A5FA"))
        assertEquals(0xFF60A5FA.toInt(), CapsuleColorUtils.parse("  #60a5fa  "))
        assertEquals(0x8055AAFF.toInt(), CapsuleColorUtils.parse("#8055AAFF"))
        assertEquals(0x8055AAFF.toInt(), CapsuleColorUtils.parse("8055AAFF"))
        assertEquals(0xFF000000.toInt(), CapsuleColorUtils.parse("#000000"))
        assertEquals(0x00000000, CapsuleColorUtils.parse("#00000000"))
    }

    @Test fun parseRejectsMalformedInput() {
        assertNull(CapsuleColorUtils.parse(null))
        assertNull(CapsuleColorUtils.parse(""))
        assertNull(CapsuleColorUtils.parse("#"))
        assertNull(CapsuleColorUtils.parse("#12345"))
        assertNull(CapsuleColorUtils.parse("#1234567"))
        assertNull(CapsuleColorUtils.parse("#123456789"))
        assertNull(CapsuleColorUtils.parse("#GGGGGG"))
        assertNull(CapsuleColorUtils.parse("#12345G"))
        assertNull(CapsuleColorUtils.parse("##123456"))
        assertNull(CapsuleColorUtils.parse("abc"))
        assertFalse(CapsuleColorUtils.isValid("xyz"))
    }

    @Test fun formatAndNormalizeRoundTrip() {
        val opaque = 0xFF60A5FA.toInt()
        val translucent = 0x8055AAFF.toInt()
        assertEquals("#60A5FA", CapsuleColorUtils.format(opaque))
        assertEquals("#8055AAFF", CapsuleColorUtils.format(translucent))
        assertEquals("#00000000", CapsuleColorUtils.format(0))
        assertEquals(opaque, CapsuleColorUtils.parse(CapsuleColorUtils.format(opaque)))
        assertEquals(translucent, CapsuleColorUtils.parse(CapsuleColorUtils.format(translucent)))
        assertEquals("#60A5FA", CapsuleColorUtils.normalize(" 60a5fa "))
        assertEquals("#8055AAFF", CapsuleColorUtils.normalize("#8055aaff"))
        assertNull(CapsuleColorUtils.normalize("bogus"))
        assertTrue(CapsuleColorUtils.isValid("#60A5FA"))
    }

    @Test fun channelAccessorsAndArgbClamp() {
        val color = 0x80445566.toInt()
        assertEquals(0x80, CapsuleColorUtils.alpha(color))
        assertEquals(0x44, CapsuleColorUtils.red(color))
        assertEquals(0x55, CapsuleColorUtils.green(color))
        assertEquals(0x66, CapsuleColorUtils.blue(color))

        assertEquals(0x00FF0080, CapsuleColorUtils.argb(-20, 300, -1, 128))
        assertEquals(0xFF00FFFF.toInt(), CapsuleColorUtils.argb(300, -5, 255, 1000))
        assertEquals(color, CapsuleColorUtils.argb(0x80, 0x44, 0x55, 0x66))
        assertEquals(0x33445566, CapsuleColorUtils.withAlpha(color, 0x33))
        assertEquals(0x00445566, CapsuleColorUtils.withAlpha(color, -5))
        assertEquals(0xFF445566.toInt(), CapsuleColorUtils.withAlpha(color, 999))
    }

    @Test fun adjustAlphaScalesAndClamps() {
        val color = 0x80445566.toInt()
        assertEquals(CapsuleColorUtils.withAlpha(color, 0x40), CapsuleColorUtils.adjustAlpha(color, 0.5f))
        assertEquals(CapsuleColorUtils.withAlpha(color, 0), CapsuleColorUtils.adjustAlpha(color, 0f))
        assertEquals(CapsuleColorUtils.withAlpha(color, 0x80), CapsuleColorUtils.adjustAlpha(color, 2f))
        assertEquals(CapsuleColorUtils.withAlpha(color, 0), CapsuleColorUtils.adjustAlpha(color, -3f))
        assertEquals(
            CapsuleColorUtils.withAlpha(color, 0x80),
            CapsuleColorUtils.adjustAlpha(0xFF445566.toInt(), 0.5f),
        )
    }

    @Test fun isDarkUsesRelativeLumaThreshold() {
        assertTrue(CapsuleColorUtils.isDark(0xFF000000.toInt()))
        assertTrue(CapsuleColorUtils.isDark(0xFFFF0000.toInt()))
        assertTrue(CapsuleColorUtils.isDark(0xFF0000FF.toInt()))
        assertTrue(CapsuleColorUtils.isDark(0xFF7F7F7F.toInt()))
        assertFalse(CapsuleColorUtils.isDark(0xFFFFFFFF.toInt()))
        assertFalse(CapsuleColorUtils.isDark(0xFF00FF00.toInt()))
        assertFalse(CapsuleColorUtils.isDark(0xFF808080.toInt()))
        assertFalse(CapsuleColorUtils.isDark(0xFF60A5FA.toInt()))
    }

    @Test fun presetsAreDistinctAndParseable() {
        val presets = CapsuleColorUtils.presets()
        assertEquals(10, presets.size)
        assertEquals(presets.size, presets.toSet().size)
        assertTrue(presets.all { CapsuleColorUtils.parse(it) != null })
        assertTrue(presets.all { it == CapsuleColorUtils.normalize(it) })
        assertEquals("#60A5FA", presets.first())
    }
}
