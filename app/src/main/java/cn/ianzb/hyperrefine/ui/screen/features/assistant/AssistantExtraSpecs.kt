package cn.ianzb.hyperrefine.ui.screen.features.assistant

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.assistant.AssistantExtraKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType

/** assistant 领域扩展配置项声明（key 与 Hook 侧 Keys 常量一致）。 */
internal object AssistantExtraSpecs {

    fun all(): List<OptionSpec> = listOf(
        OptionSpec(
            key = AssistantExtraKeys.DISABLE_LITE,
            type = OptionType.SWITCH,
            titleRes = R.string.ast_ext_assistant_no_lite,
            summaryRes = R.string.ast_ext_assistant_no_lite_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.miui.personalassistant"),
        ),
    )
}
