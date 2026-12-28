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

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** Size baselines always come from the host, never from a previously changed view. */
fun sidebarScaledSize(original: Int, percent: Float, minimum: Int = 1): Int =
    if (original < 0) original else (original * (1f + percent / 100f)).roundToInt().coerceAtLeast(minimum)

fun sidebarScaledWidth(original: Int, settings: SidebarAppearanceSettings): Int =
    sidebarScaledSize(
        original * if (settings.dualRowApps) 2 else 1,
        if (settings.widthScaleEnabled) settings.widthScale else 0f,
    )

/** Each extra pixel between column centers adds two pixels to the complete rail. */
fun sidebarSpacedWidth(
    original: Int,
    settings: SidebarAppearanceSettings,
    spacing: SidebarColumnSpacingSettings,
    density: Float,
    nativeIconSize: Int,
): Int {
    val baseline = sidebarScaledWidth(original, settings)
    val offset = spacing.normalized().spacing
    if (!settings.dualRowApps || !spacing.enabled || offset == 0f) return baseline
    val icon = sidebarScaledSize(
        nativeIconSize,
        if (settings.iconScaleEnabled) settings.iconScale else 0f,
        minimum = 0,
    )
    return (baseline + 2f * offset * density).roundToInt()
        .coerceAtLeast(2 * (icon + (8f * density).roundToInt()))
}

data class SidebarRailInsets(val edge: Int, val icon: Int, val gap: Int)

/**
 * Match the inner icon's approximate quarter-radius to the outer card with one inset.
 * Width gained from column spacing goes into the middle gap, never the outside edges.
 */
fun sidebarRailInsets(
    width: Int,
    radius: Float,
    requestedIcon: Int,
    density: Float,
    spacing: SidebarColumnSpacingSettings,
): SidebarRailInsets {
    val w = width.coerceAtLeast(1)
    val safe = (8f * density).roundToInt().coerceAtLeast(1)
    val offset = if (spacing.enabled) spacing.normalized().spacing.coerceAtLeast(0f) * density / 8f else 0f
    val edge = maxOf(
        safe,
        (radius - requestedIcon.coerceAtLeast(0) * .25f).roundToInt(),
        (8f * density + offset).roundToInt(),
    ).coerceIn(0, (w - 1) / 4)
    val cell = (w - 2 * edge) / 2
    val icon = requestedIcon.coerceAtLeast(0).coerceAtMost((cell - (safe + 1) / 2).coerceAtLeast(0))
    return SidebarRailInsets(edge, icon, w - 2 * edge - 2 * icon)
}

/** Width excludes the native outer margins and inner padding; reserve the badge too. */
fun sidebarAllAppsItemScale(contentWidth: Int, density: Float): Float =
    (contentWidth.coerceAtLeast(0) / (68f * density.coerceAtLeast(0.01f))).coerceIn(0f, 1.2f)

data class SidebarAllAppsSpec(val columns: Int, val width: Int)

/**
 * Cached dual-column geometry for the dock adapter. The stock span lookup walks every prior
 * item for each query, which becomes visible while Folme animates the rail.
 */
class SidebarSpanTable {
    private var sizes = IntArray(0)
    private var indices = IntArray(0)
    private var groups = IntArray(0)
    private var valid = false

    @Synchronized
    fun prepare(provider: () -> IntArray) {
        if (valid) return
        sizes = provider().map { if (it == 2) 2 else 1 }.toIntArray()
        indices = IntArray(sizes.size)
        groups = IntArray(sizes.size)
        var span = 0
        var group = 0
        sizes.forEachIndexed { position, size ->
            if (span + size > 2) {
                span = 0
                group++
            }
            indices[position] = span
            groups[position] = group
            span += size
            if (span == 2) {
                span = 0
                group++
            }
        }
        valid = true
    }

    @Synchronized
    fun invalidate() {
        valid = false
    }

    @Synchronized
    fun size(position: Int): Int = sizes.getOrElse(position) { 1 }

    @Synchronized
    fun index(position: Int): Int = indices.getOrElse(position) { 0 }

    @Synchronized
    fun group(position: Int): Int = groups.getOrElse(position) { position }
}

data class SidebarToolboxFit(val scale: Float, val width: Int, val height: Int)

/** A single transform preserves the native content's aspect ratio, including its outline. */
fun sidebarToolboxFit(
    nativeWidth: Int,
    nativeHeight: Int,
    percent: Float,
    availableWidth: Int,
    availableHeight: Int,
    alignedHeight: Int = 0,
): SidebarToolboxFit {
    val width = nativeWidth.coerceAtLeast(1)
    val height = nativeHeight.coerceAtLeast(1)
    val maxWidth = availableWidth.coerceAtLeast(1)
    val maxHeight = availableHeight.coerceAtLeast(1).let { if (alignedHeight > 0) minOf(it, alignedHeight) else it }
    val requested = 1.0 + (if (percent.isFinite()) percent.coerceIn(-100f, 100f) else 0f) / 100.0
    val scale = minOf(requested, maxWidth.toDouble() / width, maxHeight.toDouble() / height)
    return SidebarToolboxFit(
        scale.toFloat(),
        ceil(width * scale).toInt().coerceIn(1, maxWidth),
        if (alignedHeight > 0) alignedHeight
        else ceil(height * scale).toInt().coerceIn(1, maxHeight),
    )
}

