/*
 * Adapted from HyperOSKeyboardFix 1.6.0 (https://github.com/HMQYHM/HyperOSKeyboardFix)
 * Copyright (C) 2026 HMQYHM
 * Modified for HyperRefine in 2027-01. See NOTICE.md and LICENSES/HyperOSKeyboardFix.txt.
 *
 * This program is free software: you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by the Free
 * Software Foundation, version 3 of the License.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <https://www.gnu.org/licenses/gpl-3.0.html>.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package cn.ianzb.hyperrefine.ui.screen.features.keyboard

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.keyboard.KeyboardKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType

/** 键盘助手配置项声明（key 与 Hook 侧 KeyboardKeys 常量一致）。 */
internal object KeyboardExtraSpecs {
    private val targets = listOf("system")

    fun all(): List<OptionSpec> = listOf(
        OptionSpec(
            key = KeyboardKeys.ENABLED,
            type = OptionType.SWITCH,
            titleRes = R.string.keyboard_assistant_enabled,
            summaryRes = R.string.keyboard_assistant_enabled_summary,
            defaultBoolean = false,
            targetPackages = targets,
            showStatus = true,
        ),
        OptionSpec(
            key = KeyboardKeys.APPS,
            type = OptionType.PACKAGE_LIST,
            titleRes = R.string.keyboard_assistant_apps,
            defaultString = "",
            targetPackages = targets,
            dependsOn = KeyboardKeys.ENABLED,
        ),
        OptionSpec(
            key = KeyboardKeys.MODE,
            type = OptionType.DROPDOWN,
            titleRes = R.string.keyboard_assistant_mode,
            summaryRes = R.string.keyboard_assistant_mode_summary,
            defaultString = KeyboardKeys.MODE_COMPATIBILITY,
            entryResIds = listOf(
                R.string.keyboard_assistant_mode_compatibility,
                R.string.keyboard_assistant_mode_direct,
            ),
            entryValues = listOf(KeyboardKeys.MODE_COMPATIBILITY, KeyboardKeys.MODE_DIRECT),
            targetPackages = targets,
            dependsOn = KeyboardKeys.ENABLED,
        ),
        OptionSpec(
            key = KeyboardKeys.ALL_SHORTCUTS,
            type = OptionType.SWITCH,
            titleRes = R.string.keyboard_assistant_all_shortcuts,
            summaryRes = R.string.keyboard_assistant_all_shortcuts_summary,
            defaultBoolean = true,
            targetPackages = targets,
            dependsOn = KeyboardKeys.ENABLED,
        ),
        OptionSpec(
            key = KeyboardKeys.AUTO_IME,
            type = OptionType.SWITCH,
            titleRes = R.string.keyboard_assistant_auto_ime,
            summaryRes = R.string.keyboard_assistant_auto_ime_summary,
            defaultBoolean = false,
            targetPackages = targets,
            dependsOn = KeyboardKeys.ENABLED,
        ),
        OptionSpec(
            key = KeyboardKeys.IME,
            type = OptionType.TEXT,
            titleRes = R.string.keyboard_assistant_ime,
            summaryRes = R.string.keyboard_assistant_ime_summary,
            defaultString = "",
            targetPackages = targets,
            dependsOn = KeyboardKeys.AUTO_IME,
        ),
        OptionSpec(
            key = KeyboardKeys.IME_ONCE,
            type = OptionType.SWITCH,
            titleRes = R.string.keyboard_assistant_ime_once,
            summaryRes = R.string.keyboard_assistant_ime_once_summary,
            defaultBoolean = false,
            targetPackages = targets,
            dependsOn = KeyboardKeys.AUTO_IME,
        ),
        OptionSpec(
            key = KeyboardKeys.NOTIFY,
            type = OptionType.SWITCH,
            titleRes = R.string.keyboard_assistant_notify,
            summaryRes = R.string.keyboard_assistant_notify_summary,
            defaultBoolean = true,
            targetPackages = targets,
            dependsOn = KeyboardKeys.ENABLED,
        ),
        OptionSpec(
            key = KeyboardKeys.NOTIFY_OPEN,
            type = OptionType.SWITCH,
            titleRes = R.string.keyboard_assistant_notify_open,
            summaryRes = R.string.keyboard_assistant_notify_open_summary,
            defaultBoolean = true,
            targetPackages = targets,
            dependsOn = KeyboardKeys.NOTIFY,
        ),
        OptionSpec(
            key = KeyboardKeys.NOTIFY_SWITCHED,
            type = OptionType.SWITCH,
            titleRes = R.string.keyboard_assistant_notify_switched,
            summaryRes = R.string.keyboard_assistant_notify_switched_summary,
            defaultBoolean = true,
            targetPackages = targets,
            dependsOn = KeyboardKeys.NOTIFY,
        ),
        OptionSpec(
            key = KeyboardKeys.NOTIFY_DISMISS,
            type = OptionType.SWITCH,
            titleRes = R.string.keyboard_assistant_notify_dismiss,
            summaryRes = R.string.keyboard_assistant_notify_dismiss_summary,
            defaultBoolean = true,
            targetPackages = targets,
            dependsOn = KeyboardKeys.NOTIFY,
        ),
        OptionSpec(
            key = KeyboardKeys.NOTIFY_TITLE,
            type = OptionType.TEXT,
            titleRes = R.string.keyboard_assistant_notify_title,
            summaryRes = R.string.keyboard_assistant_notify_title_summary,
            defaultString = "",
            targetPackages = targets,
            dependsOn = KeyboardKeys.NOTIFY,
        ),
    )
}
