package cn.ianzb.hyperrefine.hook.systemui.statusbar

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone

/**
 * Hook 运行时与模块内预览共用的纯格式化规则，不依赖 Android 或 SystemUI。
 * 两端使用同一套时钟规范化、网速单位与箭头规则，避免预览和实际状态栏漂移。
 */
object StatusBarIconFormatPolicy {

    fun normalizeClockPattern(pattern: String): String {
        if (pattern.any { it == 'm' || it == 's' }) return pattern
        if (pattern.contains("yy") || pattern.contains("dd") || pattern.contains("MMM")) return pattern
        return pattern.replace("MM", "mm").replace("SS", "ss")
    }

    fun clockPatternHasSeconds(pattern: String?): Boolean =
        pattern?.any { it == 's' || it == 'S' } == true

    fun formatClockSample(
        pattern: String,
        fallback: String,
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getTimeZone("UTC"),
    ): String {
        if (pattern.isBlank()) return fallback
        return runCatching {
            val sample = GregorianCalendar(timeZone, locale).apply {
                set(2026, Calendar.OCTOBER, 24, 12, 30, 45)
                set(Calendar.MILLISECOND, 0)
            }.time
            SimpleDateFormat(normalizeClockPattern(pattern), locale).apply {
                this.timeZone = timeZone
            }.format(sample)
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: fallback
    }

    fun speedUnitLabel(style: String, scale: Int): String = when (style) {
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

    fun speedUnitScale(unit: String): Int = when {
        unit.startsWith("G") -> 3
        unit.startsWith("M") -> 2
        unit.startsWith("K") -> 1
        else -> 0
    }

    fun formatSpeed(
        bytesPerSecond: Long,
        unitStyle: String,
        separator: String = " ",
        locale: Locale = Locale.getDefault(),
    ): String {
        var value = bytesPerSecond / 1024f
        var scale = 1
        while (value > 999f && scale < 3) {
            value /= 1024f
            scale++
        }
        val number = when {
            value < 10f -> String.format(locale, "%.2f", value)
            value < 100f -> String.format(locale, "%.1f", value)
            else -> String.format(locale, "%.0f", value)
        }
        val label = speedUnitLabel(unitStyle, scale)
        return if (label.isEmpty()) number else "$number$separator$label"
    }

    fun formatSpeedSample(
        number: String,
        unitStyle: String,
        scale: Int,
        separator: String = " ",
    ): String {
        val label = speedUnitLabel(unitStyle, scale)
        return if (label.isEmpty()) number else "$number$separator$label"
    }

    fun decorateSpeed(
        text: String,
        arrowStyle: String,
        arrowPosition: String,
        upload: Boolean,
    ): String {
        val marker = when (arrowStyle) {
            "none" -> ""
            "triangle" -> if (upload) "▲" else "▼"
            else -> if (upload) "↑" else "↓"
        }
        if (marker.isEmpty()) return text
        val gap = "\u2009"
        return if (arrowPosition == "right") "$text$gap$marker" else "$marker$gap$text"
    }

    fun networkSpeedPreviewLines(
        config: StatusBarIconComponentConfig,
        active: Boolean = true,
    ): List<String> {
        val down = if (active) {
            formatSpeedSample(
                number = "1.23",
                unitStyle = config.speedUnitStyle,
                scale = 2,
                separator = " ",
            )
        } else {
            formatSpeedSample(
                number = "0.00",
                unitStyle = config.speedUnitStyle,
                scale = 1,
                separator = " ",
            )
        }
        val up = if (active) {
            formatSpeedSample(
                number = "856",
                unitStyle = config.speedUnitStyle,
                scale = 1,
                separator = " ",
            )
        } else {
            formatSpeedSample(
                number = "0.00",
                unitStyle = config.speedUnitStyle,
                scale = 1,
                separator = " ",
            )
        }
        return when (config.speedStyle) {
            "number_only" -> listOf(if (active) "1.23" else "0")
            "single_line" -> listOf(
                if (active) {
                    formatSpeedSample(
                        number = "1.23",
                        unitStyle = config.speedUnitStyle,
                        scale = 2,
                        separator = "",
                    )
                } else {
                    formatSpeedSample(
                        number = "0.00",
                        unitStyle = config.speedUnitStyle,
                        scale = 1,
                        separator = "",
                    )
                },
            )
            "dual_line" -> {
                val downLine = decorateSpeed(
                    down,
                    config.speedDualArrowStyle,
                    config.speedDualArrowPosition,
                    upload = false,
                )
                val upLine = decorateSpeed(
                    up,
                    config.speedDualArrowStyle,
                    config.speedDualArrowPosition,
                    upload = true,
                )
                if (config.speedDualUploadFirst) listOf(upLine, downLine) else listOf(downLine, upLine)
            }
            else -> listOf(down)
        }
    }
}
