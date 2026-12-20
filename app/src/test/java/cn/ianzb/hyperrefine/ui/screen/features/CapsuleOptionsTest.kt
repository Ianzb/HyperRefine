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
        assertEquals(26, specs.size)
        assertEquals(specs.size, byKey.size)
        val entry = byKey.getValue(KEY_STATUS_BAR_CAPSULE)
        assertEquals(specs.first(), entry)
        assertEquals(OptionType.ARROW, entry.type)
        assertEquals(R.string.capsule_title, entry.titleRes)
        assertEquals(R.string.capsule_entry_summary, entry.summaryRes)
        assertTrue(entry.targetPackages.isEmpty())
        assertNull(entry.dependsOn)

        val visible = capsuleSpecs(specs)
        assertEquals(25, visible.size)
        assertEquals(CAPSULE_VISIBLE_OPTION_KEYS, visible.map { it.key })
        assertFalse(visible.any { it.key == KEY_STATUS_BAR_CAPSULE })
        assertEquals(CAPSULE_VISIBLE_OPTION_KEYS.size, CAPSULE_VISIBLE_OPTION_KEYS.toSet().size)

        val allKeys = (CAPSULE_VISIBLE_OPTION_KEYS + CAPSULE_HIDDEN_COMPAT_KEYS)
        assertEquals(allKeys.size, allKeys.toSet().size)
        assertEquals((CapsuleBarKeys.ALL + CapsuleBarKeys.ENABLED).toSet(), allKeys.toSet())
        assertEquals(26, CapsuleBarKeys.ALL.size)
        assertEquals(2, CAPSULE_HIDDEN_COMPAT_KEYS.size)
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
            CapsuleBarKeys.FILL_ENABLED to CapsuleBarKeys.DEFAULT_FILL_ENABLED,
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
                R.string.capsule_unit_percent,
            ),
            CapsuleBarKeys.OFFSET_X to SliderExpectation(
                CapsuleBarKeys.DEFAULT_OFFSET_X, CapsuleBarKeys.MIN_OFFSET_X, CapsuleBarKeys.MAX_OFFSET_X,
                R.string.sb_unit_dp,
            ),
            CapsuleBarKeys.OFFSET_Y to SliderExpectation(
                CapsuleBarKeys.DEFAULT_OFFSET_Y, CapsuleBarKeys.MIN_OFFSET_Y, CapsuleBarKeys.MAX_OFFSET_Y,
                R.string.sb_unit_dp,
            ),
            CapsuleBarKeys.INNER_GAP to SliderExpectation(
                CapsuleBarKeys.DEFAULT_INNER_GAP, CapsuleBarKeys.MIN_INNER_GAP, CapsuleBarKeys.MAX_INNER_GAP,
                R.string.sb_unit_dp,
            ),
            CapsuleBarKeys.LEFT_ICON_OFFSET to SliderExpectation(
                CapsuleBarKeys.DEFAULT_LEFT_ICON_OFFSET,
                CapsuleBarKeys.MIN_LEFT_ICON_OFFSET,
                CapsuleBarKeys.MAX_LEFT_ICON_OFFSET,
                R.string.sb_unit_dp,
            ),
            CapsuleBarKeys.FILL_ALPHA to SliderExpectation(
                CapsuleBarKeys.DEFAULT_FILL_ALPHA, CapsuleBarKeys.MIN_FILL_ALPHA, CapsuleBarKeys.MAX_FILL_ALPHA,
                R.string.capsule_unit_percent,
            ),
            CapsuleBarKeys.LOW_BATT_THRESHOLD to SliderExpectation(
                CapsuleBarKeys.DEFAULT_LOW_BATT_THRESHOLD,
                CapsuleBarKeys.MIN_LOW_BATT_THRESHOLD,
                CapsuleBarKeys.MAX_LOW_BATT_THRESHOLD,
                R.string.capsule_unit_percent,
            ),
        )
        val actualKeys = capsuleSpecs(specs).filter { it.type == OptionType.SLIDER }.map { it.key }.toSet()
        assertEquals(expected.keys, actualKeys)
        for ((key, e) in expected) {
            val spec = byKey.getValue(key)
            assertEquals(key, e.default.toFloat(), spec.defaultFloat, 0f)
            assertEquals(key, e.min.toFloat(), spec.sliderMin, 0f)
            assertEquals(key, e.max.toFloat(), spec.sliderMax, 0f)
            assertEquals(key, 1f, spec.sliderStep, 0f)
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
            R.string.capsule_action_flashlight,
            R.string.capsule_action_auto_rotate,
            R.string.capsule_action_dnd,
            R.string.capsule_action_ringer_mode,
            R.string.capsule_action_airplane,
            R.string.capsule_action_lock_screen,
            R.string.capsule_action_screenshot,
            R.string.capsule_action_expand_notif,
            R.string.capsule_action_expand_qs,
            R.string.capsule_action_qs_tile,
        )
        assertEquals(CapsuleBarKeys.ACTION_VALUES.size, actionLabels.size)
        assertEquals(actionLabels, ACTION_LABEL_RES)

        val expected = linkedMapOf(
            CapsuleBarKeys.STYLE to DropdownExpectation(
                CapsuleBarKeys.DEFAULT_STYLE,
                CapsuleBarKeys.STYLE_VALUES,
                listOf(R.string.capsule_style_capsule, R.string.capsule_style_ring),
            ),
            CapsuleBarKeys.CELL_DISPLAY to DropdownExpectation(
                CapsuleBarKeys.DEFAULT_CELL_DISPLAY,
                CapsuleBarKeys.CELL_DISPLAY_VALUES,
                listOf(R.string.capsule_cell_icon, R.string.capsule_cell_gen),
            ),
            CapsuleBarKeys.COLOR_MODE to DropdownExpectation(
                CapsuleBarKeys.DEFAULT_COLOR_MODE,
                CapsuleBarKeys.COLOR_MODE_VALUES,
                listOf(
                    R.string.capsule_color_mode_monet,
                    R.string.capsule_color_mode_custom,
                    R.string.capsule_color_mode_off,
                ),
            ),
            CapsuleBarKeys.TAP_ACTION to DropdownExpectation(
                CapsuleBarKeys.DEFAULT_TAP_ACTION,
                CapsuleBarKeys.ACTION_VALUES,
                ACTION_LABEL_RES,
            ),
            CapsuleBarKeys.LONG_PRESS_ACTION to DropdownExpectation(
                CapsuleBarKeys.DEFAULT_LONG_PRESS_ACTION,
                CapsuleBarKeys.ACTION_VALUES,
                ACTION_LABEL_RES,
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
            assertEquals(key, CapsuleBarKeys.ENABLED, spec.dependsOn)
        }
        assertEquals(15, byKey.getValue(CapsuleBarKeys.TAP_ACTION).entryValues.size)
        assertEquals("none", CapsuleBarKeys.DEFAULT_TAP_ACTION)
        assertEquals("none", CapsuleBarKeys.DEFAULT_LONG_PRESS_ACTION)
    }

    @Test fun colorOptionsValidateDefaultsAndVisibilityDependencies() {
        val custom = mapOf(
            CapsuleBarKeys.CUSTOM_CHARGE_COLOR to CapsuleBarKeys.DEFAULT_CUSTOM_CHARGE_COLOR,
            CapsuleBarKeys.CUSTOM_LOW_BATT_COLOR to CapsuleBarKeys.DEFAULT_CUSTOM_LOW_BATT_COLOR,
            CapsuleBarKeys.CUSTOM_POWER_SAVE_COLOR to CapsuleBarKeys.DEFAULT_CUSTOM_POWER_SAVE_COLOR,
            CapsuleBarKeys.CUSTOM_VPN_COLOR to CapsuleBarKeys.DEFAULT_CUSTOM_VPN_COLOR,
        )
        assertEquals(5, CAPSULE_COLOR_KEYS.size)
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
        assertEquals(26, reset.size)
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
    )

    private data class DropdownExpectation(
        val default: String,
        val values: List<String>,
        val resIds: List<Int>,
    )
}
