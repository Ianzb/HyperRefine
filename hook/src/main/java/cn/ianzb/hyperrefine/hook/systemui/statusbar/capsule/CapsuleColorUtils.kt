/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 126828eb62ae2d790998d7edfafb99d06b9943c6.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: pure Kotlin color helpers shared by Host rendering, UI picker and JVM tests.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

/**
 * 纯 Kotlin 的颜色工具，不依赖 android.graphics，便于 App 侧与单元测试共用。
 * 颜色统一使用 ARGB 32 位整数表示。
 */
object CapsuleColorUtils {

    private val PRESET_COLORS = listOf(
        "#60A5FA", "#FF897D", "#FDD663", "#4285F4",
        "#4ADE80", "#A78BFA", "#F472B6", "#FB923C",
        "#FFFFFF", "#000000",
    )

    fun presets(): List<String> = PRESET_COLORS

    /** 解析 `#RRGGBB` 或 `#AARRGGBB`（`#` 可省略）；非法返回 null。 */
    fun parse(hex: String?): Int? {
        val raw = hex?.trim()?.removePrefix("#") ?: return null
        if (raw.length != 6 && raw.length != 8) return null
        if (raw.any { it.digitToIntOrNull(16) == null }) return null
        val value = raw.toLong(16)
        return if (raw.length == 6) {
            (0xFF000000L or value).toInt()
        } else {
            value.toInt()
        }
    }

    /** 解析并返回规范化的 `#RRGGBB` / `#AARRGGBB` 字符串；非法返回 null。 */
    fun normalize(hex: String?): String? = parse(hex)?.let(::format)

    fun isValid(hex: String?): Boolean = parse(hex) != null

    fun format(color: Int): String {
        val alpha = alpha(color)
        return if (alpha == 0xFF) {
            String.format(java.util.Locale.US, "#%06X", color and 0xFFFFFF)
        } else {
            String.format(java.util.Locale.US, "#%08X", color)
        }
    }

    fun alpha(color: Int): Int = (color ushr 24) and 0xFF

    fun red(color: Int): Int = (color ushr 16) and 0xFF

    fun green(color: Int): Int = (color ushr 8) and 0xFF

    fun blue(color: Int): Int = color and 0xFF

    fun argb(alpha: Int, red: Int, green: Int, blue: Int): Int =
        ((alpha.coerceIn(0, 255) shl 24) or
            (red.coerceIn(0, 255) shl 16) or
            (green.coerceIn(0, 255) shl 8) or
            blue.coerceIn(0, 255))

    fun withAlpha(color: Int, alpha: Int): Int = argb(alpha, red(color), green(color), blue(color))

    /** 按系数缩放 alpha（0..1），用于轨道 / 未点亮元素。 */
    fun adjustAlpha(color: Int, factor: Float): Int {
        val scaled = (alpha(color) * factor.coerceIn(0f, 1f) + 0.5f).toInt().coerceIn(0, 255)
        return withAlpha(color, scaled)
    }

    /** 与 CapsuleBar 相同的相对亮度判定（0.299R + 0.587G + 0.114B < 128 视为深色）。 */
    fun isDark(color: Int): Boolean =
        (0.299f * red(color) + 0.587f * green(color) + 0.114f * blue(color)) < 128f
}
