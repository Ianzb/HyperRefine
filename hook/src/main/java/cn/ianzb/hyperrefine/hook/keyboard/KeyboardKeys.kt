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
package cn.ianzb.hyperrefine.hook.keyboard

/** 键盘助手配置键与进程间协议常量（配置键两端一致）。 */
object KeyboardKeys {
    const val ENABLED = "keyboard_assistant_enabled"
    const val APPS = "keyboard_assistant_apps"
    const val MODE = "keyboard_assistant_mode"
    const val ALL_SHORTCUTS = "keyboard_assistant_all_shortcuts"
    const val AUTO_IME = "keyboard_assistant_auto_ime"
    const val IME = "keyboard_assistant_ime"
    const val IME_ONCE = "keyboard_assistant_ime_once"
    const val NOTIFY = "keyboard_assistant_notify"
    const val NOTIFY_OPEN = "keyboard_assistant_notify_open"
    const val NOTIFY_SWITCHED = "keyboard_assistant_notify_switched"
    const val NOTIFY_DISMISS = "keyboard_assistant_notify_dismiss"
    const val NOTIFY_TITLE = "keyboard_assistant_notify_title"

    const val MODE_COMPATIBILITY = "compatibility"
    const val MODE_DIRECT = "direct"

    const val EVENT_APP_OPEN = "app_open"
    const val EVENT_AUTO_IME = "auto_ime"

    const val MODULE_PACKAGE = "cn.ianzb.hyperrefine"
    const val NOTICE_RECEIVER_CLASS = "cn.ianzb.hyperrefine.keyboard.KeyboardNoticeReceiver"

    const val EXTRA_EVENT = "event"
    const val EXTRA_TITLE = "title"
    const val EXTRA_DISMISS = "dismiss"

    /** 配置键全集，供偏好监听过滤与契约校验使用。 */
    val ALL_KEYS: List<String> = listOf(
        ENABLED,
        APPS,
        MODE,
        ALL_SHORTCUTS,
        AUTO_IME,
        IME,
        IME_ONCE,
        NOTIFY,
        NOTIFY_OPEN,
        NOTIFY_SWITCHED,
        NOTIFY_DISMISS,
        NOTIFY_TITLE,
    )
}
