package cn.ianzb.hyperrefine.ui.screen.features.controlcenter

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.systemui.controlcenter.ControlCenterExtraKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType

/** controlcenter 领域扩展配置项声明（key 与 Hook 侧 Keys 常量一致）。 */
internal object ControlCenterExtraSpecs {

    fun all(): List<OptionSpec> = listOf(
        OptionSpec(
            key = ControlCenterExtraKeys.STYLE_UNLOCK,
            type = OptionType.SWITCH,
            titleRes = R.string.cc_ext_cc_style_sysui,
            summaryRes = R.string.cc_ext_cc_style_sysui_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.android.systemui", "com.android.settings"),
        ),
        OptionSpec(
            key = ControlCenterExtraKeys.TILE_AUTO_COLLAPSE,
            type = OptionType.SWITCH,
            titleRes = R.string.cc_ext_cc_auto_collapse,
            summaryRes = R.string.cc_ext_cc_auto_collapse_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.android.systemui"),
        ),
        OptionSpec(
            key = ControlCenterExtraKeys.STOCK_TILES_COMPLETE,
            type = OptionType.SWITCH,
            titleRes = R.string.cc_ext_cc_stock_tiles,
            summaryRes = R.string.cc_ext_cc_stock_tiles_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.android.systemui"),
        ),
        OptionSpec(
            key = ControlCenterExtraKeys.GMS_TILE,
            type = OptionType.SWITCH,
            titleRes = R.string.cc_ext_cc_gms_tile,
            summaryRes = R.string.cc_ext_cc_gms_tile_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.android.systemui"),
        ),
        OptionSpec(
            key = ControlCenterExtraKeys.HIDE_EDIT_BUTTON,
            type = OptionType.SWITCH,
            titleRes = R.string.cc_ext_cc_hide_edit,
            summaryRes = R.string.cc_ext_cc_hide_edit_summary,
            defaultBoolean = false,
            targetPackages = listOf("com.android.systemui"),
        ),
        OptionSpec(
            key = ControlCenterExtraKeys.BRIGHTNESS_ICON_AUTO_TOGGLE,
            type = OptionType.SWITCH,
            titleRes = R.string.cc_ext_cc_bri_auto,
            summaryRes = R.string.cc_ext_cc_bri_auto_summary,
            defaultBoolean = false,
            targetPackages = listOf("com.android.systemui"),
        ),
        OptionSpec(
            key = ControlCenterExtraKeys.SHOW_WEATHER,
            type = OptionType.SWITCH,
            titleRes = R.string.cc_ext_cc_show_weather,
            summaryRes = R.string.cc_ext_cc_show_weather_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.android.systemui"),
        ),
        OptionSpec(
            key = ControlCenterExtraKeys.SHOW_WEATHER_CITY,
            type = OptionType.SWITCH,
            titleRes = R.string.cc_ext_cc_show_weather_city,
            summaryRes = R.string.cc_ext_cc_show_weather_city_summary,
            defaultBoolean = false,
            dependsOn = ControlCenterExtraKeys.SHOW_WEATHER,
            showStatus = true,
            targetPackages = listOf("com.android.systemui"),
        ),
        OptionSpec(
            key = ControlCenterExtraKeys.HIDE_CARRIER_SIM1,
            type = OptionType.SWITCH,
            titleRes = R.string.cc_ext_hide_carrier_sim1,
            summaryRes = R.string.cc_ext_hide_carrier_sim1_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf(ControlCenterExtraKeys.TARGET),
        ),
        OptionSpec(
            key = ControlCenterExtraKeys.HIDE_CARRIER_SIM2,
            type = OptionType.SWITCH,
            titleRes = R.string.cc_ext_hide_carrier_sim2,
            summaryRes = R.string.cc_ext_hide_carrier_sim2_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf(ControlCenterExtraKeys.TARGET),
        ),
        OptionSpec(
            key = ControlCenterExtraKeys.HIDE_CARRIER_HD,
            type = OptionType.SWITCH,
            titleRes = R.string.cc_ext_hide_carrier_hd,
            summaryRes = R.string.cc_ext_hide_carrier_hd_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf(ControlCenterExtraKeys.TARGET),
        ),
    )
}
