package cn.ianzb.hyperrefine.ui.screen.features.display

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.misettings.MiSettingsExtraKeys
import cn.ianzb.hyperrefine.hook.systemserver.SystemServerExtraKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType

/** display 领域扩展配置项声明（key 与 Hook 侧 Keys 常量一致）。 */
internal object DisplayExtraSpecs {

    fun all(): List<OptionSpec> = listOf(
        OptionSpec(
            key = SystemServerExtraKeys.ALLOW_ALL_ROTATIONS,
            type = OptionType.SWITCH,
            titleRes = R.string.dsp_ext_all_rotations,
            summaryRes = R.string.dsp_ext_all_rotations_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("system"),
        ),
        OptionSpec(
            key = SystemServerExtraKeys.FORCE_DARK_ALL_APPS,
            type = OptionType.SWITCH,
            titleRes = R.string.dsp_ext_force_dark_all,
            summaryRes = R.string.dsp_ext_force_dark_all_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("system"),
        ),
        OptionSpec(
            key = SystemServerExtraKeys.DISABLE_GLOBAL_WATERMARK,
            type = OptionType.SWITCH,
            titleRes = R.string.dsp_ext_global_watermark,
            summaryRes = R.string.dsp_ext_global_watermark_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("system"),
        ),
        OptionSpec(
            key = SystemServerExtraKeys.ALLOW_SCREEN_CAPTURE,
            type = OptionType.SWITCH,
            titleRes = R.string.dsp_ext_allow_screenshots,
            summaryRes = R.string.dsp_ext_allow_screenshots_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("system"),
        ),
        OptionSpec(
            key = MiSettingsExtraKeys.CUSTOM_REFRESH_RATE,
            type = OptionType.SWITCH,
            titleRes = R.string.dsp_ext_miset_refresh,
            summaryRes = R.string.dsp_ext_miset_refresh_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.xiaomi.misettings"),
        ),
    )
}
