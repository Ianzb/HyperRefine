package cn.ianzb.hyperrefine.ui.screen.features

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule.CapsuleBarKeys as Keys
import cn.ianzb.hyperrefine.prefs.ConfigState
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType

const val KEY_STATUS_BAR_CAPSULE = "feature_statusbar_capsule"

/** 与 [Keys.ACTION_VALUES] 顺序一致的 15 个动作文案资源。 */
internal val ACTION_LABEL_RES: List<Int> = listOf(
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

/** 使用自定义取色对话框渲染的配置键。 */
internal val CAPSULE_COLOR_KEYS: Set<String> = setOf(
    Keys.CUSTOM_CHARGE_COLOR,
    Keys.CUSTOM_LOW_BATT_COLOR,
    Keys.CUSTOM_POWER_SAVE_COLOR,
    Keys.CUSTOM_VPN_COLOR,
    Keys.FILL_COLOR,
)

/** 页面与搜索可见的全部胶囊配置键（含总开关）。 */
internal val CAPSULE_VISIBLE_OPTION_KEYS: List<String> = listOf(
    Keys.ENABLED,
    Keys.STYLE,
    Keys.CELL_DISPLAY,
    Keys.FILL_ENABLED,
    Keys.FILL_COLOR,
    Keys.FILL_ALPHA,
    Keys.SCALE,
    Keys.OFFSET_X,
    Keys.OFFSET_Y,
    Keys.INNER_GAP,
    Keys.LEFT_ICON_OFFSET,
    Keys.COLOR_MODE,
    Keys.CUSTOM_CHARGE_COLOR,
    Keys.CUSTOM_LOW_BATT_COLOR,
    Keys.LOW_BATT_THRESHOLD,
    Keys.CUSTOM_POWER_SAVE_COLOR,
    Keys.CUSTOM_VPN_COLOR,
    Keys.SHOW_LOCKSCREEN,
    Keys.SHOW_QS_HEADER,
    Keys.TAP_ACTION,
    Keys.TAP_TILE_SPEC,
    Keys.LONG_PRESS_ACTION,
    Keys.LONG_PRESS_TILE_SPEC,
    Keys.HAPTIC_ENABLED,
    Keys.TOAST_ENABLED,
)

/** 上游 CapsuleBar 遗留的磁贴标签键：不单独展示，执行时由 [Keys.TAP_TILE_SPEC] 为空回退使用。 */
internal val CAPSULE_HIDDEN_COMPAT_KEYS: List<String> = listOf(
    Keys.TAP_TILE_LABEL,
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
    ) = OptionSpec(
        key = key,
        type = OptionType.SLIDER,
        titleRes = title,
        summaryRes = summary,
        sliderValueLabelRes = title,
        defaultFloat = default.toFloat(),
        sliderMin = min.toFloat(),
        sliderMax = max.toFloat(),
        sliderStep = 1f,
        sliderDecimals = 0,
        sliderUnitRes = unit,
        targetPackages = target,
        dependsOn = Keys.ENABLED,
    )

    fun toggle(key: String, title: Int, summary: Int, default: Boolean) = OptionSpec(
        key = key,
        type = OptionType.SWITCH,
        titleRes = title,
        summaryRes = summary,
        defaultBoolean = default,
        targetPackages = target,
        dependsOn = Keys.ENABLED,
    )

    fun dropdown(
        key: String,
        title: Int,
        summary: Int,
        default: String,
        entryResIds: List<Int>,
        entryValues: List<String>,
    ) = OptionSpec(
        key = key,
        type = OptionType.DROPDOWN,
        titleRes = title,
        summaryRes = summary,
        defaultString = default,
        entryResIds = entryResIds,
        entryValues = entryValues,
        targetPackages = target,
        dependsOn = Keys.ENABLED,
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
        slider(
            Keys.SCALE, R.string.capsule_scale, R.string.capsule_scale_summary,
            Keys.DEFAULT_SCALE, Keys.MIN_SCALE, Keys.MAX_SCALE, R.string.capsule_unit_percent,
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
        dropdown(
            Keys.COLOR_MODE, R.string.capsule_color_mode, R.string.capsule_color_mode_summary,
            Keys.DEFAULT_COLOR_MODE,
            listOf(
                R.string.capsule_color_mode_monet,
                R.string.capsule_color_mode_custom,
                R.string.capsule_color_mode_off,
            ),
            listOf(Keys.COLOR_MODE_MONET, Keys.COLOR_MODE_CUSTOM, Keys.COLOR_MODE_OFF),
        ),
        customColor(
            Keys.CUSTOM_CHARGE_COLOR, R.string.capsule_color_charge,
            R.string.capsule_color_charge_summary, Keys.DEFAULT_CUSTOM_CHARGE_COLOR,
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
        slider(
            Keys.LOW_BATT_THRESHOLD, R.string.capsule_low_batt_threshold,
            R.string.capsule_low_batt_threshold_summary,
            Keys.DEFAULT_LOW_BATT_THRESHOLD, Keys.MIN_LOW_BATT_THRESHOLD, Keys.MAX_LOW_BATT_THRESHOLD,
            R.string.capsule_unit_percent,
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
