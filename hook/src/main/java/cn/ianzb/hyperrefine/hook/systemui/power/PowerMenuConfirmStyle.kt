/*
 * Adapted from HyperChanger (https://github.com/ColdP/HyperChanger)
 * Copyright (C) 2026 btm_m
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 */
package cn.ianzb.hyperrefine.hook.systemui.power

import kotlin.math.roundToInt

/**
 * 电源菜单确认浮层的 Miuix 对话框规范参数（纯逻辑，便于单测）。
 *
 * 取值与项目当前 Miuix `GlassDialog` / `OverlayDialog` / `GlassDialogButton` 保持一致：
 * 最大宽度 420dp、外边距 12dp、内边距 24dp、居中圆角 32dp、底部贴边圆角按屏幕圆角推导并
 * 限制在 32–48dp、按钮圆角 16dp / 最小高度 50dp / 间距 12dp。
 */
internal object PowerMenuConfirmStyle {
    const val MAX_CARD_WIDTH_DP = 420
    const val OUTSIDE_MARGIN_DP = 12
    const val INSIDE_MARGIN_DP = 24
    const val CENTERED_CORNER_RADIUS_DP = 32f
    const val MIN_BOTTOM_CORNER_RADIUS_DP = 32f
    const val MAX_BOTTOM_CORNER_RADIUS_DP = 48f
    const val LARGE_SCREEN_MIN_WIDTH_DP = 840f
    const val LARGE_SCREEN_MIN_HEIGHT_DP = 480f
    const val TITLE_FONT_SIZE_SP = 18
    const val SUMMARY_FONT_SIZE_SP = 16
    const val BUTTON_FONT_SIZE_SP = 17
    const val BUTTON_MIN_FONT_SIZE_SP = 9
    const val BUTTON_CORNER_RADIUS_DP = 16
    const val BUTTON_MIN_HEIGHT_DP = 50
    const val BUTTON_HORIZONTAL_PADDING_DP = 6
    const val BUTTON_SPACING_DP = 12
    const val TITLE_BOTTOM_MARGIN_DP = 12
    const val SUMMARY_BOTTOM_MARGIN_DP = 12
    const val BUTTON_ROW_TOP_MARGIN_DP = 12

    /** 与 Miuix `DialogDefaults.isLargeScreen` 相同的窗口断点：大屏居中，手机底部贴边。 */
    fun isLargeScreen(widthDp: Float, heightDp: Float): Boolean =
        widthDp >= LARGE_SCREEN_MIN_WIDTH_DP && heightDp >= LARGE_SCREEN_MIN_HEIGHT_DP

    /**
     * 大屏居中固定 32dp；手机底部贴边按屏幕圆角减外边距推导并限制在 32–48dp。
     * 无法读取屏幕圆角（0）时回退为 32dp。
     */
    fun cornerRadiusDp(screenCornerRadiusDp: Float, largeScreen: Boolean): Float {
        if (largeScreen) return CENTERED_CORNER_RADIUS_DP
        return (screenCornerRadiusDp - OUTSIDE_MARGIN_DP)
            .coerceIn(MIN_BOTTOM_CORNER_RADIUS_DP, MAX_BOTTOM_CORNER_RADIUS_DP)
    }

    /** 卡片宽度：不超过可用宽度，且不超过 Miuix 对话框最大宽度 420dp。 */
    fun cardWidthPx(availableWidthPx: Int, density: Float): Int {
        if (availableWidthPx <= 0 || density <= 0f) return 0
        val maxWidthPx = (MAX_CARD_WIDTH_DP * density).roundToInt()
        return minOf(availableWidthPx, maxWidthPx)
    }
}
