package cn.ianzb.hyperrefine.ui.component.statusbar

import androidx.compose.ui.graphics.Color
import cn.ianzb.hyperrefine.hook.device.DeviceType
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconComponent
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconComponentConfig
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconCondition
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconDisplayPolicy
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconFormatPolicy
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconMode
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry
import kotlin.math.roundToInt

internal const val STATUS_BAR_PREVIEW_TIME = "12:30"
internal const val STATUS_BAR_PREVIEW_DATE = "10/24"
internal const val STATUS_BAR_PREVIEW_BATTERY_LEVEL = 0.72f

/** 预览条可切换的模拟状态，用于验证不同显示条件的组合结果。 */
internal data class StatusBarPreviewConditions(
    val connected: Boolean = true,
    val enabled: Boolean = true,
    val dataOn: Boolean = true,
    val charging: Boolean = false,
    val traffic: Boolean = true,
    val privacyActive: Boolean = false,
    val hasNotifications: Boolean = true,
    val alarmWithin: Boolean = true,
)

/** 预览环境约束：设备形态与系统原生状态不满足时，预览同样不显示对应组件。 */
internal data class StatusBarPreviewEnvironment(
    val deviceType: DeviceType = DeviceType.PHONE,
    val networkSpeedEnabled: Boolean = false,
)

internal fun previewConditionResult(
    condition: StatusBarIconCondition,
    conditions: StatusBarPreviewConditions = StatusBarPreviewConditions(),
): Boolean = when (condition) {
    StatusBarIconCondition.NONE -> true
    StatusBarIconCondition.CONNECTED -> conditions.connected
    StatusBarIconCondition.DISCONNECTED -> !conditions.connected
    StatusBarIconCondition.ENABLED -> conditions.enabled
    StatusBarIconCondition.DISABLED -> !conditions.enabled
    StatusBarIconCondition.DATA_ON -> conditions.dataOn
    StatusBarIconCondition.DATA_OFF -> !conditions.dataOn
    StatusBarIconCondition.ALARM_WITHIN -> conditions.alarmWithin
    StatusBarIconCondition.NO_ALARM -> !conditions.alarmWithin
    StatusBarIconCondition.CHARGING -> conditions.charging
    StatusBarIconCondition.NOT_CHARGING -> !conditions.charging
    StatusBarIconCondition.TRAFFIC -> conditions.traffic
    StatusBarIconCondition.NO_TRAFFIC -> !conditions.traffic
    StatusBarIconCondition.HAS_NOTIFICATIONS -> conditions.hasNotifications
    StatusBarIconCondition.NO_NOTIFICATIONS -> !conditions.hasNotifications
}

internal fun isStatusBarPreviewVisible(
    component: StatusBarIconComponent,
    config: StatusBarIconComponentConfig,
    conditions: StatusBarPreviewConditions = StatusBarPreviewConditions(),
    environment: StatusBarPreviewEnvironment = StatusBarPreviewEnvironment(),
): Boolean {
    if (component.id == StatusBarIconRegistry.MOBILE_TYPE && !config.standalone) return false
    if (component.id == StatusBarIconRegistry.PAD_CLOCK &&
        environment.deviceType != DeviceType.PAD &&
        environment.deviceType != DeviceType.FOLD
    ) {
        return false
    }
    if (component.id == StatusBarIconRegistry.NETWORK_SPEED &&
        !environment.networkSpeedEnabled
    ) {
        return false
    }
    val display = StatusBarIconDisplayPolicy.effectiveDisplay(component, config)
    // 原生默认屏蔽的 slot 在系统默认与仅控制中心隐藏时保持状态栏不可见，始终显示或条件命中才覆盖。
    if (StatusBarIconDisplayPolicy.isBlockedByNativeDefault(component) &&
        (display == StatusBarIconMode.SYSTEM.value ||
            display == StatusBarIconMode.CC_ONLY_HIDE.value)
    ) {
        return false
    }
    // 手机原生状态栏默认隐藏运营商名称，系统默认模式预览同样隐藏；显式始终显示或条件模式以配置为准。
    if (component.id == StatusBarIconRegistry.OPERATOR &&
        display == StatusBarIconMode.SYSTEM.value
    ) {
        return false
    }
    // 隐私提示由系统根据相机、麦克风、定位等使用状态提供，系统默认模式下按模拟的隐私使用状态决定。
    if (component.id == StatusBarIconRegistry.PRIVACY &&
        display == StatusBarIconMode.SYSTEM.value &&
        !conditions.privacyActive
    ) {
        return false
    }
    val hidden = StatusBarIconDisplayPolicy.hiddenFor(
        display = display,
        centerHost = false,
        conditionResult = { condition, _ -> previewConditionResult(condition, conditions) },
        alarmWithinHours = config.alarmWithin,
    )
    if (hidden) return false
    if (component.id == StatusBarIconRegistry.NETWORK_SPEED &&
        !conditions.traffic &&
        config.speedSlowHide &&
        config.speedSlowThreshold > 0
    ) {
        return false
    }
    return true
}

