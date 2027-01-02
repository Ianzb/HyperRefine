package cn.ianzb.hyperrefine.ui.screen.features

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule.CapsuleBarKeys as Keys
import cn.ianzb.hyperrefine.prefs.ConfigState
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType

const val KEY_STATUS_BAR_CAPSULE = "feature_statusbar_capsule"

/** 与 [Keys.ACTION_VALUES] 顺序一致的 17 个动作文案资源。 */
internal val ACTION_LABEL_RES: List<Int> = listOf(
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

/** 与 [Keys.SLOT_VALUES] 顺序一致的槽位文案资源。 */
internal val SLOT_LABEL_RES: List<Int> = listOf(
    R.string.capsule_slot_net,
    R.string.capsule_slot_battery,
    R.string.capsule_slot_bluetooth,
    R.string.capsule_slot_nfc,
    R.string.capsule_slot_wattage,
    R.string.capsule_slot_ringer,
    R.string.capsule_slot_alarm,
    R.string.capsule_slot_location,
    R.string.capsule_slot_dnd,
    R.string.capsule_slot_hotspot,
    R.string.capsule_slot_temp,
    R.string.capsule_slot_airplane,
    R.string.capsule_slot_net_speed,
)

/** 使用自定义取色对话框渲染的配置键。 */
internal val CAPSULE_COLOR_KEYS: Set<String> = setOf(
    Keys.CUSTOM_CHARGE_COLOR,
    Keys.CUSTOM_FAST_CHARGE_COLOR,
    Keys.CUSTOM_LOW_BATT_COLOR,
    Keys.CUSTOM_POWER_SAVE_COLOR,
    Keys.CUSTOM_VPN_COLOR,
    Keys.FILL_COLOR,
)

/** 页面与搜索可见的全部胶囊配置键（含总开关）。 */
internal val CAPSULE_VISIBLE_OPTION_KEYS: List<String> = listOf(
    Keys.ENABLED,
    Keys.STYLE,
    Keys.ADAPTIVE_WIDTH,
    Keys.CAPSULE_ITEMS,
    Keys.CAPSULE_MAX_ITEMS,
    Keys.CAPSULE_SEPARATOR_DOT,
    Keys.CELL_DISPLAY,
    Keys.SHOW_WIFI_ICON,
    Keys.SHOW_SIGNAL_DOTS,
    Keys.SINGLE_DATA_SIM,
    Keys.NO_SIM_BOTTOM_BATTERY,
    Keys.FILL_ENABLED,
    Keys.FILL_COLOR,
    Keys.FILL_ALPHA,
    Keys.RING_CENTER_ITEM,
    Keys.RING_SHAPE_MODE,
    Keys.RING_CHARGE_LIGHTNING,
    Keys.RING_BOLT_POS,
    Keys.RING_OUTER_INFO,
    Keys.RING_OUTER_SIDE,
    Keys.SCALE,
    Keys.CONTENT_SCALE_PCT,
    Keys.ICON_SCALE_PCT,
    Keys.FONT_WEIGHT,
    Keys.OFFSET_X,
    Keys.OFFSET_Y,
    Keys.INNER_GAP,
    Keys.LEFT_ICON_OFFSET,
    Keys.ANTI_BURN_IN,
    Keys.CHARGING_WAVY_PROGRESS,
    Keys.DUAL_CELL_BATTERY,
    Keys.SHADE_GLIDE_ANIM,
    Keys.COLOR_MODE,
    Keys.CUSTOM_CHARGE_COLOR,
    Keys.CUSTOM_FAST_CHARGE_COLOR,
    Keys.CUSTOM_LOW_BATT_COLOR,
    Keys.LOW_BATT_THRESHOLD,
    Keys.CUSTOM_POWER_SAVE_COLOR,
    Keys.CUSTOM_VPN_COLOR,
    Keys.SHOW_LOCKSCREEN,
    Keys.SHOW_QS_HEADER,
    Keys.TAP_ACTION,
    Keys.TAP_TILE_SPEC,
    Keys.DOUBLE_TAP_ACTION,
    Keys.DOUBLE_TAP_TILE_SPEC,
    Keys.LONG_PRESS_ACTION,
    Keys.LONG_PRESS_TILE_SPEC,
    Keys.HAPTIC_ENABLED,
    Keys.TOAST_ENABLED,
)

/** 上游 CapsuleBar 遗留的磁贴标签键：不单独展示，执行时由目标磁贴 Spec 为空回退使用。 */
internal val CAPSULE_HIDDEN_COMPAT_KEYS: List<String> = listOf(
    Keys.TAP_TILE_LABEL,
    Keys.DOUBLE_TAP_TILE_LABEL,
    Keys.LONG_PRESS_TILE_LABEL,
)

internal fun capsuleFeatureSpecs(): List<OptionSpec> {
    val target = listOf(Keys.TARGET)

    fun slider(
        key: String,
        title: Int,
        summary: Int,
        default: Int,
        min: Int,
        max: Int,
        unit: Int,
        step: Float = 1f,
        dependsOn: String = Keys.ENABLED,
    ) = OptionSpec(
        key = key,
        type = OptionType.SLIDER,
        titleRes = title,
        summaryRes = summary,
        sliderValueLabelRes = title,
        defaultFloat = default.toFloat(),
        sliderMin = min.toFloat(),
        sliderMax = max.toFloat(),
        sliderStep = step,
        sliderDecimals = 0,
        sliderUnitRes = unit,
        targetPackages = target,
        dependsOn = dependsOn,
        dependsOnValues = if (dependsOn == Keys.STYLE) setOf(Keys.STYLE_RING) else emptySet(),
    )

    fun toggle(
        key: String,
        title: Int,
        summary: Int,
        default: Boolean,
        dependsOn: String = Keys.ENABLED,
        dependsOnValues: Set<String> = emptySet(),
    ) = OptionSpec(
        key = key,
        type = OptionType.SWITCH,
        titleRes = title,
        summaryRes = summary,
        defaultBoolean = default,
        targetPackages = target,
        dependsOn = dependsOn,
        dependsOnValues = dependsOnValues,
    )

    fun dropdown(
        key: String,
        title: Int,
        summary: Int,
        default: String,
        entryResIds: List<Int>,
        entryValues: List<String>,
        dependsOn: String = Keys.ENABLED,
        dependsOnValues: Set<String> = emptySet(),
    ) = OptionSpec(
        key = key,
        type = OptionType.DROPDOWN,
        titleRes = title,
        summaryRes = summary,
        defaultString = default,
        entryResIds = entryResIds,
        entryValues = entryValues,
        targetPackages = target,
        dependsOn = dependsOn,
        dependsOnValues = dependsOnValues,
    )

    fun customColor(key: String, title: Int, summary: Int, defaultHex: String) = OptionSpec(
        key = key,
        type = OptionType.ARROW,
        titleRes = title,
        summaryRes = summary,
        defaultString = defaultHex,
        targetPackages = target,
        dependsOn = Keys.COLOR_MODE,
        dependsOnValues = setOf(Keys.COLOR_MODE_CUSTOM),
    )

    val ringOnly = setOf(Keys.STYLE_RING)
    val outerInfoVisible = setOf(
        Keys.RING_OUTER_INFO_POWER_TEMP,
        Keys.RING_OUTER_INFO_BATT_POWER,
        Keys.RING_OUTER_INFO_POWER,
        Keys.RING_OUTER_INFO_TEMP,
    )

    return listOf(
        OptionSpec(
            key = KEY_STATUS_BAR_CAPSULE,
            type = OptionType.ARROW,
            titleRes = R.string.capsule_title,
            summaryRes = R.string.capsule_entry_summary,
        ),
        OptionSpec(
            key = Keys.ENABLED,
            type = OptionType.SWITCH,
            titleRes = R.string.capsule_master,
            summaryRes = R.string.capsule_master_summary,
            defaultBoolean = Keys.DEFAULT_ENABLED,
            targetPackages = target,
            showStatus = true,
        ),
        dropdown(
            Keys.STYLE, R.string.capsule_style, R.string.capsule_style_summary,
            Keys.DEFAULT_STYLE,
            listOf(R.string.capsule_style_capsule, R.string.capsule_style_ring),
            listOf(Keys.STYLE_CAPSULE, Keys.STYLE_RING),
        ),
        toggle(
            Keys.ADAPTIVE_WIDTH, R.string.capsule_adaptive_width,
            R.string.capsule_adaptive_width_summary, Keys.DEFAULT_ADAPTIVE_WIDTH,
        ),
        OptionSpec(
            key = Keys.CAPSULE_ITEMS,
            type = OptionType.ARROW,
            titleRes = R.string.capsule_items,
            summaryRes = R.string.capsule_items_summary,
            defaultString = Keys.DEFAULT_CAPSULE_ITEMS,
            targetPackages = target,
            dependsOn = Keys.ENABLED,
        ),
        slider(
            Keys.CAPSULE_MAX_ITEMS, R.string.capsule_capsule_max_items,
            R.string.capsule_capsule_max_items_summary,
            Keys.DEFAULT_CAPSULE_MAX_ITEMS, Keys.MIN_CAPSULE_ITEMS, Keys.MAX_CAPSULE_MAX_ITEMS, 0,
        ),
        toggle(
            Keys.CAPSULE_SEPARATOR_DOT, R.string.capsule_capsule_separator_dot,
            R.string.capsule_capsule_separator_dot_summary, Keys.DEFAULT_CAPSULE_SEPARATOR_DOT,
        ),
        slider(
            Keys.SCALE, R.string.capsule_scale, R.string.capsule_scale_summary,
            Keys.DEFAULT_SCALE, Keys.MIN_SCALE, Keys.MAX_SCALE, R.string.capsule_unit_percent,
        ),
        slider(
            Keys.CONTENT_SCALE_PCT, R.string.capsule_content_scale_pct,
            R.string.capsule_content_scale_pct_summary,
            Keys.DEFAULT_CONTENT_SCALE_PCT, Keys.MIN_CONTENT_SCALE, Keys.MAX_CONTENT_SCALE,
            R.string.capsule_unit_percent,
        ),
        slider(
            Keys.ICON_SCALE_PCT, R.string.capsule_icon_scale_pct,
            R.string.capsule_icon_scale_pct_summary,
            Keys.DEFAULT_ICON_SCALE_PCT, Keys.MIN_CONTENT_SCALE, Keys.MAX_CONTENT_SCALE,
            R.string.capsule_unit_percent,
        ),
        slider(
            Keys.FONT_WEIGHT, R.string.capsule_font_weight, R.string.capsule_font_weight_summary,
            Keys.DEFAULT_FONT_WEIGHT, Keys.MIN_FONT_WEIGHT, Keys.MAX_FONT_WEIGHT, 0, step = 100f,
        ),
        slider(
            Keys.OFFSET_X, R.string.capsule_offset_x, R.string.capsule_offset_x_summary,
            Keys.DEFAULT_OFFSET_X, Keys.MIN_OFFSET_X, Keys.MAX_OFFSET_X, R.string.sb_unit_dp,
        ),
        slider(
            Keys.OFFSET_Y, R.string.capsule_offset_y, R.string.capsule_offset_y_summary,
            Keys.DEFAULT_OFFSET_Y, Keys.MIN_OFFSET_Y, Keys.MAX_OFFSET_Y, R.string.sb_unit_dp,
        ),
        slider(
            Keys.INNER_GAP, R.string.capsule_inner_gap, R.string.capsule_inner_gap_summary,
            Keys.DEFAULT_INNER_GAP, Keys.MIN_INNER_GAP, Keys.MAX_INNER_GAP, R.string.sb_unit_dp,
        ),
        slider(
            Keys.LEFT_ICON_OFFSET, R.string.capsule_left_icon_offset,
            R.string.capsule_left_icon_offset_summary,
            Keys.DEFAULT_LEFT_ICON_OFFSET, Keys.MIN_LEFT_ICON_OFFSET, Keys.MAX_LEFT_ICON_OFFSET,
            R.string.sb_unit_dp,
        ),
        dropdown(
            Keys.CELL_DISPLAY, R.string.capsule_cell_display, R.string.capsule_cell_display_summary,
            Keys.DEFAULT_CELL_DISPLAY,
            listOf(R.string.capsule_cell_icon, R.string.capsule_cell_gen),
            listOf(Keys.CELL_DISPLAY_ICON, Keys.CELL_DISPLAY_GEN),
        ),
        toggle(
            Keys.SHOW_WIFI_ICON, R.string.capsule_show_wifi_icon,
            R.string.capsule_show_wifi_icon_summary, Keys.DEFAULT_SHOW_WIFI_ICON,
        ),
        toggle(
            Keys.SHOW_SIGNAL_DOTS, R.string.capsule_show_signal_dots,
            R.string.capsule_show_signal_dots_summary, Keys.DEFAULT_SHOW_SIGNAL_DOTS,
        ),
        toggle(
            Keys.SINGLE_DATA_SIM, R.string.capsule_single_data_sim,
            R.string.capsule_single_data_sim_summary, Keys.DEFAULT_SINGLE_DATA_SIM,
        ),
        toggle(
            Keys.NO_SIM_BOTTOM_BATTERY, R.string.capsule_no_sim_bottom_battery,
            R.string.capsule_no_sim_bottom_battery_summary, Keys.DEFAULT_NO_SIM_BOTTOM_BATTERY,
        ),
        dropdown(
            Keys.RING_CENTER_ITEM, R.string.capsule_ring_center_item,
            R.string.capsule_ring_center_item_summary,
            Keys.DEFAULT_RING_CENTER_ITEM,
            SLOT_LABEL_RES + R.string.capsule_slot_none,
            Keys.SLOT_VALUES + Keys.SLOT_NONE,
            dependsOn = Keys.STYLE, dependsOnValues = ringOnly,
        ),
        dropdown(
            Keys.RING_SHAPE_MODE, R.string.capsule_ring_shape_mode,
            R.string.capsule_ring_shape_mode_summary,
            Keys.DEFAULT_RING_SHAPE_MODE,
            listOf(R.string.capsule_ring_shape_open, R.string.capsule_ring_shape_round),
            Keys.RING_SHAPE_VALUES,
            dependsOn = Keys.STYLE, dependsOnValues = ringOnly,
        ),
        toggle(
            Keys.RING_CHARGE_LIGHTNING, R.string.capsule_ring_charge_lightning,
            R.string.capsule_ring_charge_lightning_summary, Keys.DEFAULT_RING_CHARGE_LIGHTNING,
            dependsOn = Keys.STYLE, dependsOnValues = ringOnly,
        ),
        dropdown(
            Keys.RING_BOLT_POS, R.string.capsule_ring_bolt_pos,
            R.string.capsule_ring_bolt_pos_summary,
            Keys.DEFAULT_RING_BOLT_POS,
            listOf(R.string.capsule_ring_bolt_top, R.string.capsule_ring_bolt_left, R.string.capsule_ring_bolt_right),
            Keys.RING_BOLT_POS_VALUES,
            dependsOn = Keys.STYLE, dependsOnValues = ringOnly,
        ),
        dropdown(
            Keys.RING_OUTER_INFO, R.string.capsule_ring_outer_info,
            R.string.capsule_ring_outer_info_summary,
            Keys.DEFAULT_RING_OUTER_INFO,
            listOf(
                R.string.capsule_ring_outer_info_none,
                R.string.capsule_ring_outer_info_power_temp,
                R.string.capsule_ring_outer_info_batt_power,
                R.string.capsule_ring_outer_info_power,
                R.string.capsule_ring_outer_info_temp,
            ),
            Keys.RING_OUTER_INFO_VALUES,
            dependsOn = Keys.STYLE, dependsOnValues = ringOnly,
        ),
        dropdown(
            Keys.RING_OUTER_SIDE, R.string.capsule_ring_outer_side,
            R.string.capsule_ring_outer_side_summary,
            Keys.DEFAULT_RING_OUTER_SIDE,
            listOf(R.string.capsule_ring_outer_side_left, R.string.capsule_ring_outer_side_right),
            Keys.RING_OUTER_SIDE_VALUES,
            dependsOn = Keys.RING_OUTER_INFO, dependsOnValues = outerInfoVisible,
        ),
        toggle(
            Keys.FILL_ENABLED, R.string.capsule_fill_enabled, R.string.capsule_fill_enabled_summary,
            Keys.DEFAULT_FILL_ENABLED,
        ),
        OptionSpec(
            key = Keys.FILL_COLOR,
            type = OptionType.ARROW,
            titleRes = R.string.capsule_fill_color,
            summaryRes = R.string.capsule_fill_color_summary,
            defaultString = Keys.DEFAULT_FILL_COLOR,
            targetPackages = target,
            dependsOn = Keys.FILL_ENABLED,
        ),
        slider(
            Keys.FILL_ALPHA, R.string.capsule_fill_alpha, R.string.capsule_fill_alpha_summary,
            Keys.DEFAULT_FILL_ALPHA, Keys.MIN_FILL_ALPHA, Keys.MAX_FILL_ALPHA,
            R.string.capsule_unit_percent,
        ).copy(dependsOn = Keys.FILL_ENABLED),
        toggle(
            Keys.ANTI_BURN_IN, R.string.capsule_anti_burn_in,
            R.string.capsule_anti_burn_in_summary, Keys.DEFAULT_ANTI_BURN_IN,
        ),
        toggle(
            Keys.CHARGING_WAVY_PROGRESS, R.string.capsule_charging_wavy_progress,
            R.string.capsule_charging_wavy_progress_summary, Keys.DEFAULT_CHARGING_WAVY_PROGRESS,
        ),
        toggle(
            Keys.DUAL_CELL_BATTERY, R.string.capsule_dual_cell_battery,
            R.string.capsule_dual_cell_battery_summary, Keys.DEFAULT_DUAL_CELL_BATTERY,
        ),
        toggle(
            Keys.SHADE_GLIDE_ANIM, R.string.capsule_shade_glide_anim,
            R.string.capsule_shade_glide_anim_summary, Keys.DEFAULT_SHADE_GLIDE_ANIM,
        ),
        dropdown(
            Keys.COLOR_MODE, R.string.capsule_color_mode, R.string.capsule_color_mode_summary,
            Keys.DEFAULT_COLOR_MODE,
            listOf(
                R.string.capsule_color_mode_monet,
                R.string.capsule_color_mode_pixel_monet,
                R.string.capsule_color_mode_custom,
                R.string.capsule_color_mode_off,
            ),
            Keys.COLOR_MODE_VALUES,
        ),
        customColor(
            Keys.CUSTOM_CHARGE_COLOR, R.string.capsule_color_charge,
            R.string.capsule_color_charge_summary, Keys.DEFAULT_CUSTOM_CHARGE_COLOR,
        ),
        customColor(
            Keys.CUSTOM_FAST_CHARGE_COLOR, R.string.capsule_custom_fast_charge_color,
            R.string.capsule_custom_fast_charge_color_summary, Keys.DEFAULT_CUSTOM_FAST_CHARGE_COLOR,
        ),
        customColor(
            Keys.CUSTOM_LOW_BATT_COLOR, R.string.capsule_color_low_batt,
            R.string.capsule_color_low_batt_summary, Keys.DEFAULT_CUSTOM_LOW_BATT_COLOR,
        ),
        customColor(
            Keys.CUSTOM_POWER_SAVE_COLOR, R.string.capsule_color_power_save,
            R.string.capsule_color_power_save_summary, Keys.DEFAULT_CUSTOM_POWER_SAVE_COLOR,
        ),
        customColor(
            Keys.CUSTOM_VPN_COLOR, R.string.capsule_color_vpn,
            R.string.capsule_color_vpn_summary, Keys.DEFAULT_CUSTOM_VPN_COLOR,
        ),
        slider(
            Keys.LOW_BATT_THRESHOLD, R.string.capsule_low_batt_threshold,
            R.string.capsule_low_batt_threshold_summary,
            Keys.DEFAULT_LOW_BATT_THRESHOLD, Keys.MIN_LOW_BATT_THRESHOLD, Keys.MAX_LOW_BATT_THRESHOLD,
            R.string.capsule_unit_percent,
        ),
        toggle(
            Keys.SHOW_LOCKSCREEN, R.string.capsule_show_lockscreen,
            R.string.capsule_show_lockscreen_summary, Keys.DEFAULT_SHOW_LOCKSCREEN,
        ),
        toggle(
            Keys.SHOW_QS_HEADER, R.string.capsule_show_qs_header,
            R.string.capsule_show_qs_header_summary, Keys.DEFAULT_SHOW_QS_HEADER,
        ),
        dropdown(
            Keys.TAP_ACTION, R.string.capsule_tap_action, R.string.capsule_tap_action_summary,
            Keys.DEFAULT_TAP_ACTION, ACTION_LABEL_RES, Keys.ACTION_VALUES,
        ),
        OptionSpec(
            key = Keys.TAP_TILE_SPEC,
            type = OptionType.TEXT,
            titleRes = R.string.capsule_tap_tile_spec,
            summaryRes = R.string.capsule_tap_tile_spec_summary,
            defaultString = Keys.DEFAULT_TAP_TILE_SPEC,
            targetPackages = target,
            dependsOn = Keys.TAP_ACTION,
            dependsOnValues = setOf(Keys.ACTION_QS_TILE),
        ),
        dropdown(
            Keys.DOUBLE_TAP_ACTION, R.string.capsule_double_tap_action,
            R.string.capsule_double_tap_action_summary,
            Keys.DEFAULT_DOUBLE_TAP_ACTION, ACTION_LABEL_RES, Keys.ACTION_VALUES,
        ),
        OptionSpec(
            key = Keys.DOUBLE_TAP_TILE_SPEC,
            type = OptionType.TEXT,
            titleRes = R.string.capsule_double_tap_tile_spec,
            summaryRes = R.string.capsule_double_tap_tile_spec_summary,
            defaultString = Keys.DEFAULT_DOUBLE_TAP_TILE_SPEC,
            targetPackages = target,
            dependsOn = Keys.DOUBLE_TAP_ACTION,
            dependsOnValues = setOf(Keys.ACTION_QS_TILE),
        ),
        dropdown(
            Keys.LONG_PRESS_ACTION, R.string.capsule_long_press_action,
            R.string.capsule_long_press_action_summary,
            Keys.DEFAULT_LONG_PRESS_ACTION, ACTION_LABEL_RES, Keys.ACTION_VALUES,
        ),
        OptionSpec(
            key = Keys.LONG_PRESS_TILE_SPEC,
            type = OptionType.TEXT,
            titleRes = R.string.capsule_long_press_tile_spec,
            summaryRes = R.string.capsule_long_press_tile_spec_summary,
            defaultString = Keys.DEFAULT_LONG_PRESS_TILE_SPEC,
            targetPackages = target,
            dependsOn = Keys.LONG_PRESS_ACTION,
            dependsOnValues = setOf(Keys.ACTION_QS_TILE),
        ),
        toggle(
            Keys.HAPTIC_ENABLED, R.string.capsule_haptic_enabled,
            R.string.capsule_haptic_enabled_summary, Keys.DEFAULT_HAPTIC_ENABLED,
        ),
        toggle(
            Keys.TOAST_ENABLED, R.string.capsule_toast_enabled,
            R.string.capsule_toast_enabled_summary, Keys.DEFAULT_TOAST_ENABLED,
        ),
    )
}

/** 供功能页搜索直达：胶囊二级页内的全部配置项（不含入口箭头）。 */
internal fun capsuleSpecs(specs: List<OptionSpec>): List<OptionSpec> =
    CAPSULE_VISIBLE_OPTION_KEYS.mapNotNull { key -> specs.firstOrNull { it.key == key } }

/** 恢复默认时单个配置键应写回的默认值（与 `OptionSpec` 默认类型一致）。 */
internal fun capsuleDefaultValue(key: String): Any? {
    if (key in CAPSULE_HIDDEN_COMPAT_KEYS) return ""
    val spec = capsuleFeatureSpecs().firstOrNull { it.key == key } ?: return null
    return when (spec.type) {
        OptionType.SLIDER -> spec.defaultFloat
        OptionType.SWITCH, OptionType.CHECKBOX -> spec.defaultBoolean
        else -> spec.defaultString
    }
}

/** 恢复默认写入的全部键值：覆盖 [Keys.ALL]，不包含总开关。 */
internal fun capsuleResetDefaults(): List<Pair<String, Any?>> =
    Keys.ALL.map { key -> key to capsuleDefaultValue(key) }

/** 将除总开关外的全部胶囊配置项恢复为默认值。 */
internal fun resetCapsuleDefaults() {
    capsuleResetDefaults().forEach { (key, value) -> ConfigState.set(key, value) }
}
