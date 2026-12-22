package cn.ianzb.hyperrefine.hook.fido

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * 通行密钥资产链接（DAL）闸门。
 *
 * 伪造成功响应之前，按标准 Digital Asset Links 语义核验
 * `(rp, packageName, 签名指纹)`：读取 RP 的 `assetlinks.json`（每 URL 进程内缓存一次），
 * 要求存在 `delegate_permission/common.get_login_creds` 关系、目标为 `android_app`、
 * 包名一致且 SHA-256 指纹匹配。浏览器（namespace=web）流直接放行；
 * 拒绝时返回与真机一致的失败响应体，由宿主走原生失败路径。
 */
internal class FidoAssetlinkGate(
    private val fetch: (String) -> String? = ::httpGet,
) {

    private val declarationCache = HashMap<String, JSONArray>()

    /** 解析表单并返回伪造响应体（通过体或忠实失败体）。 */
    fun forgeResponse(formBody: String?): String {
        val fields = parseForm(formBody)
        val verdict = check(
            rp = fields["rp"],
            pkg = fields["packageName"],
            fingerprint = fields["fingerprints"],
            assetlinkUrlListJson = fields["assetlinkUrlList"],
            isBrowser = fields["namespace"] == "web",
        )
        return if (verdict == PASS) FidoPolicy.FORGED_ASSETLINK_BODY else denyBody(verdict, fields["packageName"])
    }

    fun check(
        rp: String?,
        pkg: String?,
        fingerprint: String?,
        assetlinkUrlListJson: String?,
        isBrowser: Boolean,
    ): Int {
        if (rp.isNullOrEmpty()) return DENY_UNLISTED
        if (isBrowser) return PASS
        if (pkg.isNullOrEmpty()) return DENY_UNLISTED
        return dalCheck(rp, pkg, fingerprint, assetlinkUrlListJson)
    }

    private fun dalCheck(
        rp: String,
        pkg: String,
        fingerprint: String?,
        assetlinkUrlListJson: String?,
    ): Int {
        var verdict = DENY_UNLISTED
        var packageSeen = false
        for (url in declarationUrls(rp, assetlinkUrlListJson)) {
            val declarations = declarations(url)
            for (i in 0 until declarations.length()) {
                val entry = declarations.optJSONObject(i) ?: continue
                if (!arrayContains(entry.optJSONArray("relation"), REL_LOGIN_CREDS)) continue
                val target = entry.optJSONObject("target") ?: continue
                if (target.optString("namespace") != "android_app") continue
                if (target.optString("package_name") != pkg) continue
                packageSeen = true
                val fingerprints = target.optJSONArray("sha256_cert_fingerprints")
                if (fingerprints != null) {
                    for (j in 0 until fingerprints.length()) {
                        if (fingerprintEquals(fingerprints.optString(j, null), fingerprint)) {
                            verdict = PASS
                            break
                        }
                    }
                }
                if (verdict == PASS) break
            }
            if (verdict == PASS) break
        }
        return if (verdict != PASS && packageSeen) DENY_FINGERPRINT else verdict
    }

    private fun declarations(url: String): JSONArray {
        synchronized(declarationCache) {
            declarationCache[url]?.let { return it }
        }
        val document = fetch(url) ?: return JSONArray()
        val parsed = runCatching { JSONArray(document) }.getOrNull() ?: return JSONArray()
        synchronized(declarationCache) {
            declarationCache[url] = parsed
        }
        return parsed
    }

    /**
     * 声明地址：恒查 `<rp>/.well-known/assetlinks.json`；请求体中的 assetlinkUrlList
     * 只采信 rp 同域（含子域）的 https 地址，防止调用方注入私有声明地址。
     */
    private fun declarationUrls(rp: String?, assetlinkUrlListJson: String?): List<String> {
        val result = LinkedHashSet<String>()
        if (rp != null && RP_PATTERN.matches(rp)) {
            result.add("https://$rp/.well-known/assetlinks.json")
        }
        if (!assetlinkUrlListJson.isNullOrEmpty()) {
            try {
                val entries = JSONArray(assetlinkUrlListJson)
                for (i in 0 until entries.length()) {
                    val url = entries.optString(i, null)
                    if (url != null && url.startsWith("https://") &&
                        inRpDomain(url, rp) && url !in result
                    ) {
                        result.add(url)
                    }
                }
            } catch (_: Throwable) {
                // 非 JSON 列表时仅使用默认声明地址
            }
        }
        return result.toList()
    }

    private fun inRpDomain(url: String, rp: String?): Boolean {
        if (rp.isNullOrEmpty()) return false
        return runCatching {
            val host = URL(url).host
            host != null && (host == rp || host.endsWith(".$rp"))
        }.getOrDefault(false)
    }

    private fun parseForm(body: String?): Map<String, String> {
        val result = HashMap<String, String>()
        if (body == null) return result
        for (part in body.split("&")) {
            val separator = part.indexOf('=')
            if (separator <= 0) continue
            val key = decodeFormComponent(part.substring(0, separator))
            val value = decodeFormComponent(part.substring(separator + 1))
            result[key] = value
        }
        return result
    }

    private fun decodeFormComponent(raw: String): String =
        runCatching { URLDecoder.decode(raw, StandardCharsets.UTF_8) }.getOrDefault(raw)

    private fun arrayContains(array: JSONArray?, value: String): Boolean {
        if (array == null) return false
        for (i in 0 until array.length()) {
            if (array.optString(i, null) == value) return true
        }
        return false
    }

    private fun fingerprintEquals(left: String?, right: String?): Boolean {
        val normalizedLeft = FidoPolicy.normalizeFingerprint(left)
        val normalizedRight = FidoPolicy.normalizeFingerprint(right)
        return normalizedLeft.isNotEmpty() && normalizedLeft == normalizedRight
    }

    companion object {
        const val PASS = 0
        const val DENY_UNLISTED = 1
        const val DENY_FINGERPRINT = 2

        private const val REL_LOGIN_CREDS = "delegate_permission/common.get_login_creds"
        private const val FETCH_TIMEOUT_MS = 5000
        private const val MAX_BYTES = 65536
        private val RP_PATTERN = Regex("[a-zA-Z0-9.-]+")

        fun denyBody(verdict: Int, pkg: String?): String = runCatching {
            JSONObject().apply {
                put("code", 210003)
                if (verdict == DENY_FINGERPRINT) {
                    put("desc", "fingerprints not match")
                    put("msg", "fingerprints not match")
                } else {
                    put("desc", "asset_not_support")
                    put("msg", "cannot be fount packagename:" + (pkg ?: ""))
                }
            }.toString()
        }.getOrElse { """{"code":210003,"desc":"asset_not_support"}""" }

        private fun httpGet(url: String): String? {
            var connection: HttpURLConnection? = null
            return try {
                connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = FETCH_TIMEOUT_MS
                    readTimeout = FETCH_TIMEOUT_MS
                    useCaches = false
                    setRequestProperty("Accept", "application/json")
                }
                if (connection.responseCode != 200) return null
                val input = connection.inputStream
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                var total = 0
                while (total < MAX_BYTES) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    val allowed = minOf(read, MAX_BYTES - total)
                    output.write(buffer, 0, allowed)
                    total += allowed
                }
                try {
                    input.close()
                } catch (_: Throwable) {
                }
                String(output.toByteArray(), StandardCharsets.UTF_8)
            } catch (_: Throwable) {
                null
            } finally {
                try {
                    connection?.disconnect()
                } catch (_: Throwable) {
                }
            }
        }
    }
}
