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

import android.view.InputDevice
import android.view.KeyEvent

/** 键盘助手的纯判定逻辑（仅操作基础类型，供 JVM 单测）。 */
internal object KeyboardPolicy {
    private const val SOURCE_KEYBOARD_MASK = InputDevice.SOURCE_KEYBOARD
    private const val META_META_ON_MASK = KeyEvent.META_META_ON
    private const val META_ALT_ON_MASK = KeyEvent.META_ALT_ON
    private const val META_CTRL_ON_MASK = KeyEvent.META_CTRL_ON
    private const val META_FUNCTION_ON_MASK = KeyEvent.META_FUNCTION_ON

    fun isPhysicalKeyboard(deviceId: Int, source: Int): Boolean =
        deviceId >= 0 && (source and SOURCE_KEYBOARD_MASK) == SOURCE_KEYBOARD_MASK

    fun isMetaKey(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_META_LEFT || keyCode == KeyEvent.KEYCODE_META_RIGHT

    fun isAltKey(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_ALT_LEFT || keyCode == KeyEvent.KEYCODE_ALT_RIGHT

    fun isCtrlKey(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_CTRL_LEFT || keyCode == KeyEvent.KEYCODE_CTRL_RIGHT

    fun isAltTab(keyCode: Int, metaState: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_TAB && (metaState and META_ALT_ON_MASK) != 0

    fun isModifiedShortcut(metaState: Int): Boolean =
        (metaState and (META_META_ON_MASK or META_ALT_ON_MASK or META_CTRL_ON_MASK or META_FUNCTION_ON_MASK)) != 0

    fun isFunctionKey(keyCode: Int): Boolean = keyCode in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12

    fun isShortcutCandidate(keyCode: Int, metaState: Int): Boolean =
        isMetaKey(keyCode) || isAltKey(keyCode) || isCtrlKey(keyCode) ||
            isModifiedShortcut(metaState) || isFunctionKey(keyCode)

    /** 兼容模式接管：仅对白名单前台应用的物理键盘快捷键候选生效。 */
    fun shouldTakeOverCompatibility(
        config: KeyboardConfigSnapshot,
        deviceId: Int,
        source: Int,
        keyCode: Int,
        metaState: Int,
        foregroundPackage: String?,
    ): Boolean =
        config.masterEnabled &&
            config.inputMode == KeyboardKeys.MODE_COMPATIBILITY &&
            config.allShortcutsEnabled &&
            isPhysicalKeyboard(deviceId, source) &&
            isShortcutCandidate(keyCode, metaState) &&
            foregroundPackage != null &&
            foregroundPackage in config.whitelist

    /** 直通模式绕开 HyperOS 按键策略：白名单前台应用的物理键盘输入直接送往用户空间。 */
    fun shouldBypassDirect(
        config: KeyboardConfigSnapshot,
        deviceId: Int,
        source: Int,
        foregroundPackage: String?,
    ): Boolean =
        config.masterEnabled &&
            config.inputMode == KeyboardKeys.MODE_DIRECT &&
            isPhysicalKeyboard(deviceId, source) &&
            foregroundPackage != null &&
            foregroundPackage in config.whitelist

    /** 进入白名单应用时是否自动切换输入法。 */
    fun shouldAutoSwitch(config: KeyboardConfigSnapshot, foregroundPackage: String?): Boolean =
        config.masterEnabled &&
            config.autoImeEnabled &&
            config.autoImeId.isNotBlank() &&
            foregroundPackage != null &&
            foregroundPackage in config.whitelist

    /** 前台包变化且进入白名单应用时是否发送进入通知。 */
    fun shouldNotifyAppOpen(
        config: KeyboardConfigSnapshot,
        lastForegroundPackage: String?,
        foregroundPackage: String?,
    ): Boolean =
        foregroundPackage != lastForegroundPackage &&
            config.masterEnabled &&
            config.notificationsEnabled &&
            config.notifyAppOpen &&
            foregroundPackage != null &&
            foregroundPackage in config.whitelist
}
