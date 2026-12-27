package cn.ianzb.hyperrefine.ui.screen.features.intentresolver

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.intentresolver.IntentResolverKeys
import cn.ianzb.hyperrefine.hook.intentresolver.ShareTargetRuleCodec
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType

/** 应用选择器分享面板配置项声明（key 与 Hook 侧 Keys 常量一致）。 */
internal object IntentResolverExtraSpecs {

    fun all(): List<OptionSpec> = listOf(
        OptionSpec(
            key = IntentResolverKeys.SHARE_PANEL_STYLE,
            type = OptionType.DROPDOWN,
            titleRes = R.string.share_panel_style,
            summaryRes = R.string.share_panel_style_summary,
            defaultString = IntentResolverKeys.STYLE_DEFAULT,
            entryResIds = listOf(
                R.string.share_panel_style_default,
                R.string.share_panel_style_aosp,
                R.string.share_panel_style_miui,
            ),
            entryValues = IntentResolverKeys.STYLE_VALUES,
            targetPackages = listOf(IntentResolverKeys.TARGET_PACKAGE),
        ),
        OptionSpec(
            key = IntentResolverKeys.RERANK_TARGETS,
            type = OptionType.DROPDOWN,
            titleRes = R.string.share_target_rerank,
            summaryRes = R.string.share_target_rerank_summary,
            defaultString = IntentResolverKeys.RERANK_DISABLED,
            entryResIds = listOf(
                R.string.share_target_rerank_disabled,
                R.string.share_target_rerank_simple,
                R.string.share_target_rerank_enhanced,
            ),
            entryValues = IntentResolverKeys.RERANK_VALUES,
            targetPackages = listOf(IntentResolverKeys.TARGET_PACKAGE),
            dependsOn = IntentResolverKeys.SHARE_PANEL_STYLE,
            dependsOnValues = setOf(
                IntentResolverKeys.STYLE_DEFAULT,
                IntentResolverKeys.STYLE_MIUI,
            ),
        ),
        OptionSpec(
            key = IntentResolverKeys.RERANK_STRICT,
            type = OptionType.SWITCH,
            titleRes = R.string.share_target_rerank_strict,
            summaryRes = R.string.share_target_rerank_strict_summary,
            defaultBoolean = false,
            targetPackages = listOf(IntentResolverKeys.TARGET_PACKAGE),
            dependsOn = IntentResolverKeys.RERANK_TARGETS,
            dependsOnValues = setOf(
                IntentResolverKeys.RERANK_SIMPLE,
                IntentResolverKeys.RERANK_ENHANCED,
            ),
        ),
        OptionSpec(
            key = IntentResolverKeys.RERANK_MAP,
            type = OptionType.TEXT,
            titleRes = R.string.share_rule_map_title,
            summaryRes = R.string.share_rule_map_summary,
            defaultString = "",
            targetPackages = listOf(IntentResolverKeys.TARGET_PACKAGE),
            textValidator = { raw -> ShareTargetRuleCodec.isValidEncoded(raw) },
        ),
    )
}
