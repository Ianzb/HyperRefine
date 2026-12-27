/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) HowieHChen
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
package cn.ianzb.hyperrefine.hook.updater

/** SOTA 软件更新包名过滤纯策略。 */
object UpdaterSotaFilterPolicy {

    private val PACKAGE_SPLIT_REGEX = Regex("[,，;；\\s]+")
    private val PACKAGE_REGEX = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

    /** 解析用户填写的包名列表；忽略空项与非法包名。 */
    fun parsePackages(raw: String?): Set<String> {
        if (raw.isNullOrBlank()) return emptySet()
        return raw.split(PACKAGE_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.matches(PACKAGE_REGEX) }
            .toCollection(LinkedHashSet())
    }

    /** 从更新包列表中移除命中的包名；无命中时返回 null，保留原对象语义。 */
    fun filterPackages(items: List<Any?>, blocked: Set<String>): List<Any?>? {
        if (blocked.isEmpty()) return null
        var changed = false
        val filtered = ArrayList<Any?>(items.size)
        for (item in items) {
            val packageName = (item as? String)?.trim()
            if (packageName != null && packageName in blocked) {
                changed = true
            } else {
                filtered.add(item)
            }
        }
        return if (changed) filtered else null
    }
}
