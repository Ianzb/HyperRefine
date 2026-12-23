package cn.ianzb.hyperrefine.ui.screen.features.window

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.systemserver.SystemServerExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.freeform.FreeformExtraKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType

/** window 领域扩展配置项声明（key 与 Hook 侧 Keys 常量一致）。 */
internal object WindowExtraSpecs {

    fun all(): List<OptionSpec> = listOf(
        OptionSpec(
            key = FreeformExtraKeys.DOT_HIDE,
            type = OptionType.SWITCH,
            titleRes = R.string.win_ext_ff_dot_hide,
            summaryRes = R.string.win_ext_ff_dot_hide_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.android.systemui"),
        ),
        OptionSpec(
            key = FreeformExtraKeys.DOT_DISABLE,
            type = OptionType.SWITCH,
            titleRes = R.string.win_ext_ff_dot_disable,
            summaryRes = R.string.win_ext_ff_dot_disable_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.android.systemui"),
        ),
        OptionSpec(
            key = FreeformExtraKeys.BOTTOM_BAR_HIDE,
            type = OptionType.SWITCH,
            titleRes = R.string.win_ext_ff_bottom_bar,
            summaryRes = R.string.win_ext_ff_bottom_bar_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.android.systemui"),
        ),
        OptionSpec(
            key = SystemServerExtraKeys.FREEFORM_BLACKLIST_BYPASS,
            type = OptionType.SWITCH,
            titleRes = R.string.win_ext_ff_blacklist,
            summaryRes = R.string.win_ext_ff_blacklist_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("system"),
        ),
        OptionSpec(
            key = SystemServerExtraKeys.FREEFORM_BUBBLE,
            type = OptionType.SWITCH,
            titleRes = R.string.win_ext_ff_bubble,
            summaryRes = R.string.win_ext_ff_bubble_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("system"),
        ),
        OptionSpec(
            key = SystemServerExtraKeys.FREEFORM_MAX_STACK,
            type = OptionType.SWITCH,
            titleRes = R.string.win_ext_ff_max_stack,
            summaryRes = R.string.win_ext_ff_max_stack_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("system"),
        ),
        OptionSpec(
            key = SystemServerExtraKeys.FREEFORM_PIN_FOREGROUND,
            type = OptionType.SWITCH,
            titleRes = R.string.win_ext_ff_pin_fg,
            summaryRes = R.string.win_ext_ff_pin_fg_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("system"),
        ),
    )
}
