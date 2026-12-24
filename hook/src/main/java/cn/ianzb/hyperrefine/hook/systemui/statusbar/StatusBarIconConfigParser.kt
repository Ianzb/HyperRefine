package cn.ianzb.hyperrefine.hook.systemui.statusbar

/** 配置读取源抽象：Hook 侧读取远程偏好，App 侧读取 ConfigState，共享同一套解析规则。 */
interface StatusBarIconPrefsSource {
    fun getBoolean(key: String, defaultValue: Boolean): Boolean
    fun getString(key: String, defaultValue: String? = null): String?
    fun getFloat(key: String, defaultValue: Float): Float
    fun getIntFlexible(key: String, defaultValue: Int): Int
}

/** 把扁平偏好解析为运行时/预览完全一致的组件配置，包含旧键迁移与范围夹取。 */
object StatusBarIconConfigParser {

    private val CC_ONLY_DISPLAYS = setOf(
        StatusBarIconMode.CC_ONLY_SHOW.value,
        StatusBarIconMode.CC_ONLY_HIDE.value,
    )
    private val CC_ONLY_MODES = setOf(
        StatusBarIconMode.CC_ONLY_SHOW,
        StatusBarIconMode.CC_ONLY_HIDE,
    )
    private val SPEED_STYLES = setOf("system", "number_only", "single_line", "dual_line")
    private val SPEED_ARROW_STYLES = setOf("arrow", "triangle", "none")
    private val SPEED_ARROW_POSITIONS = setOf("left", "right")
    private val SPEED_UNIT_STYLES = setOf("k", "kb", "kbit", "kbit_s", "kb_s", "none")

    fun parseOrder(source: StatusBarIconPrefsSource): List<String> =
        source.getString(StatusBarIconKeys.ORDER, "")
            .orEmpty()
            .split(',')
            .map(String::trim)
            .filter { it.isNotEmpty() && StatusBarIconRegistry.byId(it) != null }

