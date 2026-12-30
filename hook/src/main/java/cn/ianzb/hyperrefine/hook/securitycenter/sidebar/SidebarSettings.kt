/*
 * Adapted from HyperChanger (https://github.com/ColdP/HyperChanger)
 * Copyright (C) 2026 btm_m
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 *
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package cn.ianzb.hyperrefine.hook.securitycenter.sidebar

import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import kotlin.math.roundToInt

private const val SIDEBAR_PERCENT_DEFAULT = 0f
private const val SIDEBAR_PERCENT_MIN = -100f
private const val SIDEBAR_PERCENT_MAX = 100f
private const val SIDEBAR_OFFSET_DEFAULT = 0f
private const val SIDEBAR_OFFSET_MIN = -32f
private const val SIDEBAR_OFFSET_MAX = 64f
private const val SIDEBAR_ICON_COUNT_CUSTOM_DEFAULT = 16
private const val SIDEBAR_ICON_COUNT_CUSTOM_MIN = 1
private const val SIDEBAR_ICON_COUNT_CUSTOM_MAX = 100
internal const val SIDEBAR_RECENT_COUNT_DEFAULT = 8
private const val SIDEBAR_RECENT_COUNT_MIN = 0
private const val SIDEBAR_RECENT_COUNT_MAX = 8
private val SIDEBAR_FIXED_ICON_COUNTS = setOf(6, 10, 16, 20, 30, 40)

/** Normalize a percentage slider value to two decimals inside -100..100. */
fun normalizeSidebarPercent(value: Float): Float =
    if (value.isFinite()) {
        (value.coerceIn(SIDEBAR_PERCENT_MIN, SIDEBAR_PERCENT_MAX) * 100f).roundToInt() / 100f
    } else {
        SIDEBAR_PERCENT_DEFAULT
    }

/** Normalize a dp offset slider value to two decimals inside -32..64. */
fun normalizeSidebarOffset(value: Float): Float =
    if (value.isFinite()) {
        (value.coerceIn(SIDEBAR_OFFSET_MIN, SIDEBAR_OFFSET_MAX) * 100f).roundToInt() / 100f
    } else {
        SIDEBAR_OFFSET_DEFAULT
    }

/** Map a stored icon-count mode/custom pair to the target's icon limit; null keeps the system default. */
fun parseIconCountLimit(mode: String?, custom: Int): Int? = when (val value = mode?.trim()) {
    null, "", "0" -> null
    SidebarKeys.COUNT_MODE_CUSTOM -> custom.coerceIn(SIDEBAR_ICON_COUNT_CUSTOM_MIN, SIDEBAR_ICON_COUNT_CUSTOM_MAX)
    else -> value.toIntOrNull()?.takeIf { it in SIDEBAR_FIXED_ICON_COUNTS }
}

/** Slider values are stored as Float; round and clamp them to a valid custom icon count. */
fun parseIconCountCustom(value: Float): Int =
    if (value.isFinite()) {
        value.roundToInt().coerceIn(SIDEBAR_ICON_COUNT_CUSTOM_MIN, SIDEBAR_ICON_COUNT_CUSTOM_MAX)
    } else {
        SIDEBAR_ICON_COUNT_CUSTOM_DEFAULT
    }

/** Slider values are stored as Float; round and clamp them to a valid recent app count. */
fun parseSidebarRecentCount(value: Float): Int =
    if (value.isFinite()) {
        value.roundToInt().coerceIn(SIDEBAR_RECENT_COUNT_MIN, SIDEBAR_RECENT_COUNT_MAX)
    } else {
        SIDEBAR_RECENT_COUNT_DEFAULT
    }

/** Pinned entries stay intact; the configured number appends recent apps after them. */
fun sidebarRecentAppLimit(pinnedCount: Int, recentCount: Int): Int =
    pinnedCount.coerceAtLeast(0) + parseSidebarRecentCount(recentCount.toFloat())

fun readSidebarRecentCount(): Int =
    parseSidebarRecentCount(HookPrefs.getFloat(SidebarKeys.RECENT_COUNT, SIDEBAR_RECENT_COUNT_DEFAULT.toFloat()))

/** Only the target's private count comparisons consume this translated count. */
fun sidebarNativeComparisonCount(actual: Int, limit: Int): Int = (actual + 16 - limit).coerceAtLeast(0)

data class SidebarAppearanceSettings(
    val dualRowApps: Boolean = false,
    val heightScaleEnabled: Boolean = false,
    val heightScale: Float = SIDEBAR_PERCENT_DEFAULT,
    val widthScaleEnabled: Boolean = false,
    val widthScale: Float = SIDEBAR_PERCENT_DEFAULT,
    val iconScaleEnabled: Boolean = false,
    val iconScale: Float = SIDEBAR_PERCENT_DEFAULT,
) {
    val anyEnabled: Boolean
        get() = dualRowApps || heightScaleEnabled || widthScaleEnabled || iconScaleEnabled

    fun normalized(): SidebarAppearanceSettings = copy(
        heightScale = normalizeSidebarPercent(heightScale),
        widthScale = normalizeSidebarPercent(widthScale),
        iconScale = normalizeSidebarPercent(iconScale),
    )
}

