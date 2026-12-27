/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) 2026 HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package cn.ianzb.hyperrefine.hook.systemui.notification

internal data class PinEntryInfo(
    val isShowAtTail: Boolean = false,
    val isSystemWarning: Boolean = false,
    val isFocus: Boolean = false,
    val pinnedPriority: Int = Int.MAX_VALUE,
) {
    companion object {
        val DEFAULT = PinEntryInfo()
    }
}

/**
 * 通知置顶排序纯策略：依次比较「标签页/尾部」「系统警告」「焦点」「置顶优先级」，
 * 全部相同则沿用原比较器结果，保持原生顺序。
 */
internal object PinNotificationPolicy {
    fun compare(a: PinEntryInfo, b: PinEntryInfo, originalResult: Int): Int = when {
        a.isShowAtTail != b.isShowAtTail -> if (a.isShowAtTail) 1 else -1
        a.isSystemWarning != b.isSystemWarning -> if (a.isSystemWarning) -1 else 1
        a.isFocus != b.isFocus -> if (a.isFocus) -1 else 1
        a.pinnedPriority != b.pinnedPriority -> a.pinnedPriority.compareTo(b.pinnedPriority)
        else -> originalResult
    }
}
