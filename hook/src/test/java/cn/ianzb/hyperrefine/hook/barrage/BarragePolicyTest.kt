package cn.ianzb.hyperrefine.hook.barrage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BarragePolicyTest {

    @Test
    fun removesAllNewlineVariants() {
        assertEquals("abcde", BarragePolicy.normalizeNewlines("a\r\nb\rc\nd\n\re"))
        assertEquals("标题: 正文", BarragePolicy.normalizeNewlines("标题: 正文"))
    }

    @Test
    fun oemClipAppendsEllipsisPastLimit() {
        assertEquals("abcdef", BarragePolicy.oemClip("abcdef", 6))
        assertEquals("abcdef", BarragePolicy.oemClip("abcdef", 7))
        assertEquals("abcde...", BarragePolicy.oemClip("abcdef", 5))
    }

    @Test
    fun selectedClipDoesNotSplitSurrogatePair() {
        val emoji = "\uD83D\uDE00"
        val value = emoji.repeat(7)
        val clipped = BarragePolicy.selectedClip(value, 13)
        assertEquals(emoji.repeat(6) + "...", clipped)
        assertEquals(emoji.repeat(5) + "...", BarragePolicy.selectedClip(value, 10))
        assertEquals(value, BarragePolicy.selectedClip(value, 14))
    }

    @Test
    fun notificationExpectedUsesOrientationLimits() {
        val longBody = "1234567890".repeat(6)
        assertEquals("t: 12345678...", BarragePolicy.notificationExpected("t", longBody, 1))
        val landscape = BarragePolicy.notificationExpected("t", longBody, 2)
        assertEquals(31 + 3, landscape.length)
        assertTrue(landscape.endsWith("..."))
        assertEquals("ab: cd", BarragePolicy.notificationExpected("ab", "c\r\nd", 1))
    }

    @Test
    fun customLengthUsesSentinelAndBounds() {
        assertTrue(BarragePolicy.isCustomLengthEnabled(12))
        assertTrue(BarragePolicy.isCustomLengthEnabled(108))
        assertTrue(BarragePolicy.isCustomLengthEnabled(40))
        assertFalse(BarragePolicy.isCustomLengthEnabled(36))
        assertFalse(BarragePolicy.isCustomLengthEnabled(11))
        assertFalse(BarragePolicy.isCustomLengthEnabled(109))
    }
}
