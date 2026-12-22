package cn.ianzb.hyperrefine.hook.mediaeditor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaEditorPolicyTest {

    private val newline = 10.toChar()
    private val tab = 9.toChar()
    private val nul = 0.toChar()

    @Test
    fun sanitizesWhitespaceAndControlCharacters() {
        val brand = "  XIAOMI " + newline + " 14 "
        val model = tab + "MI PHONE" + nul
        assertEquals("XIAOMI 14", MediaEditorPolicy.sanitizeWatermarkPart(brand))
        assertEquals("MI PHONE", MediaEditorPolicy.sanitizeWatermarkPart(model))
        assertEquals(
            "XIAOMI 14 MI PHONE",
            MediaEditorPolicy.buildWatermarkText(brand, model),
        )
    }

    @Test
    fun rejectsNullOrBlankValues() {
        assertNull(MediaEditorPolicy.buildWatermarkText(null, "MI PHONE"))
        assertNull(MediaEditorPolicy.buildWatermarkText("XIAOMI", "   " + newline + tab))
        assertNull(MediaEditorPolicy.buildWatermarkText("", ""))
        assertNull(MediaEditorPolicy.sanitizeWatermarkPart(nul.toString() + 1.toChar()))
    }

    @Test
    fun truncatesEachPartToMaximumLengthByCodePoint() {
        val max = MediaEditorPolicy.MAX_WATERMARK_PART_LENGTH
        val emoji = String(Character.toChars(0x1F600))
        val brand = "A".repeat(max + 8)
        val model = "B".repeat(max - 1) + emoji + "tail"
        assertEquals("A".repeat(max), MediaEditorPolicy.sanitizeWatermarkPart(brand))
        assertEquals("B".repeat(max - 1) + emoji, MediaEditorPolicy.sanitizeWatermarkPart(model))
        val combined = MediaEditorPolicy.buildWatermarkText(brand, model)
        assertEquals("A".repeat(max) + " " + "B".repeat(max - 1) + emoji, combined)
        val codePoints = combined!!.codePointCount(0, combined.length)
        assertEquals(MediaEditorPolicy.MAX_WATERMARK_TEXT_LENGTH, codePoints)
    }

    @Test
    fun subSwitchRequiresMasterAndCharacterSwitch() {
        assertTrue(MediaEditorPolicy.isSubSwitchActive(true, true))
        assertFalse(MediaEditorPolicy.isSubSwitchActive(true, false))
        assertFalse(MediaEditorPolicy.isSubSwitchActive(false, true))
        assertFalse(MediaEditorPolicy.isSubSwitchActive(false, false))
    }

    @Test
    fun matchesOnlyLimitationJsonKeys() {
        assertTrue(MediaEditorPolicy.isWatermarkLimitationKey("limitation"))
        assertTrue(MediaEditorPolicy.isWatermarkLimitationKey("name_length_limitation"))
        assertFalse(MediaEditorPolicy.isWatermarkLimitationKey("system_properties"))
        assertFalse(MediaEditorPolicy.isWatermarkLimitationKey(""))
        assertFalse(MediaEditorPolicy.isWatermarkLimitationKey(null))
    }
}
