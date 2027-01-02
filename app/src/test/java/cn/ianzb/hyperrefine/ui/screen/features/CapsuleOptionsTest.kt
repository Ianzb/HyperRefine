package cn.ianzb.hyperrefine.ui.screen.features

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule.CapsuleBarKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule.CapsuleColorUtils
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CapsuleOptionsTest {

    private val specs = capsuleFeatureSpecs()
    private val byKey: Map<String, OptionSpec> = specs.associateBy { it.key }
    private val target = listOf(CapsuleBarKeys.TARGET)

    @Test fun declarationsExposeEntryAndCoverAllHookKeys() {
        assertEquals(50, specs.size)
        assertEquals(specs.size, byKey.size)
        val entry = byKey.getValue(KEY_STATUS_BAR_CAPSULE)
        assertEquals(specs.first(), entry)
        assertEquals(OptionType.ARROW, entry.type)
        assertEquals(R.string.capsule_title, entry.titleRes)
        assertEquals(R.string.capsule_entry_summary, entry.summaryRes)
        assertTrue(entry.targetPackages.isEmpty())
        assertNull(entry.dependsOn)

        val visible = capsuleSpecs(specs)
        assertEquals(49, visible.size)
        assertEquals(CAPSULE_VISIBLE_OPTION_KEYS, visible.map { it.key })
        assertFalse(visible.any { it.key == KEY_STATUS_BAR_CAPSULE })
        assertEquals(CAPSULE_VISIBLE_OPTION_KEYS.size, CAPSULE_VISIBLE_OPTION_KEYS.toSet().size)

        val allKeys = (CAPSULE_VISIBLE_OPTION_KEYS + CAPSULE_HIDDEN_COMPAT_KEYS)
        assertEquals(allKeys.size, allKeys.toSet().size)
        assertEquals((CapsuleBarKeys.ALL + CapsuleBarKeys.ENABLED).toSet(), allKeys.toSet())
        assertEquals(51, CapsuleBarKeys.ALL.size)
        assertEquals(3, CAPSULE_HIDDEN_COMPAT_KEYS.size)
        assertTrue(CAPSULE_HIDDEN_COMPAT_KEYS.all { it in CapsuleBarKeys.ALL })
        CAPSULE_HIDDEN_COMPAT_KEYS.forEach { assertFalse(byKey.containsKey(it)) }
    }

    @Test fun capsuleOptionsRequestSystemUiScopeAndFollowDependencyChain() {
        val master = byKey.getValue(CapsuleBarKeys.ENABLED)
        assertEquals(CapsuleBarKeys.PREFIX + "enabled", CapsuleBarKeys.ENABLED)
        assertEquals(OptionType.SWITCH, master.type)
        assertTrue(master.showStatus)
        assertEquals(CapsuleBarKeys.DEFAULT_ENABLED, master.defaultBoolean)
        assertNull(master.dependsOn)

        for (spec in capsuleSpecs(specs)) {
            assertEquals(spec.key, listOf(CapsuleBarKeys.TARGET), spec.targetPackages)
            if (spec.key == CapsuleBarKeys.ENABLED) continue

            assertNotNull("${spec.key} must declare dependsOn", spec.dependsOn)
            val visited = mutableSetOf(spec.key)
            var depKey: String? = spec.dependsOn
            while (depKey != null && depKey != CapsuleBarKeys.ENABLED) {
                assertTrue("dependency cycle at ${spec.key} -> $depKey", visited.add(depKey))
                val depSpec = byKey[depKey]
                assertNotNull("${spec.key} depends on undeclared $depKey", depSpec)
                depKey = depSpec!!.dependsOn
            }
            assertEquals("${spec.key} must reach master switch", CapsuleBarKeys.ENABLED, depKey)
        }
    }

    @Test fun switchesMatchHookDefaults() {
        val expected = mapOf(
            CapsuleBarKeys.ENABLED to CapsuleBarKeys.DEFAULT_ENABLED,
            CapsuleBarKeys.ADAPTIVE_WIDTH to CapsuleBarKeys.DEFAULT_ADAPTIVE_WIDTH,
            CapsuleBarKeys.CAPSULE_SEPARATOR_DOT to CapsuleBarKeys.DEFAULT_CAPSULE_SEPARATOR_DOT,
            CapsuleBarKeys.SHOW_WIFI_ICON to CapsuleBarKeys.DEFAULT_SHOW_WIFI_ICON,
            CapsuleBarKeys.SHOW_SIGNAL_DOTS to CapsuleBarKeys.DEFAULT_SHOW_SIGNAL_DOTS,
            CapsuleBarKeys.SINGLE_DATA_SIM to CapsuleBarKeys.DEFAULT_SINGLE_DATA_SIM,
            CapsuleBarKeys.NO_SIM_BOTTOM_BATTERY to CapsuleBarKeys.DEFAULT_NO_SIM_BOTTOM_BATTERY,
            CapsuleBarKeys.FILL_ENABLED to CapsuleBarKeys.DEFAULT_FILL_ENABLED,
            CapsuleBarKeys.RING_CHARGE_LIGHTNING to CapsuleBarKeys.DEFAULT_RING_CHARGE_LIGHTNING,
            CapsuleBarKeys.ANTI_BURN_IN to CapsuleBarKeys.DEFAULT_ANTI_BURN_IN,
            CapsuleBarKeys.CHARGING_WAVY_PROGRESS to CapsuleBarKeys.DEFAULT_CHARGING_WAVY_PROGRESS,
            CapsuleBarKeys.DUAL_CELL_BATTERY to CapsuleBarKeys.DEFAULT_DUAL_CELL_BATTERY,
            CapsuleBarKeys.SHADE_GLIDE_ANIM to CapsuleBarKeys.DEFAULT_SHADE_GLIDE_ANIM,
            CapsuleBarKeys.SHOW_LOCKSCREEN to CapsuleBarKeys.DEFAULT_SHOW_LOCKSCREEN,
            CapsuleBarKeys.SHOW_QS_HEADER to CapsuleBarKeys.DEFAULT_SHOW_QS_HEADER,
            CapsuleBarKeys.HAPTIC_ENABLED to CapsuleBarKeys.DEFAULT_HAPTIC_ENABLED,
            CapsuleBarKeys.TOAST_ENABLED to CapsuleBarKeys.DEFAULT_TOAST_ENABLED,
        )
        val actualKeys = capsuleSpecs(specs)
            .filter { it.type == OptionType.SWITCH }
            .map { it.key }
            .toSet()
        assertEquals(expected.keys, actualKeys)
        for ((key, default) in expected) {
            val spec = byKey.getValue(key)
            assertEquals(key, default, spec.defaultBoolean)
            if (key == CapsuleBarKeys.ENABLED) {
                assertNull(spec.dependsOn)
            } else if (key == CapsuleBarKeys.RING_CHARGE_LIGHTNING) {
                assertEquals(CapsuleBarKeys.STYLE, spec.dependsOn)
                assertEquals(setOf(CapsuleBarKeys.STYLE_RING), spec.dependsOnValues)
            } else {
                assertEquals(key, CapsuleBarKeys.ENABLED, spec.dependsOn)
                assertTrue(spec.dependsOnValues.isEmpty())
                assertTrue(spec.dependsOnValue)
            }
        }
        assertFalse(byKey.getValue(CapsuleBarKeys.ENABLED).defaultBoolean)
        assertFalse(byKey.getValue(CapsuleBarKeys.FILL_ENABLED).defaultBoolean)
        assertTrue(byKey.getValue(CapsuleBarKeys.HAPTIC_ENABLED).defaultBoolean)
        assertTrue(byKey.getValue(CapsuleBarKeys.TOAST_ENABLED).defaultBoolean)
    }

    @Test fun slidersMatchHookRangesAndUnits() {
        val expected = linkedMapOf(
            CapsuleBarKeys.SCALE to SliderExpectation(
                CapsuleBarKeys.DEFAULT_SCALE, CapsuleBarKeys.MIN_SCALE, CapsuleBarKeys.MAX_SCALE,
                R.string.capsule_unit_percent, 1f,
            ),
            CapsuleBarKeys.CONTENT_SCALE_PCT to SliderExpectation(
                CapsuleBarKeys.DEFAULT_CONTENT_SCALE_PCT,
                CapsuleBarKeys.MIN_CONTENT_SCALE,
                CapsuleBarKeys.MAX_CONTENT_SCALE,
                R.string.capsule_unit_percent, 1f,
            ),
            CapsuleBarKeys.ICON_SCALE_PCT to SliderExpectation(
                CapsuleBarKeys.DEFAULT_ICON_SCALE_PCT,
                CapsuleBarKeys.MIN_CONTENT_SCALE,
                CapsuleBarKeys.MAX_CONTENT_SCALE,
                R.string.capsule_unit_percent, 1f,
            ),
            CapsuleBarKeys.FONT_WEIGHT to SliderExpectation(
                CapsuleBarKeys.DEFAULT_FONT_WEIGHT,
                CapsuleBarKeys.MIN_FONT_WEIGHT,
                CapsuleBarKeys.MAX_FONT_WEIGHT,
                0, 100f,
            ),
            CapsuleBarKeys.CAPSULE_MAX_ITEMS to SliderExpectation(
                CapsuleBarKeys.DEFAULT_CAPSULE_MAX_ITEMS,
                CapsuleBarKeys.MIN_CAPSULE_ITEMS,
                CapsuleBarKeys.MAX_CAPSULE_MAX_ITEMS,
                0, 1f,
            ),
            CapsuleBarKeys.OFFSET_X to SliderExpectation(
                CapsuleBarKeys.DEFAULT_OFFSET_X, CapsuleBarKeys.MIN_OFFSET_X, CapsuleBarKeys.MAX_OFFSET_X,
                R.string.sb_unit_dp, 1f,
            ),
            CapsuleBarKeys.OFFSET_Y to SliderExpectation(
                CapsuleBarKeys.DEFAULT_OFFSET_Y, CapsuleBarKeys.MIN_OFFSET_Y, CapsuleBarKeys.MAX_OFFSET_Y,
                R.string.sb_unit_dp, 1f,
            ),
            CapsuleBarKeys.INNER_GAP to SliderExpectation(
                CapsuleBarKeys.DEFAULT_INNER_GAP, CapsuleBarKeys.MIN_INNER_GAP, CapsuleBarKeys.MAX_INNER_GAP,
                R.string.sb_unit_dp, 1f,
            ),
            CapsuleBarKeys.LEFT_ICON_OFFSET to SliderExpectation(
                CapsuleBarKeys.DEFAULT_LEFT_ICON_OFFSET,
                CapsuleBarKeys.MIN_LEFT_ICON_OFFSET,
                CapsuleBarKeys.MAX_LEFT_ICON_OFFSET,
                R.string.sb_unit_dp, 1f,
            ),
            CapsuleBarKeys.FILL_ALPHA to SliderExpectation(
                CapsuleBarKeys.DEFAULT_FILL_ALPHA, CapsuleBarKeys.MIN_FILL_ALPHA, CapsuleBarKeys.MAX_FILL_ALPHA,
                R.string.capsule_unit_percent, 1f,
            ),
            CapsuleBarKeys.LOW_BATT_THRESHOLD to SliderExpectation(
                CapsuleBarKeys.DEFAULT_LOW_BATT_THRESHOLD,
                CapsuleBarKeys.MIN_LOW_BATT_THRESHOLD,
                CapsuleBarKeys.MAX_LOW_BATT_THRESHOLD,
                R.string.capsule_unit_percent, 1f,
            ),
        )
        val actualKeys = capsuleSpecs(specs).filter { it.type == OptionType.SLIDER }.map { it.key }.toSet()
        assertEquals(expected.keys, actualKeys)
        for ((key, e) in expected) {
            val spec = byKey.getValue(key)
            assertEquals(key, e.default.toFloat(), spec.defaultFloat, 0f)
            assertEquals(key, e.min.toFloat(), spec.sliderMin, 0f)
            assertEquals(key, e.max.toFloat(), spec.sliderMax, 0f)
            assertEquals(key, e.step, spec.sliderStep, 0f)
            assertEquals(key, 0, spec.sliderDecimals)
            assertEquals(key, e.unit, spec.sliderUnitRes)
            assertEquals(key, spec.titleRes, spec.sliderValueLabelRes)
            assertTrue(key, spec.sliderMin <= spec.defaultFloat && spec.defaultFloat <= spec.sliderMax)
            val expectedDep = if (key == CapsuleBarKeys.FILL_ALPHA) {
                CapsuleBarKeys.FILL_ENABLED
            } else {
                CapsuleBarKeys.ENABLED
            }
            assertEquals(key, expectedDep, spec.dependsOn)
        }
    }

    @Test fun dropdownsMatchHookValueListsAndActionLabelOrder() {
        val actionLabels = listOf(
            R.string.capsule_action_none,
            R.string.capsule_action_mobile_data,
            R.string.capsule_action_power_save,
            R.string.capsule_action_wifi,
            R.string.capsule_action_bluetooth,
            R.string.capsule_action_location,
            R.string.capsule_action_flashlight,
            R.string.capsule_action_auto_rotate,
            R.string.capsule_action_dnd,
            R.string.capsule_action_ringer_mode,
            R.string.capsule_action_airplane,
            R.string.capsule_action_lock_screen,
            R.string.capsule_action_screenshot,
            R.string.capsule_action_media_play_pause,
            R.string.capsule_action_expand_notif,
            R.string.capsule_action_expand_qs,
            R.string.capsule_action_qs_tile,
        )
        assertEquals(CapsuleBarKeys.ACTION_VALUES.size, actionLabels.size)
        assertEquals(actionLabels, ACTION_LABEL_RES)

        val ringOnly = setOf(CapsuleBarKeys.STYLE_RING)
        val outerInfoVisible = setOf(
            CapsuleBarKeys.RING_OUTER_INFO_POWER_TEMP,
            CapsuleBarKeys.RING_OUTER_INFO_BATT_POWER,
            CapsuleBarKeys.RING_OUTER_INFO_POWER,
            CapsuleBarKeys.RING_OUTER_INFO_TEMP,
        )
        val expected = linkedMapOf(
            CapsuleBarKeys.STYLE to DropdownExpectation(
                CapsuleBarKeys.DEFAULT_STYLE,
                CapsuleBarKeys.STYLE_VALUES,
                listOf(R.string.capsule_style_capsule, R.string.capsule_style_ring),
                CapsuleBarKeys.ENABLED, emptySet(),
            ),
            CapsuleBarKeys.CELL_DISPLAY to DropdownExpectation(
                CapsuleBarKeys.DEFAULT_CELL_DISPLAY,
                CapsuleBarKeys.CELL_DISPLAY_VALUES,
                listOf(R.string.capsule_cell_icon, R.string.capsule_cell_gen),
                CapsuleBarKeys.ENABLED, emptySet(),
            ),
            CapsuleBarKeys.COLOR_MODE to DropdownExpectation(
                CapsuleBarKeys.DEFAULT_COLOR_MODE,
                CapsuleBarKeys.COLOR_MODE_VALUES,
                listOf(
                    R.string.capsule_color_mode_monet,
                    R.string.capsule_color_mode_pixel_monet,
                    R.string.capsule_color_mode_custom,
                    R.string.capsule_color_mode_off,
                ),
                CapsuleBarKeys.ENABLED, emptySet(),
            ),
            CapsuleBarKeys.RING_CENTER_ITEM to DropdownExpectation(
                CapsuleBarKeys.DEFAULT_RING_CENTER_ITEM,
                CapsuleBarKeys.SLOT_VALUES + CapsuleBarKeys.SLOT_NONE,
                SLOT_LABEL_RES + R.string.capsule_slot_none,
                CapsuleBarKeys.STYLE, ringOnly,
            ),
            CapsuleBarKeys.RING_SHAPE_MODE to DropdownExpectation(
                CapsuleBarKeys.DEFAULT_RING_SHAPE_MODE,
                CapsuleBarKeys.RING_SHAPE_VALUES,
                listOf(R.string.capsule_ring_shape_open, R.string.capsule_ring_shape_round),
                CapsuleBarKeys.STYLE, ringOnly,
            ),
            CapsuleBarKeys.RING_BOLT_POS to DropdownExpectation(
                CapsuleBarKeys.DEFAULT_RING_BOLT_POS,
                CapsuleBarKeys.RING_BOLT_POS_VALUES,
                listOf(
                    R.string.capsule_ring_bolt_top,
                    R.string.capsule_ring_bolt_left,
                    R.string.capsule_ring_bolt_right,
                ),
                CapsuleBarKeys.STYLE, ringOnly,
            ),
            CapsuleBarKeys.RING_OUTER_INFO to DropdownExpectation(
                CapsuleBarKeys.DEFAULT_RING_OUTER_INFO,
                CapsuleBarKeys.RING_OUTER_INFO_VALUES,
                listOf(
                    R.string.capsule_ring_outer_info_none,
                    R.string.capsule_ring_outer_info_power_temp,
                    R.string.capsule_ring_outer_info_batt_power,
                    R.string.capsule_ring_outer_info_power,
                    R.string.capsule_ring_outer_info_temp,
                ),
                CapsuleBarKeys.STYLE, ringOnly,
            ),
            CapsuleBarKeys.RING_OUTER_SIDE to DropdownExpectation(
                CapsuleBarKeys.DEFAULT_RING_OUTER_SIDE,
                CapsuleBarKeys.RING_OUTER_SIDE_VALUES,
                listOf(R.string.capsule_ring_outer_side_left, R.string.capsule_ring_outer_side_right),
                CapsuleBarKeys.RING_OUTER_INFO, outerInfoVisible,
            ),
            CapsuleBarKeys.TAP_ACTION to DropdownExpectation(
                CapsuleBarKeys.DEFAULT_TAP_ACTION,
                CapsuleBarKeys.ACTION_VALUES,
                ACTION_LABEL_RES,
                CapsuleBarKeys.ENABLED, emptySet(),
            ),
            CapsuleBarKeys.DOUBLE_TAP_ACTION to DropdownExpectation(
                CapsuleBarKeys.DEFAULT_DOUBLE_TAP_ACTION,
                CapsuleBarKeys.ACTION_VALUES,
                ACTION_LABEL_RES,
                CapsuleBarKeys.ENABLED, emptySet(),
            ),
            CapsuleBarKeys.LONG_PRESS_ACTION to DropdownExpectation(
                CapsuleBarKeys.DEFAULT_LONG_PRESS_ACTION,
                CapsuleBarKeys.ACTION_VALUES,
                ACTION_LABEL_RES,
                CapsuleBarKeys.ENABLED, emptySet(),
            ),
        )
        val actualKeys = capsuleSpecs(specs).filter { it.type == OptionType.DROPDOWN }.map { it.key }.toSet()
        assertEquals(expected.keys, actualKeys)
        for ((key, e) in expected) {
            val spec = byKey.getValue(key)
            assertEquals(key, OptionType.DROPDOWN, spec.type)
            assertEquals(key, e.values, spec.entryValues)
            assertEquals(key, e.resIds, spec.entryResIds)
            assertEquals(key, e.values.size, spec.entryResIds.size)
            assertEquals(key, e.default, spec.defaultString)
            assertTrue(key, spec.entryValues.contains(spec.defaultString))
            assertEquals(key, e.dependsOn, spec.dependsOn)
            assertEquals(key, e.dependsOnValues, spec.dependsOnValues)
        }
        assertEquals(17, byKey.getValue(CapsuleBarKeys.TAP_ACTION).entryValues.size)
        assertEquals("none", CapsuleBarKeys.DEFAULT_TAP_ACTION)
        assertEquals("none", CapsuleBarKeys.DEFAULT_DOUBLE_TAP_ACTION)
        assertEquals("none", CapsuleBarKeys.DEFAULT_LONG_PRESS_ACTION)
    }

    @Test fun itemsPreferenceAndColorOptionsValidateDependencies() {
        val items = byKey.getValue(CapsuleBarKeys.CAPSULE_ITEMS)
        assertEquals(OptionType.ARROW, items.type)
        assertEquals(CapsuleBarKeys.DEFAULT_CAPSULE_ITEMS, items.defaultString)
        assertEquals(CapsuleBarKeys.ENABLED, items.dependsOn)
        assertEquals(target, items.targetPackages)

        val custom = mapOf(
            CapsuleBarKeys.CUSTOM_CHARGE_COLOR to CapsuleBarKeys.DEFAULT_CUSTOM_CHARGE_COLOR,
            CapsuleBarKeys.CUSTOM_FAST_CHARGE_COLOR to CapsuleBarKeys.DEFAULT_CUSTOM_FAST_CHARGE_COLOR,
            CapsuleBarKeys.CUSTOM_LOW_BATT_COLOR to CapsuleBarKeys.DEFAULT_CUSTOM_LOW_BATT_COLOR,
            CapsuleBarKeys.CUSTOM_POWER_SAVE_COLOR to CapsuleBarKeys.DEFAULT_CUSTOM_POWER_SAVE_COLOR,
            CapsuleBarKeys.CUSTOM_VPN_COLOR to CapsuleBarKeys.DEFAULT_CUSTOM_VPN_COLOR,
        )
        assertEquals(6, CAPSULE_COLOR_KEYS.size)
        assertEquals(custom.keys + CapsuleBarKeys.FILL_COLOR, CAPSULE_COLOR_KEYS)

        for ((key, defaultHex) in custom) {
            val spec = byKey.getValue(key)
            assertTrue(key, key in CAPSULE_COLOR_KEYS)
            assertEquals(key, OptionType.ARROW, spec.type)
            assertEquals(key, defaultHex, spec.defaultString)
            assertNotNull(key, CapsuleColorUtils.parse(spec.defaultString))
            assertEquals(key, CapsuleBarKeys.COLOR_MODE, spec.dependsOn)
            assertEquals(key, setOf(CapsuleBarKeys.COLOR_MODE_CUSTOM), spec.dependsOnValues)
            assertEquals(key, target, spec.targetPackages)
        }

        val fill = byKey.getValue(CapsuleBarKeys.FILL_COLOR)
        assertTrue(CapsuleBarKeys.FILL_COLOR in CAPSULE_COLOR_KEYS)
        assertEquals(OptionType.ARROW, fill.type)
        assertEquals(CapsuleBarKeys.DEFAULT_FILL_COLOR, fill.defaultString)
        assertNotNull(CapsuleColorUtils.parse(fill.defaultString))
        assertEquals(CapsuleBarKeys.FILL_ENABLED, fill.dependsOn)
        assertTrue(fill.dependsOnValues.isEmpty())
        assertTrue(fill.dependsOnValue)
        assertEquals(CapsuleBarKeys.SHOW_LOCKSCREEN, byKey.getValue(CapsuleBarKeys.SHOW_LOCKSCREEN).key)
        assertEquals(CapsuleBarKeys.ENABLED, byKey.getValue(CapsuleBarKeys.SHOW_LOCKSCREEN).dependsOn)
        assertEquals(CapsuleBarKeys.ENABLED, byKey.getValue(CapsuleBarKeys.SHOW_QS_HEADER).dependsOn)
    }

    @Test fun tileSpecTextFieldsOnlyEnableForQsTileAction() {
        val expected = mapOf(
            CapsuleBarKeys.TAP_TILE_SPEC to CapsuleBarKeys.TAP_ACTION,
            CapsuleBarKeys.DOUBLE_TAP_TILE_SPEC to CapsuleBarKeys.DOUBLE_TAP_ACTION,
            CapsuleBarKeys.LONG_PRESS_TILE_SPEC to CapsuleBarKeys.LONG_PRESS_ACTION,
        )
        for ((key, actionKey) in expected) {
            val spec = byKey.getValue(key)
            assertEquals(key, OptionType.TEXT, spec.type)
            assertEquals(key, "", spec.defaultString)
            assertEquals(key, target, spec.targetPackages)
            assertEquals(key, actionKey, spec.dependsOn)
            assertEquals(key, setOf(CapsuleBarKeys.ACTION_QS_TILE), spec.dependsOnValues)
            assertTrue(key, spec.dependsOnValue)
        }
        val texts = capsuleSpecs(specs).filter { it.type == OptionType.TEXT }.map { it.key }.toSet()
        assertEquals(expected.keys, texts)
    }

    @Test fun resetDefaultsCoverHookKeysExceptMasterSwitch() {
        val reset = capsuleResetDefaults()
        assertEquals(CapsuleBarKeys.ALL, reset.map { it.first })
        assertEquals(51, reset.size)
        assertFalse(reset.any { it.first == CapsuleBarKeys.ENABLED })
        assertEquals(reset.size, reset.map { it.first }.toSet().size)

        for ((key, value) in reset) {
            assertNotNull("$key default must not be null", value)
            assertEquals(key, capsuleDefaultValue(key), value)
            val spec = byKey[key]
            if (spec == null) {
                assertTrue(key, key in CAPSULE_HIDDEN_COMPAT_KEYS)
                assertEquals("$key legacy label resets to empty", "", value)
                continue
            }
            when (spec.type) {
                OptionType.SLIDER -> {
                    assertTrue("$key must be Float", value is Float)
                    assertEquals(key, spec.defaultFloat, value as Float, 0f)
                }
                OptionType.SWITCH, OptionType.CHECKBOX -> {
                    assertTrue("$key must be Boolean", value is Boolean)
                    assertEquals(key, spec.defaultBoolean, value as Boolean)
                }
                else -> {
                    assertTrue("$key must be String", value is String)
                    assertEquals(key, spec.defaultString, value as String)
                }
            }
        }
        assertNull(capsuleDefaultValue("statusbar_capsule_unknown"))
    }

    @Test fun featureRegistryContainsCapsuleEntryAndOptionsOnce() {
        val all = featureSpecs()
        val entries = all.filter { it.key == KEY_STATUS_BAR_CAPSULE }
        assertEquals(1, entries.size)
        assertEquals(OptionType.ARROW, entries.single().type)
        assertEquals(R.string.capsule_title, entries.single().titleRes)
        for (key in CAPSULE_VISIBLE_OPTION_KEYS) {
            val matches = all.filter { it.key == key }
            assertEquals("registry count for $key", 1, matches.size)
            assertEquals("registry declaration for $key", byKey.getValue(key), matches.single())
        }
        // 二级页与搜索树使用同一批胶囊选项；入口箭头不出现在胶囊子页 specs 中。
        val searchable = capsuleSpecs(all)
        assertEquals(CAPSULE_VISIBLE_OPTION_KEYS, searchable.map { it.key })
        assertFalse(searchable.any { it.key == KEY_STATUS_BAR_CAPSULE })
        assertEquals(byKey.getValue(KEY_STATUS_BAR_CAPSULE), featureSpec(KEY_STATUS_BAR_CAPSULE))
    }

    private data class SliderExpectation(
        val default: Int,
        val min: Int,
        val max: Int,
        val unit: Int,
        val step: Float,
    )

    private data class DropdownExpectation(
        val default: String,
        val values: List<String>,
        val resIds: List<Int>,
        val dependsOn: String,
        val dependsOnValues: Set<String>,
    )
}
