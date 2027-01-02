package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapsuleBarKeysTest {

    @Test fun allKeysAreUniquePrefixedAndExcludeEnabled() {
        assertEquals(51, CapsuleBarKeys.ALL.size)
        assertEquals(CapsuleBarKeys.ALL.size, CapsuleBarKeys.ALL.toSet().size)
        assertFalse(CapsuleBarKeys.ENABLED in CapsuleBarKeys.ALL)
        assertEquals(CapsuleBarKeys.PREFIX + "enabled", CapsuleBarKeys.ENABLED)
        assertTrue(CapsuleBarKeys.ALL.all { it.startsWith(CapsuleBarKeys.PREFIX) })
        assertEquals(
            (CapsuleBarKeys.ALL + CapsuleBarKeys.ENABLED).size,
            (CapsuleBarKeys.ALL + CapsuleBarKeys.ENABLED).toSet().size,
        )
    }

    @Test fun actionValuesAndLabelsStayInSync() {
        assertEquals(17, CapsuleBarKeys.ACTION_VALUES.size)
        assertEquals(17, CapsuleBarKeys.ACTION_LABELS.size)
        assertEquals(CapsuleBarKeys.ACTION_VALUES.size, CapsuleBarKeys.ACTION_VALUES.toSet().size)
        assertTrue(CapsuleBarKeys.ACTION_LABELS.all { it.isNotBlank() })
        assertTrue(CapsuleBarKeys.ACTION_LABELS.all { it in CapsuleBarKeys.ACTION_LABELS.toSet() })
        assertEquals(CapsuleBarKeys.ACTION_NONE, CapsuleBarKeys.ACTION_VALUES.first())
        assertEquals(CapsuleBarKeys.ACTION_QS_TILE, CapsuleBarKeys.ACTION_VALUES.last())
        assertTrue(CapsuleBarKeys.isValidAction(CapsuleBarKeys.ACTION_SCREENSHOT))
        assertFalse(CapsuleBarKeys.isValidAction("reboot"))
        assertFalse(CapsuleBarKeys.isValidAction(""))
    }

    @Test fun actionOfFallsBackOnlyForInvalidValues() {
        assertEquals(CapsuleBarKeys.ACTION_WIFI, CapsuleBarKeys.actionOf("wifi", "power_save"))
        assertEquals("power_save", CapsuleBarKeys.actionOf("unknown", "power_save"))
        assertEquals("power_save", CapsuleBarKeys.actionOf(null, "power_save"))
        assertEquals("power_save", CapsuleBarKeys.actionOf("", "power_save"))
        assertEquals(CapsuleBarKeys.ACTION_QS_TILE, CapsuleBarKeys.actionOf("qs_tile", "none"))
    }

    @Test fun enumFallbacksMatchDefaults() {
        assertEquals(CapsuleBarKeys.ACTION_NONE, CapsuleBarKeys.DEFAULT_TAP_ACTION)
        assertEquals(CapsuleBarKeys.ACTION_NONE, CapsuleBarKeys.DEFAULT_LONG_PRESS_ACTION)
        assertEquals(0, CapsuleBarKeys.DEFAULT_INNER_GAP)
        assertEquals(CapsuleBarKeys.STYLE_RING, CapsuleBarKeys.styleOf("ring"))
        assertEquals(CapsuleBarKeys.DEFAULT_STYLE, CapsuleBarKeys.styleOf("pill"))
        assertEquals(CapsuleBarKeys.DEFAULT_STYLE, CapsuleBarKeys.styleOf(null))
        assertEquals(CapsuleBarKeys.CELL_DISPLAY_GEN, CapsuleBarKeys.cellDisplayOf("gen"))
        assertEquals(CapsuleBarKeys.DEFAULT_CELL_DISPLAY, CapsuleBarKeys.cellDisplayOf("bars"))
        assertEquals(CapsuleBarKeys.COLOR_MODE_OFF, CapsuleBarKeys.colorModeOf("off"))
        assertEquals(CapsuleBarKeys.DEFAULT_COLOR_MODE, CapsuleBarKeys.colorModeOf("dynamic"))
        assertEquals(CapsuleBarKeys.COLOR_MODE_VALUES.size, CapsuleBarKeys.COLOR_MODE_VALUES.toSet().size)
    }

    @Test fun innerGapRenderOffsetMatchesPreviousMinusTwoBaseline() {
        assertEquals(CapsuleBarKeys.INNER_GAP_RENDER_OFFSET_DP, CapsuleBarKeys.effectiveInnerGapDp(0))
        assertEquals(-2, CapsuleBarKeys.effectiveInnerGapDp(0))
        assertEquals(-4, CapsuleBarKeys.effectiveInnerGapDp(-2))
        assertEquals(-14, CapsuleBarKeys.effectiveInnerGapDp(-12))
        assertEquals(6, CapsuleBarKeys.effectiveInnerGapDp(8))
        assertEquals(6, CapsuleBarKeys.effectiveInnerGapDp(100))
    }

    @Test fun clampsKeepValuesInsideDeclaredRanges() {
        assertEquals(CapsuleBarKeys.MIN_SCALE, CapsuleBarKeys.clampScale(-1))
        assertEquals(CapsuleBarKeys.MAX_SCALE, CapsuleBarKeys.clampScale(1000))
        assertEquals(120, CapsuleBarKeys.clampScale(120))

        assertEquals(CapsuleBarKeys.MIN_OFFSET_X, CapsuleBarKeys.clampOffsetX(-100))
        assertEquals(CapsuleBarKeys.MAX_OFFSET_X, CapsuleBarKeys.clampOffsetX(100))
        assertEquals(-7, CapsuleBarKeys.clampOffsetX(-7))

        assertEquals(CapsuleBarKeys.MIN_OFFSET_Y, CapsuleBarKeys.clampOffsetY(-100))
        assertEquals(CapsuleBarKeys.MAX_OFFSET_Y, CapsuleBarKeys.clampOffsetY(100))
        assertEquals(6, CapsuleBarKeys.clampOffsetY(6))

        assertEquals(CapsuleBarKeys.MIN_INNER_GAP, CapsuleBarKeys.clampInnerGap(-100))
        assertEquals(CapsuleBarKeys.MAX_INNER_GAP, CapsuleBarKeys.clampInnerGap(100))
        assertTrue(CapsuleBarKeys.MIN_INNER_GAP <= -12)
        assertEquals(-11, CapsuleBarKeys.clampInnerGap(-11))
        assertEquals(3, CapsuleBarKeys.clampInnerGap(3))

        assertEquals(CapsuleBarKeys.MIN_LEFT_ICON_OFFSET, CapsuleBarKeys.clampLeftIconOffset(-100))
        assertEquals(CapsuleBarKeys.MAX_LEFT_ICON_OFFSET, CapsuleBarKeys.clampLeftIconOffset(100))
        assertEquals(0, CapsuleBarKeys.clampLeftIconOffset(CapsuleBarKeys.DEFAULT_LEFT_ICON_OFFSET))
        assertEquals(-4, CapsuleBarKeys.clampLeftIconOffset(-4))
        assertEquals(5, CapsuleBarKeys.clampLeftIconOffset(5))
        assertEquals(-2, CapsuleBarKeys.effectiveLeftIconOffsetDp(0))
        assertEquals(-8, CapsuleBarKeys.effectiveLeftIconOffsetDp(-100))
        assertEquals(4, CapsuleBarKeys.effectiveLeftIconOffsetDp(100))

        assertEquals(CapsuleBarKeys.MIN_FILL_ALPHA, CapsuleBarKeys.clampFillAlpha(-1))
        assertEquals(CapsuleBarKeys.MAX_FILL_ALPHA, CapsuleBarKeys.clampFillAlpha(101))
        assertEquals(42, CapsuleBarKeys.clampFillAlpha(42))

        assertEquals(CapsuleBarKeys.MIN_LOW_BATT_THRESHOLD, CapsuleBarKeys.clampThreshold(-1))
        assertEquals(CapsuleBarKeys.MAX_LOW_BATT_THRESHOLD, CapsuleBarKeys.clampThreshold(51))
        assertEquals(25, CapsuleBarKeys.clampThreshold(25))
    }
    @Test fun newEnumsAndClampsCoverUpstreamOptions() {
        assertEquals(
            listOf("monet", "pixel_monet", "custom", "off"),
            CapsuleBarKeys.COLOR_MODE_VALUES,
        )
        assertEquals(listOf("open", "round"), CapsuleBarKeys.RING_SHAPE_VALUES)
        assertEquals(listOf("top", "left", "right"), CapsuleBarKeys.RING_BOLT_POS_VALUES)
        assertEquals(listOf("left", "right"), CapsuleBarKeys.RING_OUTER_SIDE_VALUES)
        assertEquals(13, CapsuleBarKeys.SLOT_VALUES.size)
        assertEquals(CapsuleBarKeys.SLOT_VALUES.size, CapsuleBarKeys.SLOT_LABELS.size)
        assertEquals(5, CapsuleBarKeys.RING_OUTER_INFO_VALUES.size)
        assertEquals(CapsuleBarKeys.RING_SHAPE_OPEN, CapsuleBarKeys.ringShapeOf("invalid"))
        assertEquals(CapsuleBarKeys.RING_SHAPE_ROUND, CapsuleBarKeys.ringShapeOf("round"))
        assertEquals(CapsuleBarKeys.RING_BOLT_LEFT, CapsuleBarKeys.ringBoltPosOf("left"))
        assertEquals(CapsuleBarKeys.RING_OUTER_INFO_TEMP, CapsuleBarKeys.ringOuterInfoOf("temp"))
        assertEquals(CapsuleBarKeys.RING_OUTER_SIDE_RIGHT, CapsuleBarKeys.ringOuterSideOf("right"))

        assertEquals(CapsuleBarKeys.MIN_CONTENT_SCALE, CapsuleBarKeys.clampContentScale(1))
        assertEquals(CapsuleBarKeys.MAX_CONTENT_SCALE, CapsuleBarKeys.clampContentScale(999))
        assertEquals(105, CapsuleBarKeys.clampContentScale(105))
        assertEquals(400, CapsuleBarKeys.clampFontWeight(100))
        assertEquals(900, CapsuleBarKeys.clampFontWeight(1200))
        assertEquals(700, CapsuleBarKeys.clampFontWeight(731))
        assertEquals(800, CapsuleBarKeys.clampFontWeight(750))
        assertEquals(2, CapsuleBarKeys.clampMaxItems(0))
        assertEquals(8, CapsuleBarKeys.clampMaxItems(99))
    }

    @Test fun capsuleItemsParseDeduplicatesTruncatesAndFallsBack() {
        assertEquals(listOf("net", "battery"), CapsuleBarKeys.parseCapsuleItems(null, 5))
        assertEquals(listOf("bluetooth", "net"), CapsuleBarKeys.parseCapsuleItems("bluetooth", 5))
        assertEquals(listOf("battery", "net"), CapsuleBarKeys.parseCapsuleItems("battery,net", 5))
        assertEquals(
            listOf("nfc", "alarm"),
            CapsuleBarKeys.parseCapsuleItems("nfc,alarm,nfc,bluetooth", 2),
        )
        assertEquals("nfc,alarm", CapsuleBarKeys.joinCapsuleItems(listOf("nfc", "alarm")))
        assertEquals(CapsuleBarKeys.DEFAULT_CAPSULE_ITEMS, CapsuleBarKeys.joinCapsuleItems(emptyList()))
        assertTrue(CapsuleBarKeys.isValidSlot("net_speed"))
        assertFalse(CapsuleBarKeys.isValidSlot("unknown"))
        assertEquals("上下行网速", CapsuleBarKeys.slotLabel("net_speed"))
    }

}
