package cn.ianzb.hyperrefine.ui.screen.features

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.search.WebSearchPolicy
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType

internal fun browserSearchEngineEntryResIds(): List<Int> = listOf(
    R.string.search_engine_system,
    R.string.search_engine_baidu,
    R.string.search_engine_sogou,
    R.string.search_engine_bing,
    R.string.search_engine_google,
    R.string.search_engine_custom,
)

internal fun browserSearchEngineOption(
    key: String,
    targetPackages: List<String>,
    dependsOn: String,
): OptionSpec = OptionSpec(
    key = key,
    type = OptionType.DROPDOWN,
    titleRes = R.string.search_engine,
    summaryRes = R.string.search_engine_summary,
    defaultString = WebSearchPolicy.ENGINE_SYSTEM,
    entryResIds = browserSearchEngineEntryResIds(),
    entryValues = WebSearchPolicy.ENGINE_VALUES,
    targetPackages = targetPackages,
    dependsOn = dependsOn,
)

internal fun browserSearchCustomUrlOption(
    key: String,
    targetPackages: List<String>,
    dependsOn: String,
): OptionSpec = OptionSpec(
    key = key,
    type = OptionType.TEXT,
    titleRes = R.string.search_custom_url,
    summaryRes = R.string.search_custom_url_summary,
    defaultString = "",
    targetPackages = targetPackages,
    dependsOn = dependsOn,
    dependsOnValues = setOf(WebSearchPolicy.ENGINE_CUSTOM),
    textValidator = { WebSearchPolicy.isValidCustomUrl(it) },
)
