package cn.ianzb.hyperrefine.hook.sogou

/** 搜狗输入法玻璃效果的纯判定与事务规则。 */
internal data class GlassOptions(
    val enabled: Boolean,
    val blurDp: Float,
    val cornerDp: Float,
) {
    companion object {
        val Disabled = GlassOptions(false, 0f, 0f)
    }
}

internal data class GlassSignals(
    val floatMode: Boolean,
    val flxFloat: Boolean,
    val floatSplit: Boolean,
    val gameMode: Boolean,
    val inputViewType: String?,
    val officialCornerRadius: Float,
    val systemBlurEnabled: Boolean,
    val windowBlurEnabled: Boolean,
    val themeSafe: Boolean,
    val panelReady: Boolean,
    val dockedBottom: Boolean,
    val fullscreenHandwriting: Boolean,
    val probeFailed: Boolean = false,
    val pageHookMissing: Boolean = false,
)

internal data class GlassDecision(
    val allowed: Boolean,
    val blurActive: Boolean,
    val cornerActive: Boolean,
    val reason: String,
)

internal object SogouGlassPolicy {

    private val EXCLUDED_VIEW_TYPES = setOf(
        "KEYBOARD_LOADING_VIEW",
        "FLOAT_ROOT_VIEW",
        "GAME_BLANK_VIEW",
        "FANLINGXI_KEYBOARD_INITIATIVE",
        "FANLINGXI_KEYBOARD",
        "KEYBOARD_SOUOU",
        "STYLUS_BLANK_VIEW",
    )

    fun isViewTypeAllowed(type: String?): Boolean = type == null || type !in EXCLUDED_VIEW_TYPES

    fun decide(options: GlassOptions, signals: GlassSignals): GlassDecision {
        if (!options.enabled) return GlassDecision(false, false, false, "disabled")
        if (signals.probeFailed) return GlassDecision(false, false, false, "probe_failed")
        if (signals.pageHookMissing) return GlassDecision(false, false, false, "page_hook_missing")
        if (!signals.panelReady) return GlassDecision(false, false, false, "panel_unavailable")
        if (!signals.themeSafe) return GlassDecision(false, false, false, "unsafe_theme")
        if (signals.fullscreenHandwriting) return GlassDecision(false, false, false, "fullscreen_handwriting")
        if (!signals.dockedBottom) return GlassDecision(false, false, false, "not_docked_bottom")
        if (signals.floatMode || signals.flxFloat || signals.floatSplit) {
            return GlassDecision(false, false, false, "float_mode")
        }
        if (signals.gameMode) return GlassDecision(false, false, false, "game_mode")
        if (!isViewTypeAllowed(signals.inputViewType)) {
            return GlassDecision(false, false, false, "view_type:${signals.inputViewType}")
        }
        if (signals.officialCornerRadius > 0.01f) {
            return GlassDecision(false, false, false, "official_corner")
        }
        val blur = options.blurDp > 0f && signals.systemBlurEnabled && signals.windowBlurEnabled
        val corner = options.cornerDp > 0f
        return when {
            blur && corner -> GlassDecision(true, true, true, "blur_corner")
            blur -> GlassDecision(true, true, false, "blur_only")
            corner -> GlassDecision(true, false, true, "corner_only")
            else -> GlassDecision(false, false, false, "radius_zero")
        }
    }

    fun blurRadiusPx(blurDp: Float, density: Float): Int {
        if (!blurDp.isFinite() || blurDp <= 0f || !density.isFinite() || density <= 0f) return 0
        return (blurDp * density).toInt().coerceIn(1, 400)
    }

    fun cornerRadiusPx(cornerDp: Float, density: Float, panelWidth: Int, panelHeight: Int): Float {
        if (!cornerDp.isFinite() || cornerDp <= 0f || !density.isFinite() || density <= 0f) return 0f
        val limit = minOf(panelWidth / 2f, panelHeight / 2f).coerceAtLeast(0f)
        return (cornerDp * density).coerceAtMost(limit)
    }
}

/** 背景/轮廓事务的归属规则：只恢复仍由模块持有的当前值。 */
internal object GlassOwnershipPolicy {
    fun stillOwned(current: Any?, applied: Any?): Boolean =
        applied != null && current === applied

    fun shouldRestore(current: Any?, applied: Any?, active: Boolean): Boolean =
        active && stillOwned(current, applied)

    /** 当前值已不是模块写入值，说明官方已重新接管，必须重新快照。 */
    fun needsResnapshot(active: Boolean, current: Any?, applied: Any?): Boolean =
        active && !stillOwned(current, applied)

    /** 仍由模块持有的透明背景应继续留在候选集合，避免逐帧释放再接管。 */
    fun backgroundDesired(owned: Boolean, neutralizable: Boolean): Boolean = owned || neutralizable
}
