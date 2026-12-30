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

/** Phone Manager (`com.miui.securitycenter`) sidebar configuration keys. */
object SidebarKeys {
    const val TARGET = "com.miui.securitycenter"
    const val PREFIX = "security_center_sidebar_"
    const val DUAL_ROW = PREFIX + "dual_row"
    const val ICON_COUNT_MODE = PREFIX + "icon_count_mode"      // "0" default, "6","10","16","20","30","40","custom"
    const val ICON_COUNT_CUSTOM = PREFIX + "icon_count_custom"  // slider 1..100, default 16 (stored as Float)
    const val RECENT_COUNT = PREFIX + "recent_count"            // slider 0..8, default 8 (stored as Float)
    const val COLUMN_SPACING_ENABLED = PREFIX + "column_spacing_enabled"
    const val COLUMN_SPACING = PREFIX + "column_spacing"        // slider -32..64, default 0
    const val CARD_RADIUS_ENABLED = PREFIX + "card_radius_enabled"
    const val CARD_RADIUS = PREFIX + "card_radius"              // slider -32..64, default 0
    const val CAPSULE_BUTTON = PREFIX + "capsule_button"
    const val CAPSULE_ADVANCED_MATERIAL = PREFIX + "capsule_advanced_material"
    const val HEIGHT_SCALE_ENABLED = PREFIX + "height_scale_enabled"
    const val HEIGHT_SCALE = PREFIX + "height_scale"            // slider -100..100, default 0
    const val WIDTH_SCALE_ENABLED = PREFIX + "width_scale_enabled"
    const val WIDTH_SCALE = PREFIX + "width_scale"              // slider -100..100, default 0
    const val ICON_SCALE_ENABLED = PREFIX + "icon_scale_enabled"
    const val ICON_SCALE = PREFIX + "icon_scale"                // slider -100..100, default 0
    const val COUNT_MODE_CUSTOM = "custom"
    val COUNT_MODE_VALUES = listOf("0", "6", "10", "16", "20", "30", "40", COUNT_MODE_CUSTOM)

    val ALL: List<String> = listOf(
        DUAL_ROW,
        ICON_COUNT_MODE,
        ICON_COUNT_CUSTOM,
        RECENT_COUNT,
        COLUMN_SPACING_ENABLED,
        COLUMN_SPACING,
        CARD_RADIUS_ENABLED,
        CARD_RADIUS,
        CAPSULE_BUTTON,
        CAPSULE_ADVANCED_MATERIAL,
        HEIGHT_SCALE_ENABLED,
        HEIGHT_SCALE,
        WIDTH_SCALE_ENABLED,
        WIDTH_SCALE,
        ICON_SCALE_ENABLED,
        ICON_SCALE,
    )
}