data class SidebarColumnSpacingSettings(
    val enabled: Boolean = false,
    val spacing: Float = SIDEBAR_OFFSET_DEFAULT,
) {
    fun normalized(): SidebarColumnSpacingSettings = copy(spacing = normalizeSidebarOffset(spacing))
}

data class SidebarShapeSettings(
    val radiusEnabled: Boolean = false,
    val radius: Float = SIDEBAR_OFFSET_DEFAULT,
    val capsuleButton: Boolean = false,
    val advancedMaterial: Boolean = false,
) {
    fun normalized(): SidebarShapeSettings = copy(radius = normalizeSidebarOffset(radius))
}

data class SidebarIconCountSettings(
    val mode: String = "0",
    val custom: Int = SIDEBAR_ICON_COUNT_CUSTOM_DEFAULT,
) {
    val limit: Int? get() = parseIconCountLimit(mode, custom)

    fun normalized(): SidebarIconCountSettings = copy(
        mode = mode.takeIf { it in SidebarKeys.COUNT_MODE_VALUES } ?: "0",
        custom = custom.coerceIn(SIDEBAR_ICON_COUNT_CUSTOM_MIN, SIDEBAR_ICON_COUNT_CUSTOM_MAX),
    )
}

data class SidebarSettings(
    val appearance: SidebarAppearanceSettings = SidebarAppearanceSettings(),
    val spacing: SidebarColumnSpacingSettings = SidebarColumnSpacingSettings(),
    val shape: SidebarShapeSettings = SidebarShapeSettings(),
    val iconCount: SidebarIconCountSettings = SidebarIconCountSettings(),
) {
    val anyEnabled: Boolean
        get() = appearance.anyEnabled || spacing.enabled || shape.radiusEnabled ||
            shape.capsuleButton || iconCount.limit != null
}

fun readSidebarAppearanceSettings(): SidebarAppearanceSettings = SidebarAppearanceSettings(
    dualRowApps = HookPrefs.getBoolean(SidebarKeys.DUAL_ROW, false),
    heightScaleEnabled = HookPrefs.getBoolean(SidebarKeys.HEIGHT_SCALE_ENABLED, false),
    heightScale = HookPrefs.getFloat(SidebarKeys.HEIGHT_SCALE, SIDEBAR_PERCENT_DEFAULT),
    widthScaleEnabled = HookPrefs.getBoolean(SidebarKeys.WIDTH_SCALE_ENABLED, false),
    widthScale = HookPrefs.getFloat(SidebarKeys.WIDTH_SCALE, SIDEBAR_PERCENT_DEFAULT),
    iconScaleEnabled = HookPrefs.getBoolean(SidebarKeys.ICON_SCALE_ENABLED, false),
    iconScale = HookPrefs.getFloat(SidebarKeys.ICON_SCALE, SIDEBAR_PERCENT_DEFAULT),
).normalized()

fun readSidebarColumnSpacingSettings(): SidebarColumnSpacingSettings = SidebarColumnSpacingSettings(
    enabled = HookPrefs.getBoolean(SidebarKeys.COLUMN_SPACING_ENABLED, false),
    spacing = HookPrefs.getFloat(SidebarKeys.COLUMN_SPACING, SIDEBAR_OFFSET_DEFAULT),
).normalized()

fun readSidebarShapeSettings(): SidebarShapeSettings = SidebarShapeSettings(
    radiusEnabled = HookPrefs.getBoolean(SidebarKeys.CARD_RADIUS_ENABLED, false),
    radius = HookPrefs.getFloat(SidebarKeys.CARD_RADIUS, SIDEBAR_OFFSET_DEFAULT),
    capsuleButton = HookPrefs.getBoolean(SidebarKeys.CAPSULE_BUTTON, false),
    advancedMaterial = HookPrefs.getBoolean(SidebarKeys.CAPSULE_ADVANCED_MATERIAL, false),
).normalized()

fun readSidebarIconCountSettings(): SidebarIconCountSettings = SidebarIconCountSettings(
    mode = HookPrefs.getString(SidebarKeys.ICON_COUNT_MODE, "0") ?: "0",
    custom = parseIconCountCustom(HookPrefs.getFloat(SidebarKeys.ICON_COUNT_CUSTOM, 16f)),
).normalized()

fun readSidebarSettings(): SidebarSettings = SidebarSettings(
    appearance = readSidebarAppearanceSettings(),
    spacing = readSidebarColumnSpacingSettings(),
    shape = readSidebarShapeSettings(),
    iconCount = readSidebarIconCountSettings(),
)
