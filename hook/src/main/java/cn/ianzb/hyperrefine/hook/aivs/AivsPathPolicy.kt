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
package cn.ianzb.hyperrefine.hook.aivs

/**
 * AIVS 蓝牙 SDK 外部存储路径重定向纯策略。
 *
 * 仅接管相对根目录路径（如 `com.miui.voiceassist`），将其移动到 `MIUI/AIVS/` 下；
 * 绝对路径、空路径、包含 `.` / `..` 的路径以及已经位于 `MIUI/AIVS/` 的路径保持原样。
 */
object AivsPathPolicy {

    fun redirectSplicingPath(path: String?, separator: String = "/"): String? {
        val raw = path?.trim() ?: return null
        if (raw.isEmpty()) return null
        if (raw.startsWith('/') || raw.startsWith('\\')) return null
        val segments = raw.split('/', '\\').filter { it.isNotEmpty() }
        if (segments.isEmpty()) return null
        if (segments.any { it == "." || it == ".." }) return null
        if (segments.size >= 2 && segments[0] == "MIUI" && segments[1] == "AIVS") return null
        return "MIUI${separator}AIVS${separator}${segments.joinToString(separator)}"
    }
}
