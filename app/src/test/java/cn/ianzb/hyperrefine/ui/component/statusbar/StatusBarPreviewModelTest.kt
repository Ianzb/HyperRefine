package cn.ianzb.hyperrefine.ui.component.statusbar

import androidx.compose.ui.graphics.toArgb
import cn.ianzb.hyperrefine.hook.device.DeviceType
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconComponent
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconComponentConfig
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconCondition
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconDisplayPolicy
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconGroup
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconLogic
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconMode
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusBarPreviewModelTest {

    private val wifi = StatusBarIconRegistry.byId(StatusBarIconRegistry.WIFI)!!
    private val clock = StatusBarIconRegistry.byId(StatusBarIconRegistry.CLOCK)!!
    private val operator = StatusBarIconRegistry.byId(StatusBarIconRegistry.OPERATOR)!!
    private val networkSpeed = StatusBarIconRegistry.byId(StatusBarIconRegistry.NETWORK_SPEED)!!
    private val mobileType = StatusBarIconRegistry.byId(StatusBarIconRegistry.MOBILE_TYPE)!!
    private val padClock = StatusBarIconRegistry.byId(StatusBarIconRegistry.PAD_CLOCK)!!
    private val privacy = StatusBarIconRegistry.byId(StatusBarIconRegistry.PRIVACY)!!

    private val rightOther = StatusBarIconComponent(
        id = "cast",
        slot = "cast",
        side = StatusBarIconSide.RIGHT,
        group = StatusBarIconGroup.SYSTEM_STATUS,
        reorderable = true,
    )

    @Test
    fun hiddenAndControlCenterOnlyModesAreNotShownInStatusBarPreview() {
        assertFalse(isStatusBarPreviewVisible(wifi, StatusBarIconComponentConfig(display = "hidden")))
        assertFalse(
            isStatusBarPreviewVisible(wifi, StatusBarIconComponentConfig(display = "cc_only_show")),
        )
        assertFalse(
            isStatusBarPreviewVisible(wifi, StatusBarIconComponentConfig(mode = StatusBarIconMode.HIDDEN)),
        )
        assertTrue(isStatusBarPreviewVisible(wifi, StatusBarIconComponentConfig(display = "system")))
        assertTrue(isStatusBarPreviewVisible(wifi, StatusBarIconComponentConfig(display = "always")))
        assertTrue(
            isStatusBarPreviewVisible(wifi, StatusBarIconComponentConfig(display = "cc_only_hide")),
        )
        assertTrue(
            isStatusBarPreviewVisible(
                rightOther,
                StatusBarIconComponentConfig(
                    logic = StatusBarIconLogic.CUSTOM,
                    condition = StatusBarIconCondition.CONNECTED,
                ),
            ),
        )
    }

    @Test
    fun leftComponentsNormalizeControlCenterOnlyDisplayToStatusBarVisible() {
        assertTrue(
            isStatusBarPreviewVisible(clock, StatusBarIconComponentConfig(display = "cc_only_show")),
        )
        assertTrue(
            isStatusBarPreviewVisible(clock, StatusBarIconComponentConfig(display = "cc_only_hide")),
        )
    }

    @Test
    fun operatorPreviewStaysHiddenUnderSystemDefaultAndShowsOnlyWhenExplicit() {
        assertFalse(isStatusBarPreviewVisible(operator, StatusBarIconComponentConfig()))
        assertFalse(
            isStatusBarPreviewVisible(operator, StatusBarIconComponentConfig(display = "system")),
        )
        assertFalse(
            isStatusBarPreviewVisible(
                operator,
                StatusBarIconComponentConfig(mode = StatusBarIconMode.SYSTEM),
            ),
        )
        assertFalse(
            isStatusBarPreviewVisible(operator, StatusBarIconComponentConfig(display = "hidden")),
        )
        assertTrue(
            isStatusBarPreviewVisible(operator, StatusBarIconComponentConfig(display = "always")),
        )
        assertTrue(
            isStatusBarPreviewVisible(
                operator,
                StatusBarIconComponentConfig(mode = StatusBarIconMode.ALWAYS),
            ),
        )
        val connected = StatusBarIconComponentConfig(
            logic = StatusBarIconLogic.CUSTOM,
            condition = StatusBarIconCondition.CONNECTED,
        )
        assertTrue(
            isStatusBarPreviewVisible(
                operator,
                connected,
                StatusBarPreviewConditions(connected = true),
            ),
        )
        assertFalse(
            isStatusBarPreviewVisible(
                operator,
                connected,
                StatusBarPreviewConditions(connected = false),
            ),
        )
    }

    @Test
    fun mobileTypePreviewRequiresStandaloneAndRespectsDisplay() {
        assertFalse(isStatusBarPreviewVisible(mobileType, StatusBarIconComponentConfig()))
        assertFalse(
            isStatusBarPreviewVisible(
                mobileType,
                StatusBarIconComponentConfig(standalone = false, display = "always"),
            ),
        )
        assertTrue(
            isStatusBarPreviewVisible(
                mobileType,
                StatusBarIconComponentConfig(standalone = true, display = "system"),
            ),
        )
        assertTrue(
            isStatusBarPreviewVisible(
                mobileType,
                StatusBarIconComponentConfig(standalone = true, display = "cc_only_hide"),
            ),
        )
        assertFalse(
            isStatusBarPreviewVisible(
                mobileType,
                StatusBarIconComponentConfig(standalone = true, display = "hidden"),
            ),
        )
        assertFalse(
            isStatusBarPreviewVisible(
                mobileType,
                StatusBarIconComponentConfig(standalone = true, display = "cc_only_show"),
            ),
        )
    }

    @Test
    fun padClockPreviewRequiresTabletOrFoldDevice() {
        val always = StatusBarIconComponentConfig(display = "always")
        assertFalse(
            isStatusBarPreviewVisible(
                padClock,
                StatusBarIconComponentConfig(),
                environment = StatusBarPreviewEnvironment(DeviceType.PHONE),
            ),
        )
        assertFalse(
            isStatusBarPreviewVisible(
                padClock,
                always,
                environment = StatusBarPreviewEnvironment(DeviceType.PHONE),
            ),
        )
        assertTrue(
            isStatusBarPreviewVisible(
                padClock,
                StatusBarIconComponentConfig(display = "system"),
                environment = StatusBarPreviewEnvironment(DeviceType.PAD),
            ),
        )
        assertTrue(
            isStatusBarPreviewVisible(
                padClock,
                always,
                environment = StatusBarPreviewEnvironment(DeviceType.FOLD),
            ),
        )
    }

    @Test
    fun networkSpeedPreviewRequiresNativeSystemToggle() {
        val enabled = StatusBarPreviewEnvironment(DeviceType.PHONE, networkSpeedEnabled = true)
        val disabled = StatusBarPreviewEnvironment(DeviceType.PHONE, networkSpeedEnabled = false)
        listOf(
            StatusBarIconComponentConfig(),
            StatusBarIconComponentConfig(display = "always"),
            StatusBarIconComponentConfig(display = "cc_only_hide"),
            StatusBarIconComponentConfig(
                logic = StatusBarIconLogic.CUSTOM,
                condition = StatusBarIconCondition.TRAFFIC,
            ),
        ).forEach { config ->
            assertFalse(isStatusBarPreviewVisible(networkSpeed, config, environment = disabled))
            assertTrue(isStatusBarPreviewVisible(networkSpeed, config, environment = enabled))
        }
        assertFalse(
            isStatusBarPreviewVisible(
                networkSpeed,
                StatusBarIconComponentConfig(display = "hidden"),
                environment = enabled,
            ),
        )
    }

    @Test
    fun privacyPreviewStaysHiddenByDefaultAndFollowsSimulatedUseState() {
        assertFalse(isStatusBarPreviewVisible(privacy, StatusBarIconComponentConfig()))
        assertFalse(
            isStatusBarPreviewVisible(privacy, StatusBarIconComponentConfig(display = "system")),
        )
        assertTrue(
            isStatusBarPreviewVisible(
                privacy,
                StatusBarIconComponentConfig(display = "system"),
                StatusBarPreviewConditions(privacyActive = true),
            ),
        )
        assertTrue(
            isStatusBarPreviewVisible(privacy, StatusBarIconComponentConfig(display = "always")),
        )
        assertTrue(
            isStatusBarPreviewVisible(privacy, StatusBarIconComponentConfig(display = "cc_only_hide")),
        )
        assertFalse(
            isStatusBarPreviewVisible(
                privacy,
                StatusBarIconComponentConfig(display = "system"),
                StatusBarPreviewConditions(privacyActive = false),
            ),
        )
        assertFalse(
            isStatusBarPreviewVisible(privacy, StatusBarIconComponentConfig(display = "hidden")),
        )
    }

    @Test
    fun nativeBlockedComponentsFollowDefaultVisibilityInPreview() {
        listOf(
            StatusBarIconRegistry.MUTE,
            StatusBarIconRegistry.MICPHONE,
            StatusBarIconRegistry.HEADSET,
            StatusBarIconRegistry.MIKEY,
            StatusBarIconRegistry.PRIVACY_MODE,
            StatusBarIconRegistry.GPS,
            StatusBarIconRegistry.MISSED_CALL,
            StatusBarIconRegistry.CAST,
            StatusBarIconRegistry.BLUETOOTH_BATTERY,
            StatusBarIconRegistry.ETHERNET,
            StatusBarIconRegistry.NFC,
            StatusBarIconRegistry.TTY,
            StatusBarIconRegistry.STEALTH,
            StatusBarIconRegistry.SECOND_SPACE,
        ).forEach { id ->
            val component = StatusBarIconRegistry.byId(id)!!
            assertFalse(
                "$id system",
                isStatusBarPreviewVisible(component, StatusBarIconComponentConfig(display = "system")),
            )
            assertFalse(
                "$id cc_only_hide",
                isStatusBarPreviewVisible(
                    component,
                    StatusBarIconComponentConfig(display = "cc_only_hide"),
                ),
            )
            assertTrue(
                "$id always",
                isStatusBarPreviewVisible(component, StatusBarIconComponentConfig(display = "always")),
            )
            val connected = StatusBarIconComponentConfig(
                logic = StatusBarIconLogic.CUSTOM,
                condition = StatusBarIconCondition.CONNECTED,
            )
            assertTrue("$id condition", isStatusBarPreviewVisible(component, connected))
            assertFalse(
                "$id condition off",
                isStatusBarPreviewVisible(
                    component,
                    connected,
                    StatusBarPreviewConditions(connected = false),
                ),
            )
        }
        assertTrue(isStatusBarPreviewVisible(wifi, StatusBarIconComponentConfig()))
    }

    @Test
    fun clockPreviewUsesSampleFallbacksAndCustomPattern() {
        assertEquals("12:30", clockPreviewText(StatusBarIconRegistry.CLOCK, false, "HH:mm:ss"))
        assertEquals("10/24", clockPreviewText(StatusBarIconRegistry.PAD_CLOCK, false, "HH:mm:ss"))
        assertEquals("12:30", clockPreviewText(StatusBarIconRegistry.CLOCK, true, ""))
        assertEquals("12:30", clockPreviewText(StatusBarIconRegistry.CLOCK, true, "   "))
        assertEquals("12:30:45", clockPreviewText(StatusBarIconRegistry.CLOCK, true, "HH:mm:ss"))
        assertEquals("10/24 12:30", clockPreviewText(StatusBarIconRegistry.PAD_CLOCK, true, "MM/dd HH:mm"))
        assertEquals("12:30", clockPreviewText(StatusBarIconRegistry.CLOCK, true, "'"))
    }

    @Test
    fun previewTextSizeHonorsSingleLineDefaultAndManualOverrides() {
        assertEquals(7f, statusBarPreviewTextSize(StatusBarIconRegistry.NETWORK_SPEED, StatusBarIconComponentConfig()))
        assertEquals(
            14f,
            statusBarPreviewTextSize(
                StatusBarIconRegistry.NETWORK_SPEED,
                StatusBarIconComponentConfig(speedStyle = "single_line"),
            ),
        )
        assertEquals(
            10f,
            statusBarPreviewTextSize(
                StatusBarIconRegistry.NETWORK_SPEED,
                StatusBarIconComponentConfig(
                    speedStyle = "single_line",
                    fontSizeEnabled = true,
                    speedFontSize = 10f,
                    fontSize = 20f,
                ),
            ),
        )
        assertEquals(
            14f,
            statusBarPreviewTextSize(
                StatusBarIconRegistry.CLOCK,
                StatusBarIconComponentConfig(fontSizeEnabled = false, fontSize = 22f),
            ),
        )
        assertEquals(
            18f,
            statusBarPreviewTextSize(
                StatusBarIconRegistry.CLOCK,
                StatusBarIconComponentConfig(fontSizeEnabled = true, fontSize = 18f),
            ),
        )
        assertEquals(
            13.5f,
            statusBarPreviewTextSize(
                StatusBarIconRegistry.MOBILE_TYPE,
                StatusBarIconComponentConfig(),
            ),
        )
        assertEquals(
            16.5f,
            statusBarPreviewTextSize(
                StatusBarIconRegistry.MOBILE_TYPE,
                StatusBarIconComponentConfig(fontSizeEnabled = true, fontSize = 16.5f),
            ),
        )
    }

    @Test
    fun networkSpeedPreviewFollowsStyleUnitAndArrowOptions() {
        assertEquals(
            listOf("1.23 MB/s"),
            networkSpeedPreviewLines(StatusBarIconComponentConfig()),
        )
        assertEquals(
            listOf("1.23MB/s"),
            networkSpeedPreviewLines(StatusBarIconComponentConfig(speedStyle = "single_line")),
        )
        assertEquals(
            listOf("1.23"),
            networkSpeedPreviewLines(
                StatusBarIconComponentConfig(speedStyle = "single_line", speedUnitStyle = "none"),
            ),
        )
        assertEquals(
            listOf("1.23M"),
            networkSpeedPreviewLines(
                StatusBarIconComponentConfig(speedStyle = "single_line", speedUnitStyle = "k"),
            ),
        )
        assertEquals(
            listOf("1.23Mb/s"),
            networkSpeedPreviewLines(
                StatusBarIconComponentConfig(speedStyle = "single_line", speedUnitStyle = "kbit_s"),
            ),
        )
        assertEquals(
            listOf("1.23"),
            networkSpeedPreviewLines(StatusBarIconComponentConfig(speedStyle = "number_only")),
        )
        assertEquals(
            listOf("↑\u2009856 KB/s", "↓\u20091.23 MB/s"),
            networkSpeedPreviewLines(
                StatusBarIconComponentConfig(speedStyle = "dual_line", speedDualUploadFirst = true),
            ),
        )
        assertEquals(
            listOf("↓\u20091.23 MB/s", "↑\u2009856 KB/s"),
            networkSpeedPreviewLines(
                StatusBarIconComponentConfig(speedStyle = "dual_line", speedDualUploadFirst = false),
            ),
        )
        assertEquals(
            listOf("1.23 MB/s\u2009▼", "856 KB/s\u2009▲"),
            networkSpeedPreviewLines(
                StatusBarIconComponentConfig(
                    speedStyle = "dual_line",
                    speedDualUploadFirst = false,
                    speedDualArrowStyle = "triangle",
                    speedDualArrowPosition = "right",
                ),
            ),
        )
        assertEquals(
            listOf("856 KB/s", "1.23 MB/s"),
            networkSpeedPreviewLines(
                StatusBarIconComponentConfig(
                    speedStyle = "dual_line",
                    speedDualUploadFirst = true,
                    speedDualArrowStyle = "none",
                ),
            ),
        )
        assertEquals(
            listOf("0.00 KB/s"),
            networkSpeedPreviewLines(StatusBarIconComponentConfig(), active = false),
        )
        assertEquals(
            listOf("0.00KB/s"),
            networkSpeedPreviewLines(
                StatusBarIconComponentConfig(speedStyle = "single_line"),
                active = false,
            ),
        )
        assertEquals(
            listOf("0"),
            networkSpeedPreviewLines(
                StatusBarIconComponentConfig(speedStyle = "number_only"),
                active = false,
            ),
        )
        assertEquals(
            listOf("↑\u20090.00 KB/s", "↓\u20090.00 KB/s"),
            networkSpeedPreviewLines(
                StatusBarIconComponentConfig(speedStyle = "dual_line"),
                active = false,
            ),
        )
    }

    @Test
    fun previewMetricsFollowNativePhoneAndTabletTiers() {
        val cutout = StatusBarPreviewCutout(
            shapes = listOf(
                StatusBarPreviewCutoutShape(
                    leftFraction = 0.46f,
                    widthFraction = 0.08f,
                    topDp = 0f,
                    heightDp = 14f,
                ),
            ),
        )
        val phone = statusBarPreviewMetrics(320, DeviceType.PHONE, cutout)
        assertEquals(24f, phone.barHeightDp, 0f)
        assertEquals(13f, phone.iconSizeDp, 0f)
        assertEquals(4f, phone.horizontalPaddingDp, 0f)
        assertEquals(4f, phone.endPaddingDp, 0f)
        assertEquals(0f, phone.groupSpacingDp, 0f)
        assertSame(cutout, phone.cutout)
        assertEquals(null, statusBarPreviewMetrics(320, DeviceType.PHONE).cutout)

        val tablet = statusBarPreviewMetrics(600, DeviceType.PAD)
        assertEquals(24f, tablet.barHeightDp, 0f)
        assertEquals(13f, tablet.iconSizeDp, 0f)
        assertEquals(6f, tablet.horizontalPaddingDp, 0f)
        assertEquals(8f, tablet.endPaddingDp, 0f)
        assertEquals(0f, tablet.groupSpacingDp, 0f)
        assertEquals(null, tablet.cutout)
        assertEquals(tablet, statusBarPreviewMetrics(1499, DeviceType.PAD))

        val foldOuter = statusBarPreviewMetrics(400, DeviceType.FOLD)
        assertEquals(6f, foldOuter.horizontalPaddingDp, 0f)
        assertEquals(8f, foldOuter.endPaddingDp, 0f)

        val largeTablet = statusBarPreviewMetrics(1500, DeviceType.PAD)
        assertEquals(36f, largeTablet.barHeightDp, 0f)
        assertEquals(22.5f, largeTablet.iconSizeDp, 0f)
        assertEquals(6f, largeTablet.horizontalPaddingDp, 0f)
        assertEquals(6f, largeTablet.endPaddingDp, 0f)
        assertEquals(largeTablet, statusBarPreviewMetrics(1899, DeviceType.PAD))

        val extraLargeTablet = statusBarPreviewMetrics(1900, DeviceType.PAD)
        assertEquals(48f, extraLargeTablet.barHeightDp, 0f)
        assertEquals(30f, extraLargeTablet.iconSizeDp, 0f)
        assertEquals(8f, extraLargeTablet.horizontalPaddingDp, 0f)
        assertEquals(8f, extraLargeTablet.endPaddingDp, 0f)
        assertEquals(extraLargeTablet, statusBarPreviewMetrics(2560, DeviceType.PAD))
    }

    @Test
    fun previewCutoutMirrorsActualPositionSizeAndIgnoresNonTopAreas() {
        val centered = statusBarPreviewCutout(
            windowWidthPx = 1260,
            windowHeightPx = 2800,
            rects = listOf(StatusBarPreviewCutoutRect(585, 0, 675, 44)),
            density = 3f,
        )!!
        assertEquals(1, centered.shapes.size)
        val centeredShape = centered.shapes.single()
        assertEquals(585f / 1260f, centeredShape.leftFraction, 0.0001f)
        assertEquals(90f / 1260f, centeredShape.widthFraction, 0.0001f)
        assertEquals(0f, centeredShape.topDp, 0f)
        assertEquals(44f / 3f, centeredShape.heightDp, 0.0001f)

        val offCenter = statusBarPreviewCutout(
            windowWidthPx = 1000,
            windowHeightPx = 2400,
            rects = listOf(
                StatusBarPreviewCutoutRect(180, 0, 300, 72),
                StatusBarPreviewCutoutRect(500, 2300, 760, 2400),
            ),
            density = 2f,
        )!!
        assertEquals(1, offCenter.shapes.size)
        val offCenterShape = offCenter.shapes.single()
        assertEquals(0.18f, offCenterShape.leftFraction, 0.0001f)
        assertEquals(0.12f, offCenterShape.widthFraction, 0.0001f)
        assertEquals(36f, offCenterShape.heightDp, 0.0001f)

        val clamped = statusBarPreviewCutout(
            windowWidthPx = 1000,
            windowHeightPx = 2000,
            rects = listOf(
                StatusBarPreviewCutoutRect(-40, 0, 200, 60),
                StatusBarPreviewCutoutRect(820, 0, 1200, 60),
            ),
            density = 2f,
        )!!
        assertEquals(2, clamped.shapes.size)
        assertEquals(0f, clamped.shapes[0].leftFraction, 0f)
        assertEquals(0.2f, clamped.shapes[0].widthFraction, 0.0001f)
        assertEquals(0.82f, clamped.shapes[1].leftFraction, 0.0001f)
        assertEquals(0.18f, clamped.shapes[1].widthFraction, 0.0001f)

        val multiple = statusBarPreviewCutout(
            windowWidthPx = 1000,
            windowHeightPx = 2000,
            rects = listOf(
                StatusBarPreviewCutoutRect(700, 0, 800, 40),
                StatusBarPreviewCutoutRect(200, 0, 300, 50),
            ),
            density = 2f,
        )!!
        assertEquals(2, multiple.shapes.size)
        assertEquals(0.2f, multiple.shapes[0].leftFraction, 0.0001f)
        assertEquals(0.1f, multiple.shapes[0].widthFraction, 0.0001f)
        assertEquals(25f, multiple.shapes[0].heightDp, 0.0001f)
        assertEquals(0.7f, multiple.shapes[1].leftFraction, 0.0001f)
        assertEquals(0.1f, multiple.shapes[1].widthFraction, 0.0001f)
        assertEquals(20f, multiple.shapes[1].heightDp, 0.0001f)

        assertEquals(
            null,
            statusBarPreviewCutout(
                1000,
                2000,
                listOf(StatusBarPreviewCutoutRect(0, 900, 80, 1100)),
                2f,
            ),
        )
        assertEquals(
            null,
            statusBarPreviewCutout(1000, 2000, listOf(StatusBarPreviewCutoutRect(4, 0, 4, 40)), 2f),
        )
        assertEquals(null, statusBarPreviewCutout(0, 2000, listOf(), 2f))
        assertEquals(null, statusBarPreviewCutout(1000, 2000, listOf(), 2f))
    }

    @Test
    fun previewCutoutScaleAndFreeSpansKeepAspectRatioAndIndependentGaps() {
        val scale = statusBarPreviewCutoutScale(720f, 1080)!!
        assertEquals(720f / 1080f, scale.x, 0.0001f)
        assertEquals(scale.x, scale.y, 0f)
        assertEquals(null, statusBarPreviewCutoutScale(0f, 1080))
        assertEquals(null, statusBarPreviewCutoutScale(720f, 0))

        assertEquals(
            listOf(StatusBarPreviewCutoutSpan(0f, 1f)),
            statusBarPreviewCutoutFreeSpans(null),
        )
        val twoCutouts = StatusBarPreviewCutout(
            shapes = listOf(
                StatusBarPreviewCutoutShape(0.25f, 0.125f, 0f, 12f),
                StatusBarPreviewCutoutShape(0.75f, 0.125f, 0f, 12f),
            ),
        )
        assertEquals(
            listOf(
                StatusBarPreviewCutoutSpan(0f, 0.25f),
                StatusBarPreviewCutoutSpan(0.375f, 0.75f),
                StatusBarPreviewCutoutSpan(0.875f, 1f),
            ),
            statusBarPreviewCutoutFreeSpans(twoCutouts),
        )
        val overlappingAndSeparate = StatusBarPreviewCutout(
            shapes = listOf(
                StatusBarPreviewCutoutShape(0.25f, 0.25f, 0f, 12f),
                StatusBarPreviewCutoutShape(0.4375f, 0.125f, 0f, 12f),
                StatusBarPreviewCutoutShape(0.75f, 0.125f, 0f, 12f),
            ),
        )
        assertEquals(
            listOf(
                StatusBarPreviewCutoutSpan(0f, 0.25f),
                StatusBarPreviewCutoutSpan(0.5625f, 0.75f),
                StatusBarPreviewCutoutSpan(0.875f, 1f),
            ),
            statusBarPreviewCutoutFreeSpans(overlappingAndSeparate),
        )
        val edgeCutouts = StatusBarPreviewCutout(
            shapes = listOf(
                StatusBarPreviewCutoutShape(0f, 0.125f, 0f, 12f),
                StatusBarPreviewCutoutShape(0.875f, 0.125f, 0f, 12f),
            ),
        )
        assertEquals(
            listOf(StatusBarPreviewCutoutSpan(0.125f, 0.875f)),
            statusBarPreviewCutoutFreeSpans(edgeCutouts),
        )
    }

    @Test
    fun previewItemsUseSeparateCutoutGapsInsteadOfMergedInterval() {
        val spans = statusBarPreviewCutoutFreeSpans(
            StatusBarPreviewCutout(
                shapes = listOf(
                    StatusBarPreviewCutoutShape(0.25f, 0.125f, 0f, 10f),
                    StatusBarPreviewCutoutShape(0.625f, 0.125f, 0f, 10f),
                ),
            ),
        )
        val positions = statusBarPreviewItemPositions(
            itemWidths = listOf(100f, 100f, 100f, 100f),
            spans = spans,
            containerWidthPx = 1000f,
            startPaddingPx = 10f,
            spacingPx = 8f,
        )
        assertEquals(4, positions.size)
        assertEquals(10f, positions[0]!!, 0.0001f)
        assertEquals(118f, positions[1]!!, 0.0001f)
        assertEquals(375f, positions[2]!!, 0.0001f)
        assertEquals(483f, positions[3]!!, 0.0001f)

        val overflow = statusBarPreviewItemPositions(
            itemWidths = listOf(100f, 600f, 50f),
            spans = spans,
            containerWidthPx = 1000f,
            startPaddingPx = 10f,
            spacingPx = 8f,
        )
        assertEquals(10f, overflow[0]!!, 0.0001f)
        assertEquals(null, overflow[1])
        assertEquals(null, overflow[2])

        val singleSpan = statusBarPreviewCutoutFreeSpans(
            StatusBarPreviewCutout(
                shapes = listOf(
                    StatusBarPreviewCutoutShape(0f, 0.125f, 0f, 10f),
                    StatusBarPreviewCutoutShape(0.875f, 0.125f, 0f, 10f),
                ),
            ),
        )
        val single = statusBarPreviewItemPositions(
            itemWidths = listOf(100f),
            spans = singleSpan,
            containerWidthPx = 1000f,
            startPaddingPx = 10f,
            spacingPx = 0f,
        )
        assertEquals(135f, single.single()!!, 0.0001f)
    }

    @Test
    fun previewThemePaletteAndIconTintFollowLightAndDark() {
        val light = statusBarPreviewColors(false)
        val dark = statusBarPreviewColors(true)
        assertFalse(light.isDark)
        assertTrue(dark.isDark)
        assertNotEquals(light.content, dark.content)
        assertNotEquals(light.backgroundStart, dark.backgroundStart)
        assertNotEquals(light.backgroundMiddle, dark.backgroundMiddle)
        assertNotEquals(light.highlight, dark.highlight)

        val lightContent = light.content.toArgb()
        val darkContent = dark.content.toArgb()
        val glyph = 0xFF393939.toInt()
        val tile = 0xFFE6E6E6.toInt()
        val colored = 0xFF28D244.toInt()
        val white = 0xFFFFFFFF.toInt()

        val lightGlyph = tintStatusBarPreviewPixel(glyph, lightContent, light.tileAlpha)
        val darkGlyph = tintStatusBarPreviewPixel(glyph, darkContent, dark.tileAlpha)
        assertEquals(255, (lightGlyph ushr 24) and 0xFF)
        assertEquals(255, (darkGlyph ushr 24) and 0xFF)
        assertEquals(lightContent and 0xFFFFFF, lightGlyph and 0xFFFFFF)
        assertEquals(darkContent and 0xFFFFFF, darkGlyph and 0xFFFFFF)
        assertNotEquals(lightGlyph, darkGlyph)

        val lightTile = tintStatusBarPreviewPixel(tile, lightContent, light.tileAlpha)
        val darkTile = tintStatusBarPreviewPixel(tile, darkContent, dark.tileAlpha)
        assertTrue(((lightTile ushr 24) and 0xFF) in 1 until 255)
        assertTrue(((darkTile ushr 24) and 0xFF) in 1 until 255)
        assertEquals(lightContent and 0xFFFFFF, lightTile and 0xFFFFFF)
        assertEquals(darkContent and 0xFFFFFF, darkTile and 0xFFFFFF)

        assertEquals(colored, tintStatusBarPreviewPixel(colored, lightContent, light.tileAlpha))
        assertEquals(white, tintStatusBarPreviewPixel(white, darkContent, dark.tileAlpha))
        assertEquals(0, tintStatusBarPreviewPixel(0, lightContent, light.tileAlpha))
    }

    @Test
    fun previewInsetsMirrorGapAndGaMarginClamping() {
        assertEquals(
            StatusBarPreviewInsets(0f, 0f, 0f),
            statusBarPreviewInsets(StatusBarIconComponentConfig()),
        )
        assertEquals(
            StatusBarPreviewInsets(8f, 4f, 2f),
            statusBarPreviewInsets(StatusBarIconComponentConfig(gapStart = 8f, gapEnd = 4f)),
        )
        assertEquals(
            StatusBarPreviewInsets(0f, 10f, -8f),
            statusBarPreviewInsets(StatusBarIconComponentConfig(gapStart = -6f, gapEnd = 10f)),
        )
        assertEquals(
            StatusBarPreviewInsets(32f, 0f, 24f),
            statusBarPreviewInsets(StatusBarIconComponentConfig(gapStart = 99f, gapEnd = -99f)),
        )
        assertEquals(
            StatusBarPreviewInsets(0f, 15f, -7.5f),
            statusBarPreviewInsets(
                StatusBarIconComponentConfig(gapStart = 0f, gapEnd = 10f),
                gaRightMargin = 5f,
            ),
        )
        assertEquals(
            StatusBarPreviewInsets(0f, 32f, -16f),
            statusBarPreviewInsets(
                StatusBarIconComponentConfig(gapStart = 0f, gapEnd = 30f),
                gaRightMargin = 5f,
            ),
        )
        assertEquals(
            StatusBarPreviewInsets(0f, 0f, 0f),
            statusBarPreviewInsets(StatusBarIconComponentConfig(gapStart = -10f, gapEnd = -10f)),
        )
    }

    @Test
    fun previewMockStateIsDeterministicAndBatteryDefaultsToDischarging() {
        assertEquals("12:30", STATUS_BAR_PREVIEW_TIME)
        assertEquals("10/24", STATUS_BAR_PREVIEW_DATE)
        assertEquals(0.72f, STATUS_BAR_PREVIEW_BATTERY_LEVEL)
        val defaults = StatusBarPreviewConditions()
        assertFalse(defaults.charging)
        assertTrue(defaults.connected)
        assertTrue(defaults.enabled)
        assertTrue(defaults.dataOn)
        assertTrue(defaults.traffic)
        assertFalse(defaults.privacyActive)
        assertTrue(defaults.hasNotifications)
        assertTrue(defaults.alarmWithin)
        assertTrue(STATUS_BAR_PREVIEW_BATTERY_LEVEL > 0f && STATUS_BAR_PREVIEW_BATTERY_LEVEL < 1f)
    }

    @Test
    fun previewConditionSampleCoversPositiveAndInvertedConditions() {
        val positive = listOf(
            StatusBarIconCondition.NONE,
            StatusBarIconCondition.CONNECTED,
            StatusBarIconCondition.ENABLED,
            StatusBarIconCondition.DATA_ON,
            StatusBarIconCondition.ALARM_WITHIN,
            StatusBarIconCondition.CHARGING,
            StatusBarIconCondition.TRAFFIC,
            StatusBarIconCondition.HAS_NOTIFICATIONS,
        )
        val negative = listOf(
            StatusBarIconCondition.DISCONNECTED,
            StatusBarIconCondition.DISABLED,
            StatusBarIconCondition.DATA_OFF,
            StatusBarIconCondition.NO_ALARM,
            StatusBarIconCondition.NOT_CHARGING,
            StatusBarIconCondition.NO_TRAFFIC,
            StatusBarIconCondition.NO_NOTIFICATIONS,
        )
        assertEquals(StatusBarIconCondition.entries.size, (positive + negative).size)
        val allOn = StatusBarPreviewConditions(
            connected = true,
            enabled = true,
            dataOn = true,
            charging = true,
            traffic = true,
            hasNotifications = true,
            alarmWithin = true,
        )
        val allOff = StatusBarPreviewConditions(
            connected = false,
            enabled = false,
            dataOn = false,
            charging = false,
            traffic = false,
            hasNotifications = false,
            alarmWithin = false,
        )
        positive.forEach { assertTrue(it.value, previewConditionResult(it, allOn)) }
        negative.forEach { assertFalse(it.value, previewConditionResult(it, allOn)) }
        positive.filter { it != StatusBarIconCondition.NONE }.forEach {
            assertFalse(it.value, previewConditionResult(it, allOff))
        }
        negative.forEach { assertTrue(it.value, previewConditionResult(it, allOff)) }
        assertTrue(previewConditionResult(StatusBarIconCondition.NONE, allOff))

        assertTrue(
            isStatusBarPreviewVisible(
                wifi,
                StatusBarIconComponentConfig(
                    logic = StatusBarIconLogic.CUSTOM,
                    condition = StatusBarIconCondition.HAS_NOTIFICATIONS,
                ),
            ),
        )
        assertFalse(
            isStatusBarPreviewVisible(
                wifi,
                StatusBarIconComponentConfig(
                    logic = StatusBarIconLogic.CUSTOM,
                    condition = StatusBarIconCondition.NO_NOTIFICATIONS,
                ),
            ),
        )
    }

    @Test
    fun previewVisibilityFollowsScenarioTogglesAndSlowSpeedHide() {
        fun visible(
            component: StatusBarIconComponent,
            config: StatusBarIconComponentConfig,
            conditions: StatusBarPreviewConditions,
        ): Boolean = isStatusBarPreviewVisible(
            component,
            config,
            conditions,
            StatusBarPreviewEnvironment(DeviceType.PHONE, networkSpeedEnabled = true),
        )

        val connected = StatusBarIconComponentConfig(
            logic = StatusBarIconLogic.CUSTOM,
            condition = StatusBarIconCondition.CONNECTED,
        )
        assertTrue(visible(wifi, connected, StatusBarPreviewConditions()))
        assertFalse(visible(wifi, connected, StatusBarPreviewConditions(connected = false)))
        val disconnected = StatusBarIconComponentConfig(
            logic = StatusBarIconLogic.CUSTOM,
            condition = StatusBarIconCondition.DISCONNECTED,
        )
        assertFalse(visible(wifi, disconnected, StatusBarPreviewConditions(connected = true)))
        assertTrue(visible(wifi, disconnected, StatusBarPreviewConditions(connected = false)))

        val enabled = StatusBarIconComponentConfig(
            logic = StatusBarIconLogic.CUSTOM,
            condition = StatusBarIconCondition.ENABLED,
        )
        assertTrue(visible(wifi, enabled, StatusBarPreviewConditions(enabled = true)))
        assertFalse(visible(wifi, enabled, StatusBarPreviewConditions(enabled = false)))

        val dataOn = StatusBarIconComponentConfig(
            logic = StatusBarIconLogic.CUSTOM,
            condition = StatusBarIconCondition.DATA_ON,
        )
        assertTrue(visible(mobileType, dataOn.copy(standalone = true), StatusBarPreviewConditions(dataOn = true)))
        assertFalse(visible(mobileType, dataOn.copy(standalone = true), StatusBarPreviewConditions(dataOn = false)))

        val alarmComponent = StatusBarIconRegistry.byId(StatusBarIconRegistry.ALARM)!!
        val alarm = StatusBarIconComponentConfig(
            logic = StatusBarIconLogic.CUSTOM,
            condition = StatusBarIconCondition.ALARM_WITHIN,
        )
        assertTrue(visible(alarmComponent, alarm, StatusBarPreviewConditions(alarmWithin = true)))
        assertFalse(visible(alarmComponent, alarm, StatusBarPreviewConditions(alarmWithin = false)))

        val batteryComponent = StatusBarIconRegistry.byId(StatusBarIconRegistry.BATTERY)!!
        val charging = StatusBarIconComponentConfig(
            logic = StatusBarIconLogic.CUSTOM,
            condition = StatusBarIconCondition.CHARGING,
        )
        assertFalse(visible(batteryComponent, charging, StatusBarPreviewConditions(charging = false)))
        assertTrue(visible(batteryComponent, charging, StatusBarPreviewConditions(charging = true)))
        val notCharging = StatusBarIconComponentConfig(
            logic = StatusBarIconLogic.CUSTOM,
            condition = StatusBarIconCondition.NOT_CHARGING,
        )
        assertTrue(visible(batteryComponent, notCharging, StatusBarPreviewConditions(charging = false)))
        assertFalse(visible(batteryComponent, notCharging, StatusBarPreviewConditions(charging = true)))

        val traffic = StatusBarIconComponentConfig(
            logic = StatusBarIconLogic.CUSTOM,
            condition = StatusBarIconCondition.TRAFFIC,
        )
        assertTrue(visible(networkSpeed, traffic, StatusBarPreviewConditions(traffic = true)))
        assertFalse(visible(networkSpeed, traffic, StatusBarPreviewConditions(traffic = false)))
        val slowHide = StatusBarIconComponentConfig(
            display = "system",
            speedSlowHide = true,
            speedSlowThreshold = 10,
        )
        assertTrue(visible(networkSpeed, slowHide, StatusBarPreviewConditions(traffic = true)))
        assertFalse(visible(networkSpeed, slowHide, StatusBarPreviewConditions(traffic = false)))

        val notificationsComponent = StatusBarIconRegistry.byId(StatusBarIconRegistry.NOTIFICATIONS)!!
        val hasNotifications = StatusBarIconComponentConfig(
            logic = StatusBarIconLogic.CUSTOM,
            condition = StatusBarIconCondition.HAS_NOTIFICATIONS,
        )
        assertTrue(visible(notificationsComponent, hasNotifications, StatusBarPreviewConditions(hasNotifications = true)))
        assertFalse(visible(notificationsComponent, hasNotifications, StatusBarPreviewConditions(hasNotifications = false)))
    }

    @Test
    fun previewVisibilityMatchesSharedRuntimePolicyForAllComponents() {
        val environment = StatusBarPreviewEnvironment(DeviceType.PAD, networkSpeedEnabled = true)
        StatusBarIconRegistry.components.forEach { component ->
            StatusBarIconMode.entries.forEach { mode ->
                val config = StatusBarIconComponentConfig(
                    display = mode.value,
                    standalone = true,
                )
                val display = StatusBarIconDisplayPolicy.effectiveDisplay(component, config)
                val nativeDefaultHidden = display == StatusBarIconMode.SYSTEM.value &&
                    (component.id == StatusBarIconRegistry.OPERATOR ||
                        component.id == StatusBarIconRegistry.PRIVACY) ||
                    StatusBarIconDisplayPolicy.isBlockedByNativeDefault(component) &&
                    (display == StatusBarIconMode.SYSTEM.value ||
                        display == StatusBarIconMode.CC_ONLY_HIDE.value)
                val expected = if (nativeDefaultHidden) {
                    false
                } else {
                    !StatusBarIconDisplayPolicy.hiddenFor(
                        display = display,
                        centerHost = false,
                        conditionResult = { condition, _ -> previewConditionResult(condition) },
                    )
                }
                assertEquals(
                    "${component.id} ${mode.value}",
                    expected,
                    isStatusBarPreviewVisible(component, config, environment = environment),
                )
            }
            listOf(
                StatusBarIconCondition.CONNECTED,
                StatusBarIconCondition.DISCONNECTED,
                StatusBarIconCondition.DATA_ON,
                StatusBarIconCondition.DATA_OFF,
                StatusBarIconCondition.CHARGING,
                StatusBarIconCondition.NOT_CHARGING,
            ).forEach { condition ->
                val config = StatusBarIconComponentConfig(
                    logic = StatusBarIconLogic.CUSTOM,
                    condition = condition,
                    standalone = true,
                )
                assertEquals(
                    "${component.id} ${condition.value}",
                    previewConditionResult(condition),
                    isStatusBarPreviewVisible(component, config, environment = environment),
                )
            }
        }
    }
}