internal fun statusBarPreviewTextSize(
    componentId: String,
    config: StatusBarIconComponentConfig,
): Float {
    val defaultSize = StatusBarIconRegistry.recommendedFontSizeFloat(componentId)
    val size = when {
        componentId == StatusBarIconRegistry.NETWORK_SPEED &&
            config.speedStyle == "single_line" &&
            (!config.fontSizeEnabled || config.speedFontSize <= 0f) ->
            defaultSize * 2f
        componentId == StatusBarIconRegistry.NETWORK_SPEED && config.fontSizeEnabled &&
            config.speedFontSize > 0f -> config.speedFontSize
        config.fontSizeEnabled && config.fontSize > 0f -> config.fontSize
        else -> defaultSize
    }
    return size.coerceIn(6f, 36f)
}

internal fun clockPreviewText(componentId: String, customEnabled: Boolean, pattern: String): String {
    val fallback = if (componentId == StatusBarIconRegistry.PAD_CLOCK) {
        STATUS_BAR_PREVIEW_DATE
    } else {
        STATUS_BAR_PREVIEW_TIME
    }
    if (!customEnabled) return fallback
    return StatusBarIconFormatPolicy.formatClockSample(pattern, fallback)
}

internal fun networkSpeedPreviewLines(
    config: StatusBarIconComponentConfig,
    active: Boolean = true,
): List<String> = StatusBarIconFormatPolicy.networkSpeedPreviewLines(config, active)

internal data class StatusBarPreviewInsets(
    val startDp: Float,
    val endDp: Float,
    val shiftXDp: Float,
)

/** 预览条单个图标的间距偏移：正间距扩边距、负间距通过位移收紧，与运行时配置范围一致。 */
internal fun statusBarPreviewInsets(
    config: StatusBarIconComponentConfig,
    gaRightMargin: Float = 0f,
): StatusBarPreviewInsets {
    val gapStart = config.gapStart.coerceIn(-16f, 32f)
    val gapEnd = (config.gapEnd.coerceIn(-16f, 32f) + gaRightMargin).coerceIn(-16f, 32f)
    return StatusBarPreviewInsets(
        startDp = maxOf(0f, gapStart),
        endDp = maxOf(0f, gapEnd),
        shiftXDp = (gapStart - gapEnd) / 2f,
    )
}

internal data class StatusBarPreviewCutoutRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

internal data class StatusBarPreviewCutoutShape(
    val leftFraction: Float,
    val widthFraction: Float,
    val topDp: Float,
    val heightDp: Float,
)

internal data class StatusBarPreviewCutout(
    val shapes: List<StatusBarPreviewCutoutShape>,
)

internal data class StatusBarPreviewCutoutScale(
    val x: Float,
    val y: Float,
)

internal data class StatusBarPreviewCutoutSpan(
    val startFraction: Float,
    val endFraction: Float,
) {
    val widthFraction: Float
        get() = (endFraction - startFraction).coerceAtLeast(0f)
}

/**
 * 将窗口顶部挖孔的像素边界转换为相对屏幕宽度的比例与 dp 高度。
 * 只接受顶部区域的挖孔，底部或侧边区域不影响状态栏预览；多个挖孔分别保留，不合并。
 */
