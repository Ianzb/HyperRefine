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
package cn.ianzb.hyperrefine.hook.search

sealed class BrowserSearchTarget {
    data class System(val query: String) : BrowserSearchTarget()
    data class OpenUrl(val url: String) : BrowserSearchTarget()
}

/** 浏览器搜索的纯策略：查询编码、引擎模板、自定义 URL 校验与传送门/小爱搜索地址解析。 */
object WebSearchPolicy {

    const val ENGINE_SYSTEM = "system"
    const val ENGINE_BAIDU = "baidu"
    const val ENGINE_SOGOU = "sogou"
    const val ENGINE_BING = "bing"
    const val ENGINE_GOOGLE = "google"
    const val ENGINE_CUSTOM = "custom"

    val ENGINE_VALUES: List<String> = listOf(
        ENGINE_SYSTEM,
        ENGINE_BAIDU,
        ENGINE_SOGOU,
        ENGINE_BING,
        ENGINE_GOOGLE,
        ENGINE_CUSTOM,
    )

    private val ENGINE_TEMPLATES = mapOf(
        ENGINE_BAIDU to "https://www.baidu.com/s?wd=%s",
        ENGINE_SOGOU to "https://www.sogou.com/web?query=%s",
        ENGINE_BING to "https://www.bing.com/search?q=%s",
        ENGINE_GOOGLE to "https://www.google.com/search?q=%s",
    )

    private val SCHEME_REGEX = Regex("^[A-Za-z][A-Za-z0-9+.-]*://")
    private val HOST_PORT_REGEX = Regex(
        "^(?:[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?)*|\\[[0-9A-Fa-f:.]+\\])(?::([0-9]{1,5}))?$",
    )
    private val HEX = "0123456789ABCDEF".toCharArray()

    /** 将搜索词按 UTF-8 百分号编码，保留 RFC 3986 unreserved 字符。 */
    fun encodeQuery(query: String): String {
        val bytes = query.toByteArray(Charsets.UTF_8)
        val out = StringBuilder(bytes.size)
        for (byte in bytes) {
            val value = byte.toInt() and 0xFF
            val char = value.toChar()
            if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' ||
                char == '-' || char == '_' || char == '.' || char == '~'
            ) {
                out.append(char)
            } else {
                out.append('%')
                out.append(HEX[value ushr 4])
                out.append(HEX[value and 0x0F])
            }
        }
        return out.toString()
    }

    /** 校验并规范化自定义搜索地址；空串由调用方视为“使用系统默认”。 */
    fun normalizeCustomUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        if (trimmed.any { it.isWhitespace() || it.isISOControl() }) return null
        if (!trimmed.contains("%s")) return null
        val candidate = if (SCHEME_REGEX.containsMatchIn(trimmed)) trimmed else "https://$trimmed"
        val lower = candidate.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null
        val afterScheme = candidate.substringAfter("://")
        val authority = afterScheme
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
        if (authority.isEmpty() || authority.contains('@')) return null
        val hostMatch = HOST_PORT_REGEX.matchEntire(authority) ?: return null
        val port = hostMatch.groupValues[1]
        if (port.isNotEmpty()) {
            val portNumber = port.toIntOrNull() ?: return null
            if (portNumber !in 1..65535) return null
        }
        return candidate
    }

    fun isValidCustomUrl(value: String): Boolean =
        value.isBlank() || normalizeCustomUrl(value) != null

    /** 生成搜索目标；查询词为空或自定义地址无效时返回 null / 回退系统默认。 */
    fun plan(query: String, engine: String?, customUrl: String? = null): BrowserSearchTarget? {
        if (query.isBlank()) return null
        val selected = engine?.trim().orEmpty().ifEmpty { ENGINE_SYSTEM }
        val template = when (selected) {
            ENGINE_SYSTEM -> return BrowserSearchTarget.System(query)
            ENGINE_BAIDU, ENGINE_SOGOU, ENGINE_BING, ENGINE_GOOGLE -> ENGINE_TEMPLATES[selected]
            ENGINE_CUSTOM -> normalizeCustomUrl(customUrl) ?: return BrowserSearchTarget.System(query)
            else -> return BrowserSearchTarget.System(query)
        } ?: return BrowserSearchTarget.System(query)
        return BrowserSearchTarget.OpenUrl(template.replace("%s", encodeQuery(query)))
    }

    /**
     * 从超级小爱传给浏览器的搜索地址中提取查询词。
     *
     * 仅接受 https 且同时包含 `word` 与 `bd_ck` 参数的地址，避免误改普通网页链接。
     */
    fun extractQueryFromXiaoAiSearchUrl(data: String?): String? {
        val raw = data?.trim().orEmpty()
        if (raw.isEmpty() || !raw.startsWith("https://", ignoreCase = true)) return null
        val queryStart = raw.indexOf('?')
        if (queryStart < 0) return null
        var query = raw.substring(queryStart + 1)
        val fragment = query.indexOf('#')
        if (fragment >= 0) query = query.substring(0, fragment)
        var word: String? = null
        var hasBdCk = false
        for (pair in query.split('&')) {
            val separator = pair.indexOf('=')
            val key = if (separator >= 0) pair.substring(0, separator) else pair
            val value = if (separator >= 0) pair.substring(separator + 1) else ""
            if (key == "word") word = value
            if (key == "bd_ck") hasBdCk = true
        }
        if (!hasBdCk || word.isNullOrEmpty()) return null
        val decoded = runCatching { java.net.URLDecoder.decode(word, "UTF-8") }.getOrNull()
            ?: return null
        return decoded.takeIf { it.isNotBlank() }
    }
}
