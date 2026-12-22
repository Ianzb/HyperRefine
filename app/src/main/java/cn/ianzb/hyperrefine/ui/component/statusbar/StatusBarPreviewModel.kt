package cn.ianzb.hyperrefine.ui.component.statusbar

import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconComponent
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconComponentConfig
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconMode
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone

internal const val STATUS_BAR_PREVIEW_TIME = "12:30"
internal const val STATUS_BAR_PREVIEW_DATE = "10/24"

internal fun isStatusBarPreviewVisible(
    component: StatusBarIconComponent,
    config: StatusBarIconComponentConfig,
): Boolean = when (effectiveDisplay(component, config)) {
    StatusBarIconMode.HIDDEN.value,
    StatusBarIconMode.CC_ONLY_SHOW.value,
    -> false
    else -> true
}

internal fun statusBarPreviewTextSize(
    componentId: String,
    config: StatusBarIconComponentConfig,
): Float {
    val defaultSize = StatusBarIconRegistry.recommendedFontSize(componentId).toFloat()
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
    if (pattern.isBlank()) return fallback
    return runCatching {
        val timeZone = TimeZone.getTimeZone("UTC")
        val sample = GregorianCalendar(timeZone, Locale.getDefault()).apply {
            set(2026, Calendar.OCTOBER, 24, 12, 30, 45)
            set(Calendar.MILLISECOND, 0)
        }.time
        SimpleDateFormat(pattern, Locale.getDefault()).apply {
            this.timeZone = timeZone
        }.format(sample)
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: fallback
}

internal fun networkSpeedPreviewLines(config: StatusBarIconComponentConfig): List<String> {
    val down = formatSpeedSample("1.23", scale = 2, config = config, separator = " ")
    val up = formatSpeedSample("856", scale = 1, config = config, separator = " ")
    return when (config.speedStyle) {
        "number_only" -> listOf("1.23")
        "single_line" -> listOf(
            formatSpeedSample("1.23", scale = 2, config = config, separator = ""),
        )
        "dual_line" -> {
            val downLine = decorateSpeedSample(down, config, upload = false)
            val upLine = decorateSpeedSample(up, config, upload = true)
            if (config.speedDualUploadFirst) listOf(upLine, downLine) else listOf(downLine, upLine)
        }
        else -> listOf(down)
    }
}

private fun formatSpeedSample(
    number: String,
    scale: Int,
    config: StatusBarIconComponentConfig,
    separator: String,
): String {
    val label = speedUnitLabel(config.speedUnitStyle, scale)
    return if (label.isEmpty()) number else "$number$separator$label"
}

private fun speedUnitLabel(style: String, scale: Int): String = when (style) {
    "none" -> ""
    "k" -> when (scale) {
        0 -> "B"
        1 -> "K"
        2 -> "M"
        else -> "G"
    }
    "kb" -> when (scale) {
        0 -> "B"
        1 -> "KB"
        2 -> "MB"
        else -> "GB"
    }
    "kbit" -> when (scale) {
        0 -> "b"
        1 -> "Kb"
        2 -> "Mb"
        else -> "Gb"
    }
    "kbit_s" -> when (scale) {
        0 -> "b/s"
        1 -> "Kb/s"
        2 -> "Mb/s"
        else -> "Gb/s"
    }
    else -> when (scale) {
        0 -> "B/s"
        1 -> "KB/s"
        2 -> "MB/s"
        else -> "GB/s"
    }
}

private fun decorateSpeedSample(
    text: String,
    config: StatusBarIconComponentConfig,
    upload: Boolean,
): String {
    val marker = when (config.speedDualArrowStyle) {
        "none" -> ""
        "triangle" -> if (upload) "▲" else "▼"
        else -> if (upload) "↑" else "↓"
    }
    if (marker.isEmpty()) return text
    val gap = "\u2009"
    return if (config.speedDualArrowPosition == "right") {
        "$text$gap$marker"
    } else {
        "$marker$gap$text"
    }
}
