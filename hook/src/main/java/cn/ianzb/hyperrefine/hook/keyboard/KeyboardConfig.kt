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

import android.content.Intent
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.util.concurrent.atomic.AtomicBoolean

/** 键盘助手运行期配置快照；主进程收到配置变更时整体替换。 */
data class KeyboardConfigSnapshot(
    val masterEnabled: Boolean,
    val whitelist: Set<String>,
    val inputMode: String,
    val allShortcutsEnabled: Boolean,
    val autoImeEnabled: Boolean,
    val autoImeId: String,
    val autoImeSwitchOnce: Boolean,
    val notificationsEnabled: Boolean,
    val notifyAppOpen: Boolean,
    val notifyAutoIme: Boolean,
)

/** 解析应用白名单文本，兼容逗号、分号、空白与换行分隔并去重。 */
internal fun parseKeyboardWhitelist(raw: String): Set<String> =
    raw.split(',', '，', ';', '；', '\n', ' ', '\t')
        .map(String::trim)
        .filter(String::isNotBlank)
        .toCollection(LinkedHashSet())

/** system_server 侧只读配置与通知投递。 */
internal object KeyboardConfig {
    @Volatile
    private var current: KeyboardConfigSnapshot? = null

    private val listenerRegistered = AtomicBoolean(false)
    private val errorReported = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun snapshot(): KeyboardConfigSnapshot = current ?: refresh()

    fun start() {
        refresh()
        if (listenerRegistered.compareAndSet(false, true)) {
            HookPrefs.registerForKeys(KeyboardKeys.ALL_KEYS.toSet()) { refresh() }
        }
    }

    private fun refresh(): KeyboardConfigSnapshot {
        val snapshot = KeyboardConfigSnapshot(
            masterEnabled = HookPrefs.getBoolean(KeyboardKeys.ENABLED, false),
            whitelist = parseKeyboardWhitelist(HookPrefs.getString(KeyboardKeys.APPS).orEmpty()),
            inputMode = HookPrefs.getString(KeyboardKeys.MODE) ?: KeyboardKeys.MODE_COMPATIBILITY,
            allShortcutsEnabled = HookPrefs.getBoolean(KeyboardKeys.ALL_SHORTCUTS, true),
            autoImeEnabled = HookPrefs.getBoolean(KeyboardKeys.AUTO_IME, false),
            autoImeId = HookPrefs.getString(KeyboardKeys.IME).orEmpty().trim(),
            autoImeSwitchOnce = HookPrefs.getBoolean(KeyboardKeys.IME_ONCE, false),
            notificationsEnabled = HookPrefs.getBoolean(KeyboardKeys.NOTIFY, true),
            notifyAppOpen = HookPrefs.getBoolean(KeyboardKeys.NOTIFY_OPEN, true),
            notifyAutoIme = HookPrefs.getBoolean(KeyboardKeys.NOTIFY_SWITCHED, true),
        )
        current = snapshot
        return snapshot
    }

    fun notifyEvent(event: String) {
        val context = KeyboardContext.obtain() ?: return
        runCatching {
            val intent = Intent()
                .setClassName(KeyboardKeys.MODULE_PACKAGE, KeyboardKeys.NOTICE_RECEIVER_CLASS)
                .putExtra(KeyboardKeys.EXTRA_EVENT, event)
                .putExtra(KeyboardKeys.EXTRA_TITLE, HookPrefs.getString(KeyboardKeys.NOTIFY_TITLE))
                .putExtra(KeyboardKeys.EXTRA_DISMISS, HookPrefs.getBoolean(KeyboardKeys.NOTIFY_DISMISS, true))
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
            context.sendBroadcast(intent)
        }.onFailure { error ->
            if (errorReported.add(error.javaClass.name)) {
                HookHelper.log("keyboard: notify failed", error)
            }
        }
    }
}
