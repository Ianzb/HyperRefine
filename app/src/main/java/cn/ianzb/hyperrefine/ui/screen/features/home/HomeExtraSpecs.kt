package cn.ianzb.hyperrefine.ui.screen.features.home

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.home.HomeExtraKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType

/** home 领域扩展配置项声明（key 与 Hook 侧 Keys 常量一致）。 */
internal object HomeExtraSpecs {

    fun all(): List<OptionSpec> = listOf(
        OptionSpec(
            key = HomeExtraKeys.ALLOW_ROTATION,
            type = OptionType.SWITCH,
            titleRes = R.string.hme_ext_home_rotation,
            summaryRes = R.string.hme_ext_home_rotation_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.miui.home"),
        ),
        OptionSpec(
            key = HomeExtraKeys.APPEARANCE,
            type = OptionType.DROPDOWN,
            titleRes = R.string.hme_ext_home_appearance,
            summaryRes = R.string.hme_ext_home_appearance_summary,
            defaultString = "follow",
            entryResIds = listOf(R.string.hme_ext_home_appearance_opt_0, R.string.hme_ext_home_appearance_opt_1, R.string.hme_ext_home_appearance_opt_2),
            entryValues = listOf(HomeExtraKeys.APPEARANCE_FOLLOW, HomeExtraKeys.APPEARANCE_LIGHT, HomeExtraKeys.APPEARANCE_DARK),
            targetPackages = listOf("com.miui.home"),
        ),
    )
}
