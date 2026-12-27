package cn.ianzb.hyperrefine.hook.intentresolver

/** 应用选择器（`com.android.intentresolver`）分享面板相关配置键与取值。 */
object IntentResolverKeys {
    const val TARGET_PACKAGE = "com.android.intentresolver"

    const val SHARE_PANEL_STYLE = "intent_resolver_share_panel_style"
    const val STYLE_DEFAULT = "0"
    const val STYLE_AOSP = "1"
    const val STYLE_MIUI = "2"
    val STYLE_VALUES: List<String> = listOf(STYLE_DEFAULT, STYLE_AOSP, STYLE_MIUI)

    const val RERANK_TARGETS = "intent_resolver_rerank_targets"
    const val RERANK_DISABLED = "0"
    const val RERANK_SIMPLE = "1"
    const val RERANK_ENHANCED = "2"
    val RERANK_VALUES: List<String> = listOf(RERANK_DISABLED, RERANK_SIMPLE, RERANK_ENHANCED)

    const val RERANK_STRICT = "intent_resolver_rerank_targets_strict"
    const val RERANK_MAP = "intent_resolver_rerank_targets_map"
}