/** Fit the painted native viewport inside the final bounds even when clipping is disabled. */
fun sidebarToolboxContentHeight(nativeHeight: Int, fit: SidebarToolboxFit): Int =
    if (fit.scale > 0f) {
        floor(fit.height.toDouble() / fit.scale).toInt().coerceAtLeast(nativeHeight.coerceAtLeast(1))
    } else {
        nativeHeight.coerceAtLeast(1)
    }

/** Keep the complete rounded card inside the space beside the actual rail. */
fun sidebarAllAppsSpec(originalColumns: Int, originalWidth: Int, availableWidth: Int): SidebarAllAppsSpec {
    val width = originalWidth.coerceAtLeast(1).coerceAtMost(availableWidth.coerceAtLeast(1))
    // Phone layouts use three columns in both orientations. Tablet layouts keep their
    // native span count; actual item content adapts to the space given to each cell.
    val columns = if (originalColumns <= 5) originalColumns.coerceIn(1, 3) else originalColumns
    return SidebarAllAppsSpec(columns, width)
}

/** A divider occupies a complete row; application order stays in adapter order. */
fun sidebarSpanIndex(position: Int, spanCount: Int, spanSize: (Int) -> Int): Int {
    if (spanSize(position) == spanCount) return 0
    var span = 0
    for (index in 0 until position) {
        span += spanSize(index)
        if (span == spanCount) span = 0
        else if (span > spanCount) span = spanSize(index)
    }
    return if (span + spanSize(position) <= spanCount) span else 0
}

fun sidebarAdjustedRadius(baseline: Float, offset: Float, density: Float): Float =
    (baseline + (if (offset.isFinite()) offset.coerceIn(-32f, 64f) else 0f) * density).coerceAtLeast(0f)

/** Android cannot draw a rounded rectangle with a radius larger than its short edge. */
fun sidebarCardRadius(requested: Float, width: Int, height: Int): Float =
    requested.coerceAtLeast(0f).let { radius ->
        if (width > 0 && height > 0) minOf(radius, width / 2f, height / 2f) else radius
    }

data class SidebarCapsuleBounds(val width: Int, val height: Int, val inset: Int) {
    val bottomInset get() = inset
    val radius get() = height / 2f
    val listBottomSpace get() = height + bottomInset
}

/** Use one safe inset for both sides and the bottom, including heavily rounded rails. */
fun sidebarCapsuleBounds(width: Int, height: Int, radius: Float, density: Float): SidebarCapsuleBounds {
    val w = width.coerceAtLeast(1)
    val h = height.coerceAtLeast(1)
    val inset = minOf((12f * density).roundToInt(), (w - 1) / 2, (h - 1) / 2).coerceAtLeast(0)
    val availableWidth = w - 2 * inset
    val availableHeight = h - 2 * inset
    val outerRadius = sidebarCardRadius(radius, w, h)
    val minimum = minOf(24f * density, availableWidth.toFloat(), availableHeight.toFloat())
    val originalHeight = maxOf(2f * (outerRadius - inset), minimum).roundToInt()
        .coerceIn(1, minOf(availableWidth, availableHeight))
    val buttonHeight = (originalHeight * 1.8f).roundToInt().coerceIn(1, minOf(w, h))
    // A taller capsule needs less inset to keep its bottom arcs aligned with the rail.
    val adjustedInset = (outerRadius - buttonHeight / 2f).roundToInt().coerceIn(
        0,
        minOf(inset, (w - buttonHeight) / 2, (h - buttonHeight) / 2),
    )
    val buttonWidth = w - 2 * adjustedInset
    val shrunkenWidth = (buttonWidth * .82f).roundToInt().coerceAtLeast(1)
    // 0.30R exceeds (1 - 1/sqrt(2))R: even the button's bounding rectangle stays
    // inside the outer corner. A normal rail also keeps at least 16dp of breathing room.
    val sharedInset = maxOf(
        (w - shrunkenWidth + 1) / 2,
        (16f * density).roundToInt(),
        ceil(outerRadius * .30f).toInt(),
    ).coerceIn(0, minOf((w - 1) / 2, (h - 1) / 2))
    val finalWidth = w - 2 * sharedInset
    val finalHeight = (buttonHeight * .82f).roundToInt()
        .coerceIn(1, minOf(finalWidth, h - 2 * sharedInset))
    return SidebarCapsuleBounds(finalWidth, finalHeight, sharedInset)
}

/** Preserve the host's advanced-material colors and blend modes, at low opacity. */
fun sidebarCapsuleBlendColors(original: IntArray): IntArray =
    original.map { sidebarColorAlpha(it, 40) }.toIntArray()

private fun sidebarColorAlpha(color: Int, percent: Int): Int {
    if (percent == 100) return color
    val alpha = ((color ushr 24) * percent.coerceIn(0, 200) / 100f).roundToInt().coerceIn(0, 255)
    return (color and 0x00ffffff) or (alpha shl 24)
}