internal fun statusBarPreviewCutout(
    windowWidthPx: Int,
    windowHeightPx: Int,
    rects: List<StatusBarPreviewCutoutRect>,
    density: Float,
): StatusBarPreviewCutout? {
    if (windowWidthPx <= 0 || windowHeightPx <= 0 || density <= 0f) return null
    val topBand = windowHeightPx / 4
    val shapes = rects.mapNotNull { rect ->
        if (rect.right <= rect.left || rect.bottom <= rect.top) return@mapNotNull null
        if (rect.bottom <= 0 || rect.top >= topBand || rect.bottom > topBand) return@mapNotNull null
        val clampedLeft = rect.left.coerceIn(0, windowWidthPx)
        val clampedRight = rect.right.coerceIn(0, windowWidthPx)
        val width = clampedRight - clampedLeft
        if (width <= 0) return@mapNotNull null
        val clampedTop = rect.top.coerceAtLeast(0)
        val clampedBottom = rect.bottom.coerceAtMost(windowHeightPx)
        val height = (clampedBottom - clampedTop).coerceAtLeast(1)
        StatusBarPreviewCutoutShape(
            leftFraction = clampedLeft.toFloat() / windowWidthPx,
            widthFraction = width.toFloat() / windowWidthPx,
            topDp = clampedTop / density,
            heightDp = height / density,
        )
    }.sortedBy { it.leftFraction }
    if (shapes.isEmpty()) return null
    return StatusBarPreviewCutout(shapes)
}

/** 挖孔路径按预览宽度与窗口宽度计算统一缩放，横向和纵向使用同一比例以保持原始宽高比。 */
internal fun statusBarPreviewCutoutScale(
    previewWidthPx: Float,
    windowWidthPx: Int,
): StatusBarPreviewCutoutScale? {
    if (previewWidthPx <= 0f || windowWidthPx <= 0) return null
    val scale = previewWidthPx / windowWidthPx.toFloat()
    return StatusBarPreviewCutoutScale(scale, scale)
}

/**
 * 将多个挖孔各自作为独立禁区，返回挖孔之间的可用横向区间。
 * 仅重叠或首尾相接的挖孔会合并禁区，不相邻的挖孔之间保留可用区间。
 */
internal fun statusBarPreviewCutoutFreeSpans(
    cutout: StatusBarPreviewCutout?,
): List<StatusBarPreviewCutoutSpan> {
    if (cutout == null || cutout.shapes.isEmpty()) {
        return listOf(StatusBarPreviewCutoutSpan(0f, 1f))
    }
    val occupied = cutout.shapes.mapNotNull { shape ->
        val start = shape.leftFraction.coerceIn(0f, 1f)
        val end = (shape.leftFraction + shape.widthFraction).coerceIn(0f, 1f)
        if (end > start) start to end else null
    }.sortedBy { it.first }
    if (occupied.isEmpty()) return listOf(StatusBarPreviewCutoutSpan(0f, 1f))
    val merged = mutableListOf<Pair<Float, Float>>()
    for ((start, end) in occupied) {
        val last = merged.lastOrNull()
        if (last != null && start <= last.second) {
            merged[merged.lastIndex] = last.first to maxOf(last.second, end)
        } else {
            merged += start to end
        }
    }
    val spans = mutableListOf<StatusBarPreviewCutoutSpan>()
    var cursor = 0f
    for ((start, end) in merged) {
        if (start > cursor) spans += StatusBarPreviewCutoutSpan(cursor, start)
        cursor = maxOf(cursor, end)
    }
    if (cursor < 1f) spans += StatusBarPreviewCutoutSpan(cursor, 1f)
    return spans
}

/**
 * 在挖孔之间的多个可用区间内从左到右分配图标位置。
 * 当前区间放不下时跳到下一个可用区间，无法容纳的返回 null。
 */
internal fun statusBarPreviewItemPositions(
    itemWidths: List<Float>,
    spans: List<StatusBarPreviewCutoutSpan>,
    containerWidthPx: Float,
    startPaddingPx: Float,
    spacingPx: Float,
): List<Float?> {
    if (itemWidths.isEmpty()) return emptyList()
    val ranges = if (containerWidthPx <= 0f) {
        emptyList()
    } else {
        spans.mapNotNull { span ->
            val start = span.startFraction.coerceIn(0f, 1f) * containerWidthPx
            val end = span.endFraction.coerceIn(0f, 1f) * containerWidthPx
            if (end > start) start to end else null
        }
    }
    if (ranges.isEmpty()) return List(itemWidths.size) { null }
    val positions = ArrayList<Float?>(itemWidths.size)
    var spanIndex = 0
    var cursor = ranges[0].first + startPaddingPx.coerceAtLeast(0f)
    for (width in itemWidths) {
        var placed: Float? = null
        while (spanIndex < ranges.size) {
            val (spanStart, spanEnd) = ranges[spanIndex]
            val candidate = maxOf(cursor, spanStart)
            if (candidate + width <= spanEnd + 0.5f) {
                placed = candidate
                cursor = candidate + width + spacingPx
                break
            }
            spanIndex++
            if (spanIndex < ranges.size) cursor = ranges[spanIndex].first
        }
        positions += placed
        if (placed == null) {
            while (positions.size < itemWidths.size) positions += null
            break
        }
    }
    return positions
}

