package cn.ianzb.hyperrefine.hook.fido

import org.json.JSONObject
import java.lang.reflect.Modifier
import java.util.ArrayDeque
import java.util.Base64
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Locale

/**
 * 通行密钥 hook 的纯 JVM 策略与定位常量。
 *
 * 所有格式化与改写逻辑保持幂等；无法解析的输入返回 null，由调用方保留宿主原值。
 */
internal object FidoPolicy {

    const val FORGED_ASSETLINK_BODY =
        """{"code":0,"desc":"","clientCacheDurationMills":180000}"""
    const val ASSETLINK_VERIFY_PATH = "/pass/verify/assetlink"
    const val VALIDATOR_NEEDLE = "vendor validate failed"
    const val CLIENT_DATA_NEEDLE = "webauthn."
    const val USER_SELECTED_NEEDLE = "setUserSelected isDiscoverCredential:"

    /** web 源组 RP 名单：保留机制，当前无启用对象。 */
    val WEB_RPS: List<String> = emptyList()

    const val APK_KEY_HASH_PREFIX = "android:apk-key-hash:"

    fun isAssetlinkVerifyUrl(url: String?): Boolean {
        if (url == null) return false
        return runCatching {
            val uri = java.net.URI(url)
            if (!"https".equals(uri.scheme, ignoreCase = true)) return@runCatching false
            if (uri.host.isNullOrBlank() || uri.userInfo != null) return@runCatching false
            val path = uri.path ?: return@runCatching false
            path == ASSETLINK_VERIFY_PATH || path == "$ASSETLINK_VERIFY_PATH/"
        }.getOrDefault(false)
    }

    fun isWebRp(rpId: String?): Boolean = rpId != null && rpId in WEB_RPS

    /**
     * 重写 origin：web 源组 RP 改为 https://<rpId>；其它应用把 apk-key-hash
     * 归一为无 padding 的 base64url。无需修改或无法解析时返回 null。
     */
    fun rewriteOrigin(origin: String?, rpId: String?): String? {
        if (origin.isNullOrEmpty()) return null
        if (isWebRp(rpId)) {
            return if (origin.startsWith("https://")) null else "https://$rpId"
        }
        if (origin.startsWith(APK_KEY_HASH_PREFIX)) {
            val normalized = runCatching {
                val hash = origin.substring(APK_KEY_HASH_PREFIX.length)
                val decoded = Base64.getDecoder().decode(hash.replace('-', '+').replace('_', '/'))
                APK_KEY_HASH_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(decoded)
            }.getOrNull() ?: return null
            return normalized.takeIf { it != origin }
        }
        return null
    }

    /** 在对象图（最大 [maxDepth] 层）中查找 web 源组 rpId。 */
    fun findWebRpInObject(root: Any?, maxDepth: Int): String? {
        if (root == null) return null
        val queue: ArrayDeque<Pair<Any, Int>> = ArrayDeque()
        val visited: MutableSet<Any> = Collections.newSetFromMap(IdentityHashMap())
        queue.add(root to 0)
        while (queue.isNotEmpty()) {
            val (obj, depth) = queue.removeFirst()
            if (!visited.add(obj)) continue
            if (obj is String) {
                if (isWebRp(obj)) return obj
                continue
            }
            val cls = obj.javaClass
            if (cls.isPrimitive || cls.isEnum || cls.isArray || cls.classLoader == null) continue
            if (depth >= maxDepth) continue
            for (field in cls.declaredFields) {
                if (Modifier.isStatic(field.modifiers)) continue
                val value = runCatching {
                    field.isAccessible = true
                    field.get(obj)
                }.getOrNull() ?: continue
                if (value is String) {
                    if (isWebRp(value)) return value
                } else if (depth < maxDepth) {
                    queue.add(value to depth + 1)
                }
            }
        }
        return null
    }

    /** 改写 clientData JSON 中的 origin；无变化或解析失败返回 null。 */
    fun fixClientData(clientDataJson: String, rpId: String?): String? {
        return runCatching {
            val json = JSONObject(clientDataJson)
            val oldOrigin = json.optString("origin", "")
            val newOrigin = rewriteOrigin(oldOrigin, rpId) ?: return@runCatching null
            if (newOrigin == oldOrigin) return@runCatching null
            json.put("origin", newOrigin)
            json.toString()
        }.getOrNull()
    }

    /** 指纹归一：去除冒号与空格并转大写。 */
    fun normalizeFingerprint(fingerprint: String?): String =
        fingerprint?.replace(":", "")?.replace(" ", "")?.uppercase(Locale.ROOT).orEmpty()
}
