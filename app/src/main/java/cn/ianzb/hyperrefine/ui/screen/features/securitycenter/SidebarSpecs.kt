package cn.ianzb.hyperrefine.ui.screen.features.securitycenter

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.securitycenter.sidebar.SidebarKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType

/** 手机管家「侧边栏」配置项声明。 */
internal object SidebarSpecs {

    private const val PAGE_ID = "app.sc.sidebar"
    private val target = listOf(SidebarKeys.TARGET)

    fun all(): List<OptionSpec> = listOf(
        OptionSpec(
            key = PAGE_ID,
            type = OptionType.ARROW,
            titleRes = R.string.ext_sc_page_sidebar,
        ),
        OptionSpec(
            key = SidebarKeys.DUAL_ROW,
            type = OptionType.SWITCH,
            titleRes = R.string.sc_sidebar_dual_row,
            summaryRes = R.string.sc_sidebar_dual_row_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = target,
        ),
        OptionSpec(
            key = SidebarKeys.ICON_COUNT_MODE,
            type = OptionType.DROPDOWN,
            titleRes = R.string.sc_sidebar_icon_count_mode,
            summaryRes = R.string.sc_sidebar_icon_count_mode_summary,
            defaultString = "0",
            entryResIds = listOf(
                R.string.sc_sidebar_icon_count_opt_0,
                R.string.sc_sidebar_icon_count_opt_6,
                R.string.sc_sidebar_icon_count_opt_10,
                R.string.sc_sidebar_icon_count_opt_16,
                R.string.sc_sidebar_icon_count_opt_20,
                R.string.sc_sidebar_icon_count_opt_30,
                R.string.sc_sidebar_icon_count_opt_40,
                R.string.sc_sidebar_icon_count_opt_custom,
            ),
            entryValues = SidebarKeys.COUNT_MODE_VALUES,
            targetPackages = target,
        ),
        OptionSpec(
            key = SidebarKeys.ICON_COUNT_CUSTOM,
            type = OptionType.SLIDER,
            titleRes = R.string.sc_sidebar_icon_count_custom,
            summaryRes = R.string.sc_sidebar_icon_count_custom_summary,
            sliderValueLabelRes = R.string.sc_sidebar_icon_count_custom,
            defaultFloat = 16f,
            sliderMin = 1f,
            sliderMax = 100f,
            sliderStep = 1f,
            sliderDecimals = 0,
            targetPackages = target,
            dependsOn = SidebarKeys.ICON_COUNT_MODE,
            dependsOnValues = setOf(SidebarKeys.COUNT_MODE_CUSTOM),
        ),
        spacingSpec(
            SidebarKeys.COLUMN_SPACING,
            SidebarKeys.COLUMN_SPACING_ENABLED,
            R.string.sc_sidebar_column_spacing_master,
            R.string.sc_sidebar_column_spacing_master_summary,
            R.string.sc_sidebar_column_spacing_value,
            R.string.sc_sidebar_column_spacing_value_summary,
            R.string.dp_unit,
        ).copy(dependsOn = SidebarKeys.DUAL_ROW),
        spacingSpec(
            SidebarKeys.CARD_RADIUS,
            SidebarKeys.CARD_RADIUS_ENABLED,
            R.string.sc_sidebar_card_radius_master,
            R.string.sc_sidebar_card_radius_master_summary,
            R.string.sc_sidebar_card_radius_value,
            R.string.sc_sidebar_card_radius_value_summary,
            R.string.dp_unit,
        ),
        OptionSpec(
            key = SidebarKeys.CAPSULE_BUTTON,
            type = OptionType.SWITCH,
            titleRes = R.string.sc_sidebar_capsule_button,
            summaryRes = R.string.sc_sidebar_capsule_button_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = target,
        ),
        OptionSpec(
            key = SidebarKeys.CAPSULE_ADVANCED_MATERIAL,
            type = OptionType.SWITCH,
            titleRes = R.string.sc_sidebar_capsule_advanced_material,
            summaryRes = R.string.sc_sidebar_capsule_advanced_material_summary,
            defaultBoolean = false,
            showStatus = true,
            dependsOn = SidebarKeys.CAPSULE_BUTTON,
            targetPackages = target,
        ),
        spacingSpec(
            SidebarKeys.HEIGHT_SCALE,
            SidebarKeys.HEIGHT_SCALE_ENABLED,
            R.string.sc_sidebar_height_scale,
            R.string.sc_sidebar_height_scale_summary,
            R.string.sc_sidebar_height_scale_value,
            R.string.sc_sidebar_height_scale_value_summary,
            R.string.percent_unit,
            min = -100f,
            max = 100f,
        ),
        spacingSpec(
            SidebarKeys.WIDTH_SCALE,
            SidebarKeys.WIDTH_SCALE_ENABLED,
            R.string.sc_sidebar_width_scale,
            R.string.sc_sidebar_width_scale_summary,
            R.string.sc_sidebar_width_scale_value,
            R.string.sc_sidebar_width_scale_value_summary,
            R.string.percent_unit,
            min = -100f,
            max = 100f,
        ),
        spacingSpec(
            SidebarKeys.ICON_SCALE,
            SidebarKeys.ICON_SCALE_ENABLED,
            R.string.sc_sidebar_icon_scale,
            R.string.sc_sidebar_icon_scale_summary,
            R.string.sc_sidebar_icon_scale_value,
            R.string.sc_sidebar_icon_scale_value_summary,
            R.string.percent_unit,
            min = -100f,
            max = 100f,
        ),
    )

    private fun spacingSpec(
        key: String,
        masterKey: String,
        masterTitleRes: Int,
        masterSummaryRes: Int,
        valueLabelRes: Int,
        summaryRes: Int,
        unitRes: Int,
        min: Float = -32f,
        max: Float = 64f,
    ): OptionSpec = OptionSpec(
        key = key,
        type = OptionType.SLIDER,
        titleRes = valueLabelRes,
        summaryRes = summaryRes,
        defaultFloat = 0f,
        sliderMin = min,
        sliderMax = max,
        sliderStep = 1f,
        sliderDecimals = 0,
        sliderUnitRes = unitRes,
        sliderValueLabelRes = valueLabelRes,
        targetPackages = target,
        masterKey = masterKey,
        masterDefault = false,
        masterTitleRes = masterTitleRes,
        masterSummaryRes = masterSummaryRes,
    )
}
