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
package cn.ianzb.hyperrefine.keyboard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.keyboard.KeyboardKeys

/** 接收 system_server 键盘助手事件并显示提示通知。 */
class KeyboardNoticeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (!manager.areNotificationsEnabled()) return
        val channelId = "keyboard_assistant"
        manager.createNotificationChannel(
            NotificationChannel(
                channelId,
                context.getString(R.string.keyboard_assistant_title),
                NotificationManager.IMPORTANCE_DEFAULT,
            ),
        )
        val open = intent.getStringExtra(KeyboardKeys.EXTRA_EVENT) == KeyboardKeys.EVENT_APP_OPEN
        val messageRes = if (open) {
            R.string.keyboard_assistant_notice_opened
        } else {
            R.string.keyboard_assistant_notice_switched
        }
        val title = intent.getStringExtra(KeyboardKeys.EXTRA_TITLE).orEmpty().ifBlank {
            context.getString(R.string.keyboard_assistant_title)
        }
        val timeout = if (intent.getBooleanExtra(KeyboardKeys.EXTRA_DISMISS, true)) 4000L else 0L
        val notification = Notification.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(context.getString(messageRes))
            .setTimeoutAfter(timeout)
            .build()
        manager.notify(if (open) 3201 else 3202, notification)
    }
}