    fun parseComponent(id: String, source: StatusBarIconPrefsSource): StatusBarIconComponentConfig {
        val fallback = StatusBarIconComponentConfig()
        val recommendedWeight = StatusBarIconRegistry.recommendedFontWeight(id)
        val storedWeight = source.getIntFlexible(
            StatusBarIconKeys.fontWeight(id),
            recommendedWeight,
        )
        val rawDisplay = source.getString(StatusBarIconKeys.display(id), "").orEmpty().trim()
        // 左侧图标没有独立的控制中心宿主；旧的 CC_ONLY 值要归一化掉。
        val display = if (!StatusBarIconRegistry.supportsControlCenterDisplay(id) &&
            rawDisplay in CC_ONLY_DISPLAYS
        ) {
            ""
        } else {
            rawDisplay
        }
        val storedMode = StatusBarIconMode.from(
            source.getString(StatusBarIconKeys.mode(id), fallback.mode.value),
        )
        val rawSpeedFontSize = source.getFloat(
            StatusBarIconKeys.speedFontSize(id),
            fallback.speedFontSize,
        ).coerceIn(0f, 24f)
        // 旧版本网速字号没有独立开关；已有字号值视为开启，保留用户设置。
        val fontSizeEnabled = if (id == StatusBarIconRegistry.NETWORK_SPEED) {
            source.getBoolean(
                StatusBarIconKeys.fontSizeEnabled(id),
                rawSpeedFontSize > 0f,
            )
        } else {
            source.getBoolean(
                StatusBarIconKeys.fontSizeEnabled(id),
                fallback.fontSizeEnabled,
            )
        }
        val mode = if (!StatusBarIconRegistry.supportsControlCenterDisplay(id) &&
            storedMode in CC_ONLY_MODES
        ) {
            StatusBarIconMode.SYSTEM
        } else {
            // display 是唯一可写入口；旧 mode 只在 display 为空时参与迁移。
            normalizedMode(display, storedMode)
        }
        val speedDualArrowStyle = run {
            val stored = source.getString(
                StatusBarIconKeys.speedDualArrowStyle(id),
                "",
            ).orEmpty()
            when {
                stored in SPEED_ARROW_STYLES -> stored
                // 旧版只有“显示箭头”开关；未写新键时按旧值迁移。
                source.getBoolean(StatusBarIconKeys.speedDualArrows(id), true) -> "arrow"
                else -> "none"
            }
        }
        val speedUnitStyle = run {
            val stored = source.getString(
                StatusBarIconKeys.speedUnitStyle(id),
                "",
            ).orEmpty()
            when {
                stored in SPEED_UNIT_STYLES -> stored
                // 旧版「显示单位」开关已移除；未迁移前仍按旧值隐藏单位。
                !source.getBoolean(StatusBarIconKeys.speedShowUnit(id), true) -> "none"
                else -> fallback.speedUnitStyle
            }
        }
        return StatusBarIconComponentConfig(
            display = display,
            mode = mode,
            condition = StatusBarIconCondition.from(
                source.getString(StatusBarIconKeys.condition(id), fallback.condition.value),
            ),
            logic = StatusBarIconLogic.from(
                source.getString(StatusBarIconKeys.logic(id), fallback.logic.value),
            ),
            alarmWithin = source.getIntFlexible(
                StatusBarIconKeys.alarmWithin(id),
                fallback.alarmWithin,
            ).coerceIn(0, 72),
            fontWeightEnabled = source.getBoolean(
                StatusBarIconKeys.fontWeightEnabled(id),
                fallback.fontWeightEnabled,
            ),
            fontSizeEnabled = fontSizeEnabled,
            offsetY = source.getFloat(
                StatusBarIconKeys.offsetY(id),
                fallback.offsetY,
            ).coerceIn(-24f, 24f),
            gapStart = source.getFloat(
                StatusBarIconKeys.gapStart(id),
                fallback.gapStart,
            ).coerceIn(-16f, 32f),
            gapEnd = source.getFloat(
                StatusBarIconKeys.gapEnd(id),
                fallback.gapEnd,
            ).coerceIn(-16f, 32f),
            scale = source.getFloat(
                StatusBarIconKeys.scale(id),
                fallback.scale,
            ).coerceIn(0.3f, 3f),
            alpha = source.getFloat(
                StatusBarIconKeys.alpha(id),
                fallback.alpha,
            ).coerceIn(0f, 1f),
            align = source.getString(
                StatusBarIconKeys.align(id),
                fallback.align,
            )?.takeIf { it in ALIGNS } ?: fallback.align,
            fontWeight = if (storedWeight in 100..900) storedWeight else recommendedWeight,
            fontSize = source.getFloat(
                StatusBarIconKeys.fontSize(id),
                StatusBarIconRegistry.recommendedFontSizeFloat(id),
            ).coerceIn(minFontSize(id), maxFontSize(id)),
            speedStyle = (source.getString(
                StatusBarIconKeys.speedStyle(id),
                fallback.speedStyle,
            ) ?: fallback.speedStyle).takeIf { it in SPEED_STYLES } ?: fallback.speedStyle,
            speedFontSize = rawSpeedFontSize,
            speedRowGap = source.getFloat(
                StatusBarIconKeys.speedRowGap(id),
                fallback.speedRowGap,
            ).coerceIn(-4f, 12f),
            speedDualArrowStyle = speedDualArrowStyle,
            speedDualArrowPosition = (source.getString(
                StatusBarIconKeys.speedDualArrowPosition(id),
                fallback.speedDualArrowPosition,
            ) ?: fallback.speedDualArrowPosition).takeIf { it in SPEED_ARROW_POSITIONS }
                ?: fallback.speedDualArrowPosition,
            speedDualUploadFirst = source.getBoolean(
                StatusBarIconKeys.speedDualUploadFirst(id),
                fallback.speedDualUploadFirst,
            ),
            speedUnitStyle = speedUnitStyle,
            speedSlowHide = source.getBoolean(
                StatusBarIconKeys.speedSlowHide(id),
                fallback.speedSlowHide,
            ),
            speedSlowThreshold = source.getIntFlexible(
                StatusBarIconKeys.speedSlowThreshold(id),
                fallback.speedSlowThreshold,
            ).coerceIn(0, 10_240),
            maxNotifications = source.getIntFlexible(
                StatusBarIconKeys.maxNotifications(id),
                fallback.maxNotifications,
            ).coerceIn(1, 16),
            notificationMultiDot = source.getBoolean(
                StatusBarIconKeys.notificationMultiDot(id),
                fallback.notificationMultiDot,
            ),
            standalone = source.getBoolean(
                StatusBarIconKeys.standalone(id),
                fallback.standalone,
            ),
            subscriptSize = source.getFloat(
                StatusBarIconKeys.subscriptSize(id),
                fallback.subscriptSize,
            ).coerceIn(MobileTypePolicy.MIN_SUBSCRIPT_SIZE, MobileTypePolicy.MAX_SUBSCRIPT_SIZE),
            subscriptDrop = source.getFloat(
                StatusBarIconKeys.subscriptDrop(id),
                fallback.subscriptDrop,
            ).coerceIn(MobileTypePolicy.MIN_SUBSCRIPT_DROP, MobileTypePolicy.MAX_SUBSCRIPT_DROP),
            gaRightMargin = source.getFloat(
                StatusBarIconKeys.gaRightMargin(id),
                fallback.gaRightMargin,
            ).coerceIn(
                MobileTypePolicy.MIN_GA_RIGHT_MARGIN,
                MobileTypePolicy.MAX_GA_RIGHT_MARGIN,
            ),
        )
    }

    private fun minFontSize(id: String): Float =
        if (id == StatusBarIconRegistry.MOBILE_TYPE) MobileTypePolicy.MIN_FONT_SIZE else 8f

    private fun maxFontSize(id: String): Float =
        if (id == StatusBarIconRegistry.MOBILE_TYPE) MobileTypePolicy.MAX_FONT_SIZE else 32f

    private val ALIGNS = setOf("system", "start", "center", "end")
}
