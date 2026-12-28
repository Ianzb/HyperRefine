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
 *
 * 组合一致性说明：排序键 (isShowAtTail, !isSystemWarning, !isFocus, pinnedPriority)
 * 构成字典序全序；键不同时由本策略给出结果，只有键完全相同时才回退原比较器。
 * 因此调用方在功能开启且规则非空时必须对每一对条目都调用本策略（不能只在单侧命中
 * 置顶规则时才调用）：原生 `miuiRankingComparator` 把「系统警告」与「焦点」合并为
 * 同一档（`warning || focus`），未置顶条目之间若绕过本策略由原生时间兜底，而涉及置顶
 * 条目时又按「警告 > 焦点」区分，会破坏传递性（例如置顶焦点 < 未置顶焦点（优先级）、
 * 未置顶焦点 < 未置顶警告（原生并列后按时间）、未置顶警告 < 置顶焦点（警告档更高））。
 * 原生比较器在键相同（尾部、警告、焦点一致）时必返回 0，由其后的条目时间兜底，
 * 因此键相同的回退不会引入与原生不同方向的结果。
 */
internal object PinNotificationPolicy {

    /** 未置顶条目的优先级哨兵；规则优先级必须严格小于该值。 */
    const val UNPINNED_PRIORITY: Int = Int.MAX_VALUE

    /** 置顶规则可用的最大优先级（避免与未置顶哨兵相等）。 */
    const val MAX_PINNED_PRIORITY: Int = Int.MAX_VALUE - 1

    /** 将规则优先级收敛到置顶可用范围，避免配置成 `Int.MAX_VALUE` 时与未置顶撞车失效。 */
    fun normalizeRulePriority(raw: Int): Int = raw.coerceAtMost(MAX_PINNED_PRIORITY)

    fun compare(a: PinEntryInfo, b: PinEntryInfo, originalResult: Int): Int = when {
        a.isShowAtTail != b.isShowAtTail -> if (a.isShowAtTail) 1 else -1
        a.isSystemWarning != b.isSystemWarning -> if (a.isSystemWarning) -1 else 1
        a.isFocus != b.isFocus -> if (a.isFocus) -1 else 1
        a.pinnedPriority != b.pinnedPriority -> a.pinnedPriority.compareTo(b.pinnedPriority)
        else -> originalResult
    }
}
