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
 */
package cn.ianzb.hyperrefine.hook.intentresolver

/** 分享面板目标应用重排的纯 Kotlin 逻辑（无 Android 依赖，可 JVM 单测）。 */
object RerankTargetsPolicy {

    /** 将偏好值归一到已知模式，未知值按关闭处理。 */
    fun parseMode(raw: String?): String = when (raw) {
        IntentResolverKeys.RERANK_SIMPLE -> IntentResolverKeys.RERANK_SIMPLE
        IntentResolverKeys.RERANK_ENHANCED -> IntentResolverKeys.RERANK_ENHANCED
        else -> IntentResolverKeys.RERANK_DISABLED
    }

    fun isActive(mode: String): Boolean = parseMode(mode) != IntentResolverKeys.RERANK_DISABLED

    /** 仅增强模式禁止系统按位置重排已安装应用。 */
    fun shouldBlockRelocation(mode: String): Boolean =
        parseMode(mode) == IntentResolverKeys.RERANK_ENHANCED

    /**
     * 按规则重排分享目标。
     *
     * 返回 null 表示保持调用方原列表（模式关闭、空列表或无需改动）；
     * 否则返回新列表，元素引用与类型保持不变。
     */
    fun transform(
        items: List<Any?>,
        mode: String,
        strict: Boolean,
        rules: Map<String, Int>,
        packageOf: (Any) -> String?,
    ): List<Any?>? {
        val normalized = parseMode(mode)
        if (normalized == IntentResolverKeys.RERANK_DISABLED) return null
        if (items.isEmpty()) return null

        val kept = ArrayList<Entry>(items.size)
        for (item in items) {
            if (item == null) continue
            val pkg = packageOf(item)
            if (pkg != null && rules[pkg] == ShareTargetRuleCodec.HIDDEN_INDEX) continue
            kept.add(Entry(item, pkg))
        }

        val result = if (strict) {
            applyStrictSlots(kept, rules)
        } else {
            applyStableSort(kept, rules)
        }
        return if (result == items) null else result
    }

    private class Entry(val item: Any, val pkg: String?)

    private fun applyStableSort(entries: List<Entry>, rules: Map<String, Int>): List<Any?> =
        entries.sortedWith(compareBy<Entry> { fixedIndex(it, rules) ?: Int.MAX_VALUE })
            .map { it.item }

    private fun applyStrictSlots(entries: List<Entry>, rules: Map<String, Int>): List<Any?> {
        val fixedSlots = HashMap<Int, Any>()
        val floating = ArrayList<Any>(entries.size)
        var maxFixedIndex = -1
        for (entry in entries) {
            val index = fixedIndex(entry, rules)
            if (index != null && index !in fixedSlots) {
                fixedSlots[index] = entry.item
                if (index > maxFixedIndex) maxFixedIndex = index
            } else {
                floating.add(entry.item)
            }
        }
        if (fixedSlots.isEmpty()) return entries.map { it.item }

        val virtualSize = maxOf(entries.size, maxFixedIndex + 1)
        val slots = arrayOfNulls<Any?>(virtualSize)
        for ((index, item) in fixedSlots) {
            slots[index] = item
        }
        var floatingIndex = 0
        for (slot in 0 until virtualSize) {
            if (slots[slot] == null && floatingIndex < floating.size) {
                slots[slot] = floating[floatingIndex++]
            }
        }
        val result = ArrayList<Any?>(entries.size)
        for (slot in 0 until virtualSize) {
            val item = slots[slot]
            if (item != null) result.add(item)
        }
        return result
    }

    private fun fixedIndex(entry: Entry, rules: Map<String, Int>): Int? {
        val pkg = entry.pkg ?: return null
        val index = rules[pkg] ?: return null
        if (index < 0) return null
        return index
    }
}