internal data class StatusBarPreviewMetrics(
    val barHeightDp: Float,
    val iconSizeDp: Float,
    val horizontalPaddingDp: Float,
    val endPaddingDp: Float,
    val groupSpacingDp: Float,
    val cutout: StatusBarPreviewCutout? = null,
)

/** 按 HyperOS 4 原生状态栏资源档位与设备实际挖孔给出预览布局。 */
internal fun statusBarPreviewMetrics(
    smallestScreenWidthDp: Int,
    deviceType: DeviceType = DeviceType.PHONE,
    cutout: StatusBarPreviewCutout? = null,
): StatusBarPreviewMetrics {
    val tabletLike = deviceType != DeviceType.PHONE || smallestScreenWidthDp >= 600
    val base = when {
        smallestScreenWidthDp >= 1900 -> StatusBarPreviewMetrics(
            barHeightDp = 48f,
            iconSizeDp = 30f,
            horizontalPaddingDp = 8f,
            endPaddingDp = 8f,
            groupSpacingDp = 0f,
        )
        smallestScreenWidthDp >= 1500 -> StatusBarPreviewMetrics(
            barHeightDp = 36f,
            iconSizeDp = 22.5f,
            horizontalPaddingDp = 6f,
            endPaddingDp = 6f,
            groupSpacingDp = 0f,
        )
        tabletLike -> StatusBarPreviewMetrics(
            barHeightDp = 24f,
            iconSizeDp = 13f,
            horizontalPaddingDp = 6f,
            endPaddingDp = 8f,
            groupSpacingDp = 0f,
        )
        else -> StatusBarPreviewMetrics(
            barHeightDp = 24f,
            iconSizeDp = 13f,
            horizontalPaddingDp = 4f,
            endPaddingDp = 4f,
            groupSpacingDp = 0f,
        )
    }
    return base.copy(cutout = cutout)
}

internal data class StatusBarPreviewColors(
    val isDark: Boolean,
    val content: Color,
    val highlight: Color,
    val cutout: Color,
    val backgroundStart: Color,
    val backgroundMiddle: Color,
    val backgroundEnd: Color,
    val tileAlpha: Float,
)

internal fun statusBarPreviewColors(dark: Boolean): StatusBarPreviewColors =
    if (dark) {
        StatusBarPreviewColors(
            isDark = true,
            content = Color(0xFFF2F4F8),
            highlight = Color(0x33F2F4F8),
            cutout = Color(0xFF05070A),
            backgroundStart = Color(0xFF0C111A),
            backgroundMiddle = Color(0xFF1B2333),
            backgroundEnd = Color(0xFF0F1622),
            tileAlpha = 0.16f,
        )
    } else {
        StatusBarPreviewColors(
            isDark = false,
            content = Color(0xFF1A1C1E),
            highlight = Color(0x261A1C1E),
            cutout = Color(0xFF17191C),
            backgroundStart = Color(0xFFDCE8F7),
            backgroundMiddle = Color(0xFFF3E9DD),
            backgroundEnd = Color(0xFFE5E8F8),
            tileAlpha = 0.10f,
        )
    }

/**
 * 将预览资源中固定浅色底/深色图形的灰度像素着色为当前预览前景色。
 * 彩色或纯白图案保持原样，只改变灰阶图标的颜色与底板透明度。
 */
internal fun tintStatusBarPreviewPixel(pixel: Int, contentArgb: Int, tileAlpha: Float): Int {
    val alpha = (pixel ushr 24) and 0xFF
    if (alpha == 0) return 0
    val r = (pixel ushr 16) and 0xFF
    val g = (pixel ushr 8) and 0xFF
    val b = pixel and 0xFF
    if (maxOf(r, g, b) - minOf(r, g, b) > 8) return pixel
    val lum = (r * 30 + g * 59 + b * 11) / 100
    if (lum < 40 || lum > 245) return pixel
    val glyph = ((230f - lum) / (230f - 57f)).coerceIn(0f, 1f)
    val clampedTile = tileAlpha.coerceIn(0f, 1f)
    val coverage = clampedTile + (1f - clampedTile) * glyph
    val outAlpha = ((alpha / 255f) * coverage * 255f).roundToInt().coerceIn(0, 255)
    return (outAlpha shl 24) or (contentArgb and 0x00FFFFFF)
}
