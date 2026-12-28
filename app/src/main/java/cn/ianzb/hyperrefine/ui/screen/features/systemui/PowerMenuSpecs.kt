package cn.ianzb.hyperrefine.ui.screen.features.systemui

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.systemui.power.PowerMenuKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType
import cn.ianzb.hyperrefine.ui.screen.features.KEY_POWER_MENU

/** 系统界面「电源菜单」配置项声明。 */
internal object PowerMenuSpecs {

    fun all(): List<OptionSpec> = listOf(
        OptionSpec(
            key = KEY_POWER_MENU,
            type = OptionType.ARROW,
            titleRes = R.string.feature_power_menu,
        ),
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
