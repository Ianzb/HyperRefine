package cn.ianzb.hyperrefine.ui.screen.features.systemui

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.systemui.power.PowerMenuKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType

/** 系统界面「界面外观 → 电源菜单」配置项声明。 */
internal object PowerMenuSpecs {

    fun all(): List<OptionSpec> = listOf(
        OptionSpec(
            key = PowerMenuKeys.MULTI_FUNCTION,
            type = OptionType.SWITCH,
            titleRes = R.string.power_menu_multi_function,
            summaryRes = R.string.power_menu_multi_function_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf(PowerMenuKeys.TARGET),
        ),
    )
}
