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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SidebarGeometryTest {

    @Test
    fun scaledSizePreservesNegativeAndClampsMinimum() {
        assertEquals(150, sidebarScaledSize(100, 50f))
        assertEquals(50, sidebarScaledSize(100, -50f))
        assertEquals(152, sidebarScaledSize(101, 50f))
        assertEquals(-1, sidebarScaledSize(-1, 50f))
        assertEquals(0, sidebarScaledSize(0, 0f, minimum = 0))
        assertEquals(1, sidebarScaledSize(0, 50f))
        assertEquals(1, sidebarScaledSize(100, -100f))
    }

    @Test
    fun widthScaleDoublesOnlyForDualRow() {
        assertEquals(200, sidebarScaledWidth(200, SidebarAppearanceSettings()))
        val dual = SidebarAppearanceSettings(dualRowApps = true)
        assertEquals(400, sidebarScaledWidth(200, dual))
        assertEquals(200, sidebarScaledWidth(200, dual.copy(widthScaleEnabled = true, widthScale = -50f)))
        assertEquals(300, sidebarScaledWidth(200, SidebarAppearanceSettings(widthScaleEnabled = true, widthScale = 50f)))
    }

    @Test
    fun spacedWidthAppliesSpacingOnlyWithDualRow() {
        val dual = SidebarAppearanceSettings(dualRowApps = true)
        val spaced = SidebarColumnSpacingSettings(enabled = true, spacing = 16f)
        assertEquals(464, sidebarSpacedWidth(200, dual, spaced, density = 2f, nativeIconSize = 48))
        assertEquals(400, sidebarSpacedWidth(200, dual, spaced.copy(enabled = false), 2f, 48))
        assertEquals(200, sidebarSpacedWidth(200, SidebarAppearanceSettings(), spaced, 2f, 48))
        assertEquals(400, sidebarSpacedWidth(200, dual, spaced.copy(spacing = 0f), 2f, 48))
        // Spacing is normalized to 64dp and the result never drops below the two-icon minimum.
        assertEquals(
            528,
            sidebarSpacedWidth(200, dual, SidebarColumnSpacingSettings(true, 200f), 1f, 48),
        )
        val scaledIcons = dual.copy(iconScaleEnabled = true, iconScale = 50f)
        assertEquals(176, sidebarSpacedWidth(50, scaledIcons, spaced, density = 2f, nativeIconSize = 48))
    }

    @Test
    fun railInsetsAlignRadiusIconsAndSpacing() {
        assertEquals(
            SidebarRailInsets(34, 56, 20),
            sidebarRailInsets(200, 48f, 56, 1f, SidebarColumnSpacingSettings()),
        )
        assertEquals(
            SidebarRailInsets(8, 50, 84),
            sidebarRailInsets(200, 0f, 50, 1f, SidebarColumnSpacingSettings()),
        )
        assertEquals(
            SidebarRailInsets(10, 50, 80),
            sidebarRailInsets(200, 0f, 50, 1f, SidebarColumnSpacingSettings(enabled = true, spacing = 16f)),
        )
        assertEquals(
            SidebarRailInsets(4, 2, 8),
            sidebarRailInsets(20, 100f, 100, 1f, SidebarColumnSpacingSettings()),
        )
    }

    @Test
    fun allAppsItemScaleFitsCell() {
        assertEquals(1f, sidebarAllAppsItemScale(68, 1f), 0f)
        assertEquals(1.2f, sidebarAllAppsItemScale(136, 1f), 0f)
        assertEquals(0.5f, sidebarAllAppsItemScale(68, 2f), 0f)
        assertEquals(0f, sidebarAllAppsItemScale(0, 1f), 0f)
    }

    @Test
    fun allAppsSpecClampsWidthAndPhoneColumns() {
        assertEquals(SidebarAllAppsSpec(3, 300), sidebarAllAppsSpec(3, 300, 500))
        assertEquals(SidebarAllAppsSpec(3, 500), sidebarAllAppsSpec(4, 800, 500))
        assertEquals(SidebarAllAppsSpec(6, 100), sidebarAllAppsSpec(6, 100, 500))
        assertEquals(SidebarAllAppsSpec(1, 1), sidebarAllAppsSpec(0, 0, 500))
        assertEquals(SidebarAllAppsSpec(3, 100), sidebarAllAppsSpec(5, 200, 100))
    }

    @Test
    fun spanTableComputesIndicesAndGroups() {
        val table = SidebarSpanTable()
        table.prepare { intArrayOf(2, 1, 1, 2, 1, 1) }
        assertEquals(2, table.size(0))
        assertEquals(1, table.size(1))
        assertEquals(2, table.size(3))
        assertEquals(1, table.size(99))
        assertEquals(0, table.index(0))
        assertEquals(0, table.index(1))
        assertEquals(1, table.index(2))
        assertEquals(0, table.index(3))
        assertEquals(1, table.index(5))
        assertEquals(0, table.index(99))
        assertEquals(0, table.group(0))
        assertEquals(1, table.group(1))
        assertEquals(1, table.group(2))
        assertEquals(2, table.group(3))
        assertEquals(3, table.group(4))
        assertEquals(3, table.group(5))
        assertEquals(99, table.group(99))
        // A valid cache ignores prepares until invalidated.
        table.prepare { intArrayOf(1, 1) }
        assertEquals(2, table.size(0))
        table.invalidate()
        table.prepare { intArrayOf(1, 1, 2) }
        assertEquals(1, table.size(0))
        assertEquals(2, table.size(2))
        assertEquals(1, table.index(1))
        assertEquals(0, table.index(2))
        assertEquals(1, table.group(2))
    }

    @Test
    fun spanIndexMatchesGridSpanPositions() {
        val sizes = intArrayOf(1, 1, 2, 1, 1, 1)
        assertEquals(0, sidebarSpanIndex(0, 2) { sizes[it] })
        assertEquals(1, sidebarSpanIndex(1, 2) { sizes[it] })
        assertEquals(0, sidebarSpanIndex(2, 2) { sizes[it] })
        assertEquals(0, sidebarSpanIndex(3, 2) { sizes[it] })
        assertEquals(1, sidebarSpanIndex(4, 2) { sizes[it] })
        assertEquals(0, sidebarSpanIndex(5, 2) { sizes[it] })
    }

    @Test
    fun toolboxFitPreservesAspectAndLimits() {
        assertEquals(SidebarToolboxFit(1.5f, 450, 900), sidebarToolboxFit(300, 600, 50f, 450, 1000))
        assertEquals(SidebarToolboxFit(1f, 300, 600), sidebarToolboxFit(300, 600, 50f, 300, 900))
        assertEquals(SidebarToolboxFit(1f, 300, 700), sidebarToolboxFit(300, 600, 0f, 400, 1000, 700))
        assertEquals(SidebarToolboxFit(2f, 200, 200), sidebarToolboxFit(100, 100, 200f, 1000, 1000))
        assertEquals(SidebarToolboxFit(1f, 100, 100), sidebarToolboxFit(100, 100, Float.NaN, 1000, 1000))
        val collapsed = sidebarToolboxFit(100, 100, -500f, 1000, 1000)
        assertEquals(0f, collapsed.scale, 0f)
        assertEquals(1, collapsed.width)
        assertEquals(1, collapsed.height)
    }

    @Test
    fun toolboxContentHeightNeverStretchesNative() {
        assertEquals(600, sidebarToolboxContentHeight(600, SidebarToolboxFit(1.5f, 450, 900)))
        assertEquals(700, sidebarToolboxContentHeight(600, SidebarToolboxFit(1f, 300, 700)))
        assertEquals(600, sidebarToolboxContentHeight(600, SidebarToolboxFit(0.5f, 150, 300)))
        assertEquals(600, sidebarToolboxContentHeight(600, SidebarToolboxFit(0f, 1, 1)))
    }

    @Test
    fun radiusClampsAndRespectsShortEdge() {
        assertEquals(40f, sidebarAdjustedRadius(24f, 8f, 2f), 0f)
        assertEquals(88f, sidebarAdjustedRadius(24f, 100f, 1f), 0f)
        assertEquals(0f, sidebarAdjustedRadius(24f, -100f, 1f), 0f)
        assertEquals(24f, sidebarAdjustedRadius(24f, Float.NaN, 2f), 0f)
        assertEquals(30f, sidebarCardRadius(100f, 100, 60), 0f)
        assertEquals(0f, sidebarCardRadius(-5f, 100, 60), 0f)
        assertEquals(100f, sidebarCardRadius(100f, 0, 60), 0f)
    }

    @Test
    fun capsuleBoundsFitInsideRail() {
        val tall = sidebarCapsuleBounds(300, 400, 60f, 1f)
        assertEquals(SidebarCapsuleBounds(246, 142, 27), tall)
        assertEquals(27, tall.bottomInset)
        assertEquals(71f, tall.radius, 0f)
        assertEquals(169, tall.listBottomSpace)

        val compact = sidebarCapsuleBounds(100, 200, 24f, 1f)
        assertEquals(SidebarCapsuleBounds(68, 35, 16), compact)
        assertEquals(17.5f, compact.radius, 0f)
        assertEquals(51, compact.listBottomSpace)

        assertEquals(SidebarCapsuleBounds(1, 1, 0), sidebarCapsuleBounds(0, 0, 0f, 1f))
    }

    @Test
    fun capsuleBlendColorsScaleAlphaOnly() {
        val blended = sidebarCapsuleBlendColors(
            intArrayOf(0x80112233.toInt(), 0xFF112233.toInt()),
        )
        assertEquals(0x33112233, blended[0])
        assertEquals(0x66112233, blended[1])
    }

    @Test
    fun iconCountLimitParsing() {
        assertNull(parseIconCountLimit("0", 16))
        assertNull(parseIconCountLimit(null, 16))
        assertNull(parseIconCountLimit("7", 16))
        assertNull(parseIconCountLimit("bogus", 16))
        for (value in listOf(6, 10, 16, 20, 30, 40)) {
            assertEquals(value, parseIconCountLimit(value.toString(), 16))
        }
        assertEquals(40, parseIconCountLimit(" 40 ", 16))
        assertEquals(16, parseIconCountLimit("custom", 16))
        assertEquals(1, parseIconCountLimit("custom", 0))
        assertEquals(1, parseIconCountLimit("custom", -5))
        assertEquals(100, parseIconCountLimit("custom", 200))

        assertEquals(16, parseIconCountCustom(16.4f))
        assertEquals(17, parseIconCountCustom(16.5f))
        assertEquals(100, parseIconCountCustom(100.9f))
        assertEquals(1, parseIconCountCustom(0f))
        assertEquals(16, parseIconCountCustom(Float.NaN))
        assertEquals(16, parseIconCountCustom(Float.POSITIVE_INFINITY))

        assertEquals(0, sidebarNativeComparisonCount(0, 16))
        assertEquals(10, sidebarNativeComparisonCount(10, 16))
        assertEquals(20, sidebarNativeComparisonCount(10, 6))
        assertEquals(0, sidebarNativeComparisonCount(0, 40))

        assertNull(SidebarIconCountSettings().limit)
        assertEquals(50, SidebarIconCountSettings("custom", 50).limit)
        assertEquals(SidebarIconCountSettings("0", 100), SidebarIconCountSettings("bogus", 200).normalized())
    }

    @Test
    fun recentAppCountParsingAndLimit() {
        assertEquals(0, parseSidebarRecentCount(0f))
        assertEquals(0, parseSidebarRecentCount(-3f))
        assertEquals(3, parseSidebarRecentCount(2.6f))
        assertEquals(8, parseSidebarRecentCount(8f))
        assertEquals(8, parseSidebarRecentCount(99f))
        assertEquals(8, parseSidebarRecentCount(Float.NaN))
        assertEquals(8, parseSidebarRecentCount(Float.POSITIVE_INFINITY))

        assertEquals(4, sidebarRecentAppLimit(4, 0))
        assertEquals(6, sidebarRecentAppLimit(4, 2))
        assertEquals(12, sidebarRecentAppLimit(4, 8))
        assertEquals(0, sidebarRecentAppLimit(-2, 0))
        assertEquals(8, sidebarRecentAppLimit(-2, 20))
    }

    @Test
    fun normalizationClampsPercentAndOffset() {
        assertEquals(100f, normalizeSidebarPercent(150f), 0f)
        assertEquals(-100f, normalizeSidebarPercent(-150f), 0f)
        assertEquals(12.35f, normalizeSidebarPercent(12.345f), 0f)
        assertEquals(0f, normalizeSidebarPercent(Float.NaN), 0f)
        assertEquals(0f, normalizeSidebarPercent(Float.POSITIVE_INFINITY), 0f)
        assertEquals(64f, normalizeSidebarOffset(100f), 0f)
        assertEquals(-32f, normalizeSidebarOffset(-100f), 0f)
        assertEquals(0f, normalizeSidebarOffset(Float.NaN), 0f)

        val appearance = SidebarAppearanceSettings(
            dualRowApps = true,
            heightScaleEnabled = true,
            heightScale = 150f,
            widthScale = -200f,
            iconScale = Float.NaN,
        ).normalized()
        assertTrue(appearance.anyEnabled)
        assertEquals(100f, appearance.heightScale, 0f)
        assertEquals(-100f, appearance.widthScale, 0f)
        assertEquals(0f, appearance.iconScale, 0f)
        assertFalse(SidebarAppearanceSettings().anyEnabled)

        assertEquals(64f, SidebarColumnSpacingSettings(true, 100f).normalized().spacing, 0f)
        assertEquals(-32f, SidebarShapeSettings(true, -100f, true, true).normalized().radius, 0f)

        assertFalse(SidebarSettings().anyEnabled)
        assertTrue(SidebarSettings(iconCount = SidebarIconCountSettings("6", 16)).anyEnabled)
    }
}
