package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapsuleConfigReaderTest {

    private class MapSource(
        private val booleans: Map<String, Boolean> = emptyMap(),
        private val strings: Map<String, String> = emptyMap(),
        private val ints: Map<String, Int> = emptyMap(),
    ) : CapsulePrefsSource {
        override fun boolean(key: String, default: Boolean): Boolean = booleans[key] ?: default
        override fun string(key: String, default: String): String = strings[key] ?: default
        override fun int(key: String, default: Int): Int = ints[key] ?: default
    }

    @Test fun emptySourceYieldsDefaultConfig() {
        val config = CapsuleConfigReader.read(MapSource())
        assertEquals(CapsuleConfig.DEFAULT, config)
        assertFalse(config.enabled)
        assertEquals("capsule", config.style)
        assertEquals(100, config.scalePercent)
        assertEquals(0, config.offsetXdp)
        assertEquals(0, config.offsetYdp)
        assertEquals(0, config.innerGapDp)
        assertEquals(0, config.leftIconOffsetDp)
        assertEquals("icon", config.cellDisplayMode)
        assertTrue(config.showOnLockscreen)
        assertTrue(config.showOnQsHeader)
        assertEquals("custom", config.colorMode)
        assertEquals(CapsuleColorUtils.parse("#4ADE80"), config.customChargeColor)
        assertEquals(CapsuleColorUtils.parse("#FF897D"), config.customLowBattColor)
        assertEquals(CapsuleColorUtils.parse("#FDD663"), config.customPowerSaveColor)
        assertEquals(CapsuleColorUtils.parse("#4285F4"), config.customVpnColor)
        assertFalse(config.fillEnabled)
        assertEquals(CapsuleColorUtils.parse("#55000000"), config.fillColor)
        assertEquals(30, config.fillAlpha)
        assertEquals("none", config.tapAction)
        assertEquals("", config.tapTileSpec)
        assertEquals("", config.tapTileLabel)
        assertEquals("none", config.longPressAction)
        assertEquals("", config.longPressTileSpec)
        assertEquals("", config.longPressTileLabel)
        assertTrue(config.hapticEnabled)
        assertTrue(config.toastEnabled)
        assertEquals(20, config.lowBattThreshold)
    }

    @Test fun intsAreClampedOnBothEnds() {
        val keys = CapsuleBarKeys
        val high = CapsuleConfigReader.read(
            MapSource(
                ints = mapOf(
                    keys.SCALE to 999,
                    keys.OFFSET_X to 99,
                    keys.OFFSET_Y to 99,
                    keys.INNER_GAP to 99,
                    keys.LEFT_ICON_OFFSET to 99,
                    keys.FILL_ALPHA to 150,
                    keys.LOW_BATT_THRESHOLD to 80,
                )
            )
        )
        assertEquals(keys.MAX_SCALE, high.scalePercent)
        assertEquals(keys.MAX_OFFSET_X, high.offsetXdp)
        assertEquals(keys.MAX_OFFSET_Y, high.offsetYdp)
        assertEquals(keys.MAX_INNER_GAP, high.innerGapDp)
        assertEquals(keys.MAX_LEFT_ICON_OFFSET, high.leftIconOffsetDp)
        assertEquals(keys.MAX_FILL_ALPHA, high.fillAlpha)
        assertEquals(keys.MAX_LOW_BATT_THRESHOLD, high.lowBattThreshold)

        val low = CapsuleConfigReader.read(
            MapSource(
                ints = mapOf(
                    keys.SCALE to -10,
                    keys.OFFSET_X to -99,
                    keys.OFFSET_Y to -99,
                    keys.INNER_GAP to -99,
                    keys.LEFT_ICON_OFFSET to -99,
                    keys.FILL_ALPHA to -10,
                    keys.LOW_BATT_THRESHOLD to -1,
                )
            )
        )
        assertEquals(keys.MIN_SCALE, low.scalePercent)
        assertEquals(keys.MIN_OFFSET_X, low.offsetXdp)
        assertEquals(keys.MIN_OFFSET_Y, low.offsetYdp)
        assertEquals(keys.MIN_INNER_GAP, low.innerGapDp)
        assertEquals(keys.MIN_LEFT_ICON_OFFSET, low.leftIconOffsetDp)
        assertEquals(keys.MIN_FILL_ALPHA, low.fillAlpha)
        assertEquals(keys.MIN_LOW_BATT_THRESHOLD, low.lowBattThreshold)
    }

    @Test fun invalidEnumAndColorValuesFallBackSafely() {
        val keys = CapsuleBarKeys
        val config = CapsuleConfigReader.read(
            MapSource(
                strings = mapOf(
                    keys.STYLE to "blob",
                    keys.CELL_DISPLAY to "bars",
                    keys.COLOR_MODE to "rainbow",
                    keys.TAP_ACTION to "reboot",
                    keys.LONG_PRESS_ACTION to "",
                    keys.CUSTOM_CHARGE_COLOR to "not-a-color",
                    keys.CUSTOM_LOW_BATT_COLOR to "#12345",
                    keys.CUSTOM_POWER_SAVE_COLOR to "#GGGGGG",
                    keys.CUSTOM_VPN_COLOR to " #AbCdEf ",
                    keys.FILL_COLOR to "#123456789",
                )
            )
        )
        assertEquals(keys.DEFAULT_STYLE, config.style)
        assertEquals(keys.DEFAULT_CELL_DISPLAY, config.cellDisplayMode)
        assertEquals(keys.DEFAULT_COLOR_MODE, config.colorMode)
        assertEquals(keys.DEFAULT_TAP_ACTION, config.tapAction)
        assertEquals(keys.DEFAULT_LONG_PRESS_ACTION, config.longPressAction)
        assertEquals(CapsuleColorUtils.parse(keys.DEFAULT_CUSTOM_CHARGE_COLOR), config.customChargeColor)
        assertEquals(CapsuleColorUtils.parse(keys.DEFAULT_CUSTOM_LOW_BATT_COLOR), config.customLowBattColor)
        assertEquals(CapsuleColorUtils.parse(keys.DEFAULT_CUSTOM_POWER_SAVE_COLOR), config.customPowerSaveColor)
        // 带空格的 6 位十六进制（含大小写）可正常解析，不受非法项回退影响。
        assertEquals(CapsuleColorUtils.parse("#ABCDEF"), config.customVpnColor)
        assertEquals(CapsuleColorUtils.parse(keys.DEFAULT_FILL_COLOR), config.fillColor)
    }

    @Test fun customValuesRoundTripThroughSource() {
        val keys = CapsuleBarKeys
        val config = CapsuleConfigReader.read(
            MapSource(
                booleans = mapOf(
                    keys.ENABLED to true,
                    keys.SHOW_LOCKSCREEN to false,
                    keys.SHOW_QS_HEADER to false,
                    keys.FILL_ENABLED to true,
                    keys.HAPTIC_ENABLED to false,
                    keys.TOAST_ENABLED to false,
                ),
                strings = mapOf(
                    keys.STYLE to keys.STYLE_RING,
                    keys.CELL_DISPLAY to keys.CELL_DISPLAY_GEN,
                    keys.COLOR_MODE to keys.COLOR_MODE_MONET,
                    keys.CUSTOM_CHARGE_COLOR to "#112233",
                    keys.CUSTOM_LOW_BATT_COLOR to "#80445566",
                    keys.CUSTOM_POWER_SAVE_COLOR to "#ABCDEF",
                    keys.CUSTOM_VPN_COLOR to "#000000",
                    keys.FILL_COLOR to "#33FF0000",
                    keys.TAP_ACTION to keys.ACTION_QS_TILE,
                    keys.TAP_TILE_SPEC to "custom(com.example/.MyTile)",
                    keys.TAP_TILE_LABEL to "旧版标签",
                    keys.LONG_PRESS_ACTION to keys.ACTION_SCREENSHOT,
                    keys.LONG_PRESS_TILE_SPEC to "wifi",
                    keys.LONG_PRESS_TILE_LABEL to "legacy-long",
                ),
                ints = mapOf(
                    keys.SCALE to 140,
                    keys.OFFSET_X to -10,
                    keys.OFFSET_Y to 7,
                    keys.INNER_GAP to 4,
                    keys.LEFT_ICON_OFFSET to -4,
                    keys.FILL_ALPHA to 55,
                    keys.LOW_BATT_THRESHOLD to 35,
                ),
            )
        )
        assertTrue(config.enabled)
        assertEquals(keys.STYLE_RING, config.style)
        assertEquals(140, config.scalePercent)
        assertEquals(-10, config.offsetXdp)
        assertEquals(7, config.offsetYdp)
        assertEquals(4, config.innerGapDp)
        assertEquals(-4, config.leftIconOffsetDp)
        assertEquals(keys.CELL_DISPLAY_GEN, config.cellDisplayMode)
        assertFalse(config.showOnLockscreen)
        assertFalse(config.showOnQsHeader)
        assertEquals(keys.COLOR_MODE_MONET, config.colorMode)
        assertEquals(0xFF112233.toInt(), config.customChargeColor)
        assertEquals(0x80445566.toInt(), config.customLowBattColor)
        assertEquals(0xFFABCDEF.toInt(), config.customPowerSaveColor)
        assertEquals(0xFF000000.toInt(), config.customVpnColor)
        assertTrue(config.fillEnabled)
        assertEquals(0x33FF0000, config.fillColor)
        assertEquals(55, config.fillAlpha)
        assertEquals(keys.ACTION_QS_TILE, config.tapAction)
        assertEquals("custom(com.example/.MyTile)", config.tapTileSpec)
        assertEquals("旧版标签", config.tapTileLabel)
        assertEquals(keys.ACTION_SCREENSHOT, config.longPressAction)
        assertEquals("wifi", config.longPressTileSpec)
        assertEquals("legacy-long", config.longPressTileLabel)
        assertFalse(config.hapticEnabled)
        assertFalse(config.toastEnabled)
        assertEquals(35, config.lowBattThreshold)
    }

    @Test fun derivedFlagsTrackConfigFields() {
        val defaults = CapsuleConfig.DEFAULT
        assertFalse(defaults.hasAnyGesture)
        assertFalse(defaults.hasTapAction)
        assertFalse(defaults.hasLongPressAction)
        assertFalse(defaults.isRing)
        assertTrue(defaults.isCustomColorMode)
        assertFalse(defaults.isAccentDisabled)
        assertFalse(defaults.isGenText)

        val none = defaults.copy(tapAction = CapsuleBarKeys.ACTION_NONE, longPressAction = CapsuleBarKeys.ACTION_NONE)
        assertFalse(none.hasAnyGesture)
        assertFalse(none.hasTapAction)
        assertFalse(none.hasLongPressAction)
        val onlyLongPress = defaults.copy(tapAction = CapsuleBarKeys.ACTION_NONE, longPressAction = CapsuleBarKeys.ACTION_WIFI)
        assertTrue(onlyLongPress.hasAnyGesture)
        assertFalse(onlyLongPress.hasTapAction)
        assertTrue(onlyLongPress.hasLongPressAction)

        // 未启用胶囊时永远不需要磁贴桥，即使手势配置为快捷磁贴。
        val tileTap = defaults.copy(
            enabled = true,
            tapAction = CapsuleBarKeys.ACTION_QS_TILE,
            longPressAction = CapsuleBarKeys.ACTION_NONE,
        )
        assertTrue(tileTap.needsTileBridge)
        assertTrue(tileTap.needsTilePicker)
        assertTrue(tileTap.hasTapAction)
        assertFalse(tileTap.hasLongPressAction)
        assertFalse(tileTap.copy(enabled = false).needsTileBridge)
        assertFalse(tileTap.copy(enabled = false).needsTilePicker)

        val tileLongPress = defaults.copy(
            enabled = true,
            tapAction = CapsuleBarKeys.ACTION_NONE,
            longPressAction = CapsuleBarKeys.ACTION_QS_TILE,
        )
        assertTrue(tileLongPress.needsTileBridge)
        assertTrue(tileLongPress.needsTilePicker)

        // 默认配置关闭时不需要磁贴桥；启用但两个手势均为无动作时同样不需要。
        assertFalse(defaults.needsTileBridge)
        assertFalse(defaults.needsTilePicker)
        val enabledDefaults = defaults.copy(enabled = true)
        assertFalse(enabledDefaults.needsTileBridge)
        assertFalse(enabledDefaults.needsTilePicker)

        val wifiTap = enabledDefaults.copy(
            tapAction = CapsuleBarKeys.ACTION_WIFI,
            longPressAction = CapsuleBarKeys.ACTION_SCREENSHOT,
        )
        assertTrue(wifiTap.needsTileBridge)
        assertFalse(wifiTap.needsTilePicker)

        val screenshotOnly = enabledDefaults.copy(
            tapAction = CapsuleBarKeys.ACTION_NONE,
            longPressAction = CapsuleBarKeys.ACTION_SCREENSHOT,
        )
        assertFalse(screenshotOnly.needsTileBridge)
        assertFalse(screenshotOnly.needsTilePicker)

        val ringerOnly = enabledDefaults.copy(
            tapAction = CapsuleBarKeys.ACTION_NONE,
            longPressAction = CapsuleBarKeys.ACTION_RINGER_MODE,
        )
        assertFalse(ringerOnly.needsTileBridge)
        assertFalse(ringerOnly.needsTilePicker)

        assertEquals(
            CapsuleConfig.DEFAULT.copy(style = CapsuleBarKeys.STYLE_RING).isRing,
            true,
        )
        assertEquals(
            CapsuleConfig.DEFAULT.copy(colorMode = CapsuleBarKeys.COLOR_MODE_CUSTOM).isCustomColorMode,
            true,
        )
        assertEquals(
            CapsuleConfig.DEFAULT.copy(colorMode = CapsuleBarKeys.COLOR_MODE_OFF).isAccentDisabled,
            true,
        )
        assertEquals(
            CapsuleConfig.DEFAULT.copy(cellDisplayMode = CapsuleBarKeys.CELL_DISPLAY_GEN).isGenText,
            true,
        )
    }

    @Test fun extendedFieldsReadNormalizeAndFallback() {
        val keys = CapsuleBarKeys
        val config = CapsuleConfigReader.read(
            MapSource(
                booleans = mapOf(
                    keys.ENABLED to true,
                    keys.ADAPTIVE_WIDTH to false,
                    keys.CAPSULE_SEPARATOR_DOT to false,
                    keys.RING_CHARGE_LIGHTNING to true,
                    keys.SHOW_WIFI_ICON to false,
                    keys.SHOW_SIGNAL_DOTS to false,
                    keys.SINGLE_DATA_SIM to true,
                    keys.NO_SIM_BOTTOM_BATTERY to true,
                    keys.ANTI_BURN_IN to false,
                    keys.CHARGING_WAVY_PROGRESS to true,
                    keys.DUAL_CELL_BATTERY to true,
                    keys.SHADE_GLIDE_ANIM to true,
                ),
                strings = mapOf(
                    keys.STYLE to keys.STYLE_RING,
                    keys.CAPSULE_ITEMS to "bogus,battery,bluetooth,battery",
                    keys.RING_CENTER_ITEM to "invalid-slot",
                    keys.RING_SHAPE_MODE to keys.RING_SHAPE_ROUND,
                    keys.RING_BOLT_POS to keys.RING_BOLT_LEFT,
                    keys.RING_OUTER_INFO to keys.RING_OUTER_INFO_TEMP,
                    keys.RING_OUTER_SIDE to keys.RING_OUTER_SIDE_RIGHT,
                    keys.COLOR_MODE to keys.COLOR_MODE_PIXEL_MONET,
                    keys.CUSTOM_FAST_CHARGE_COLOR to "#1122AA",
                    keys.DOUBLE_TAP_ACTION to keys.ACTION_LOCATION,
                    keys.DOUBLE_TAP_TILE_SPEC to "custom(com.example/.Double)",
                    keys.DOUBLE_TAP_TILE_LABEL to "legacy-double",
                    keys.LONG_PRESS_ACTION to keys.ACTION_MEDIA_PLAY_PAUSE,
                ),
                ints = mapOf(
                    keys.CONTENT_SCALE_PCT to 999,
                    keys.ICON_SCALE_PCT to 30,
                    keys.FONT_WEIGHT to 745,
                    keys.CAPSULE_MAX_ITEMS to 3,
                ),
            )
        )
        assertTrue(config.enabled)
        assertFalse(config.adaptiveWidth)
        assertFalse(config.capsuleSeparatorDot)
        assertTrue(config.ringChargeLightning)
        assertFalse(config.showWifiIcon)
        assertFalse(config.showSignalDots)
        assertTrue(config.singleDataSim)
        assertTrue(config.noSimBottomBattery)
        assertFalse(config.antiBurnIn)
        assertTrue(config.chargingWavyProgress)
        assertTrue(config.dualCellBattery)
        assertTrue(config.shadeGlideAnim)
        assertEquals(3, config.capsuleMaxItems)
        assertEquals("battery,bluetooth", config.capsuleItems)
        assertEquals(listOf("battery", "bluetooth"), config.visibleCapsuleItems)
        assertEquals(keys.DEFAULT_RING_CENTER_ITEM, config.ringCenterItem)
        assertTrue(config.isRoundRing)
        assertEquals(keys.RING_BOLT_LEFT, config.ringBoltPos)
        assertEquals(keys.RING_OUTER_INFO_TEMP, config.ringOuterInfo)
        assertEquals(keys.RING_OUTER_SIDE_RIGHT, config.ringOuterSide)
        assertTrue(config.hasRingOuterInfo)
        assertTrue(config.isPixelMonetMode)
        assertEquals(0xFF1122AA.toInt(), config.customFastChargeColor)
        assertEquals(keys.MAX_CONTENT_SCALE, config.contentScalePercent)
        assertEquals(keys.MIN_CONTENT_SCALE, config.iconScalePercent)
        assertEquals(700, config.fontWeight)
        assertEquals(keys.ACTION_LOCATION, config.doubleTapAction)
        assertEquals("custom(com.example/.Double)", config.doubleTapTileSpec)
        assertEquals("legacy-double", config.doubleTapTileLabel)
        assertTrue(config.hasDoubleTapAction)
        assertTrue(config.hasAnyGesture)
        assertFalse(config.needsTileBridge)
        assertFalse(config.needsTilePicker)
        assertEquals(keys.ACTION_MEDIA_PLAY_PAUSE, config.longPressAction)
        assertTrue(config.hasLongPressAction)
    }
}
