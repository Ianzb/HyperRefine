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

internal enum class AutoExpandField {
    NONE,
    FIRST,
    UNGROUPED,
}

/**
 * 通知自动展开模式的纯策略：
 * - `1` 展开首条通知：打开 `mAutoExpandFirstNotification`，可选忽略焦点通知；
 * - `2` 展开独立通知：打开 `mAlwaysExpandNonGroupedNotification`；
 * - `0` 或未知值：不改动。
 */
internal object NotificationExpandPolicy {

    fun normalizeMode(raw: String?): String =
        raw?.trim()?.takeIf { it in NotificationExtraKeys.AUTO_EXPAND_VALUES }
            ?: NotificationExtraKeys.AUTO_EXPAND_DEFAULT

    fun fieldFor(mode: String?): AutoExpandField = when (normalizeMode(mode)) {
        NotificationExtraKeys.AUTO_EXPAND_FIRST -> AutoExpandField.FIRST
        NotificationExtraKeys.AUTO_EXPAND_UNGROUPED -> AutoExpandField.UNGROUPED
        else -> AutoExpandField.NONE
    }

    fun shouldSetAutoExpandFirst(mode: String?): Boolean =
        fieldFor(mode) == AutoExpandField.FIRST

    fun shouldSetAlwaysExpandNonGrouped(mode: String?): Boolean =
        fieldFor(mode) == AutoExpandField.UNGROUPED

    fun shouldFilterFocus(mode: String?, ignoreFocus: Boolean): Boolean =
        ignoreFocus && fieldFor(mode) == AutoExpandField.FIRST

    /**
     * 按 [focusState] 过滤焦点通知。
     *
     * [focusState] 返回 `true` 表示移除该元素；`false` 或 `null`（非 PipelineEntry、
     * 非 ExpandedNotification 或无法解析）保持原样。没有任何元素被移除时返回 `null`，
     * 表示调用方无需替换原列表且不产生列表分配；否则返回保持原顺序的新列表。
     */
    fun <T> filterFocusedEntries(
        mode: String?,
        ignoreFocus: Boolean,
        items: List<T>,
        focusState: (T) -> Boolean?,
    ): List<T>? {
        if (!shouldFilterFocus(mode, ignoreFocus)) return null
        var result: ArrayList<T>? = null
        for (index in items.indices) {
            val item = items[index]
            val focused = if (item == null) null else focusState(item)
            if (focused == true) {
                if (result == null) {
                    result = ArrayList<T>(items.size)
                    for (i in 0 until index) result.add(items[i])
                }
            } else {
                result?.add(item)
            }
        }
        return result
    }
}
