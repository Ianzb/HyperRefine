package cn.ianzb.hyperrefine.hook.systemui.statusbar

import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusBarIconFormatPolicyTest {

    private val utc = TimeZone.getTimeZone("UTC")
    private val us = Locale.US

    @Test
    fun clockNormalizationFixesLegacyMonthSecondPlaceholders() {
        assertEquals("HH:mm", StatusBarIconFormatPolicy.normalizeClockPattern("HH:MM"))
        assertEquals("HH:mm:ss", StatusBarIconFormatPolicy.normalizeClockPattern("HH:MM:SS"))
        assertEquals("HH:mm:ss", StatusBarIconFormatPolicy.normalizeClockPattern("HH:mm:ss"))
        assertEquals("MM/dd", StatusBarIconFormatPolicy.normalizeClockPattern("MM/dd"))
        assertEquals("yyyy-MM-dd", StatusBarIconFormatPolicy.normalizeClockPattern("yyyy-MM-dd"))
        assertEquals("EEE MMM d", StatusBarIconFormatPolicy.normalizeClockPattern("EEE MMM d"))
        assertEquals("HH时mm分", StatusBarIconFormatPolicy.normalizeClockPattern("HH时MM分"))
    }

    @Test
    fun clockSecondsDetectionCoversBothCaseVariants() {
        assertTrue(StatusBarIconFormatPolicy.clockPatternHasSeconds("HH:mm:ss"))
        assertTrue(StatusBarIconFormatPolicy.clockPatternHasSeconds("HH:MM:SS"))
        assertFalse(StatusBarIconFormatPolicy.clockPatternHasSeconds("HH:mm"))
        assertFalse(StatusBarIconFormatPolicy.clockPatternHasSeconds(null))
    }

    @Test
    fun clockSampleUsesNormalizedPatternAndFallsBackSafely() {
        assertEquals(
            "12:30:45",
            StatusBarIconFormatPolicy.formatClockSample("HH:MM:SS", "fallback", us, utc),
        )
        assertEquals(
            "10/24 12:30",
            StatusBarIconFormatPolicy.formatClockSample("MM/dd HH:mm", "fallback", us, utc),
        )
        assertEquals("fallback", StatusBarIconFormatPolicy.formatClockSample("", "fallback", us, utc))
        assertEquals("fallback", StatusBarIconFormatPolicy.formatClockSample("   ", "fallback", us, utc))
        assertEquals("fallback", StatusBarIconFormatPolicy.formatClockSample("'", "fallback", us, utc))
    }

    @Test
    fun speedUnitsMapStylesAndScales() {
        assertEquals("B/s", StatusBarIconFormatPolicy.speedUnitLabel("kb_s", 0))
        assertEquals("KB/s", StatusBarIconFormatPolicy.speedUnitLabel("kb_s", 1))
        assertEquals("MB/s", StatusBarIconFormatPolicy.speedUnitLabel("kb_s", 2))
        assertEquals("GB/s", StatusBarIconFormatPolicy.speedUnitLabel("kb_s", 3))
        assertEquals("", StatusBarIconFormatPolicy.speedUnitLabel("none", 2))
        assertEquals("M", StatusBarIconFormatPolicy.speedUnitLabel("k", 2))
        assertEquals("MB", StatusBarIconFormatPolicy.speedUnitLabel("kb", 2))
        assertEquals("Mb/s", StatusBarIconFormatPolicy.speedUnitLabel("kbit_s", 2))
        assertEquals(3, StatusBarIconFormatPolicy.speedUnitScale("GB/s"))
        assertEquals(2, StatusBarIconFormatPolicy.speedUnitScale("MB/s"))
        assertEquals(1, StatusBarIconFormatPolicy.speedUnitScale("KB/s"))
        assertEquals(0, StatusBarIconFormatPolicy.speedUnitScale("B/s"))
    }

    @Test
    fun speedFormattingSelectsPrecisionAndScaleDeterministically() {
        assertEquals("0.00 KB/s", StatusBarIconFormatPolicy.formatSpeed(0, "kb_s", " ", us))
        assertEquals("0.50 KB/s", StatusBarIconFormatPolicy.formatSpeed(512, "kb_s", " ", us))
        assertEquals("856 KB/s", StatusBarIconFormatPolicy.formatSpeed(1024L * 856, "kb_s", " ", us))
        assertEquals(
            "1.23 MB/s",
            StatusBarIconFormatPolicy.formatSpeed(1024L * 1024 + 1024L * 236, "kb_s", " ", us),
        )
        assertEquals("1.23M", StatusBarIconFormatPolicy.formatSpeed(1024L * 1024 + 1024L * 236, "k", "", us))
        assertEquals("1.00", StatusBarIconFormatPolicy.formatSpeed(1024L * 1024, "none", " ", us))
    }

    @Test
    fun arrowDecorationRespectsStylePositionAndThinSpace() {
        assertEquals("1.23 MB/s", StatusBarIconFormatPolicy.decorateSpeed("1.23 MB/s", "none", "left", false))
        assertEquals("↓\u20091.23 MB/s", StatusBarIconFormatPolicy.decorateSpeed("1.23 MB/s", "arrow", "left", false))
        assertEquals("↑\u2009856 KB/s", StatusBarIconFormatPolicy.decorateSpeed("856 KB/s", "arrow", "left", true))
        assertEquals("▼\u20091.23 MB/s", StatusBarIconFormatPolicy.decorateSpeed("1.23 MB/s", "triangle", "left", false))
        assertEquals("856 KB/s\u2009▲", StatusBarIconFormatPolicy.decorateSpeed("856 KB/s", "triangle", "right", true))
    }

    @Test
    fun previewLinesCoverEverySpeedStyle() {
        val base = StatusBarIconComponentConfig()
        assertEquals(listOf("1.23 MB/s"), StatusBarIconFormatPolicy.networkSpeedPreviewLines(base))
        assertEquals(
            listOf("↑\u2009856 KB/s", "↓\u20091.23 MB/s"),
            StatusBarIconFormatPolicy.networkSpeedPreviewLines(base.copy(speedStyle = "dual_line")),
        )
        assertEquals(
            listOf("1.23"),
            StatusBarIconFormatPolicy.networkSpeedPreviewLines(
                base.copy(speedStyle = "number_only", speedUnitStyle = "none"),
            ),
        )
        assertEquals(
            listOf("1.23MB/s"),
            StatusBarIconFormatPolicy.networkSpeedPreviewLines(base.copy(speedStyle = "single_line")),
        )
    }
}
