package cn.ianzb.hyperrefine.hook.systemui.statusbar

/** 移动网络类型独立文字与系统蜂窝类型显示共用的纯策略。 */
object MobileTypePolicy {
    const val SLOT = "mobile_type"
    const val DEFAULT_FONT_SIZE = 13.5f
    const val DEFAULT_FONT_WEIGHT = 400
    const val DEFAULT_SUBSCRIPT_SIZE = 11f
    const val DEFAULT_SUBSCRIPT_DROP = 3.5f
    const val DEFAULT_GA_RIGHT_MARGIN = 0f
    const val MIN_FONT_SIZE = 9f
    const val MAX_FONT_SIZE = 20f
    const val MIN_SUBSCRIPT_SIZE = 4f
    const val MAX_SUBSCRIPT_SIZE = 15f
    const val MIN_SUBSCRIPT_DROP = 0f
    const val MAX_SUBSCRIPT_DROP = 10f
    const val MIN_GA_RIGHT_MARGIN = -5f
    const val MAX_GA_RIGHT_MARGIN = 5f

    fun isGaText(text: String): Boolean =
        text.length >= 3 && text.endsWith("GA", ignoreCase = true)

    /** 5GA/4GA 末位 A 作为下标绘制；其余文本返回 null。 */
    fun splitSubscript(text: String): Pair<String, String>? =
        if (isGaText(text)) text.dropLast(1) to text.takeLast(1) else null

    fun effectiveFontSize(config: StatusBarIconComponentConfig): Float =
        if (config.fontSizeEnabled && config.fontSize > 0f) {
            config.fontSize.coerceIn(MIN_FONT_SIZE, MAX_FONT_SIZE)
        } else {
            DEFAULT_FONT_SIZE
        }

    fun effectiveFontWeight(config: StatusBarIconComponentConfig): Int =
        if (config.fontWeightEnabled && config.fontWeight in 100..900) {
            config.fontWeight
        } else {
            DEFAULT_FONT_WEIGHT
        }

    fun effectiveSubscriptSize(config: StatusBarIconComponentConfig): Float =
        config.subscriptSize.coerceIn(MIN_SUBSCRIPT_SIZE, MAX_SUBSCRIPT_SIZE)

    fun effectiveSubscriptDrop(config: StatusBarIconComponentConfig): Float =
        config.subscriptDrop.coerceIn(MIN_SUBSCRIPT_DROP, MAX_SUBSCRIPT_DROP)

    fun effectiveGaRightMargin(config: StatusBarIconComponentConfig): Float =
        config.gaRightMargin.coerceIn(MIN_GA_RIGHT_MARGIN, MAX_GA_RIGHT_MARGIN)
}
