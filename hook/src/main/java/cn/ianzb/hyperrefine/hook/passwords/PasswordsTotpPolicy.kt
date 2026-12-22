package cn.ianzb.hyperrefine.hook.passwords

import org.json.JSONObject

/**
 * 动态令牌云同步的纯 JVM 编码 / 解析策略。
 *
 * 信封内层 payload 是带标记的 JSON；无法解析或字段不完整时返回 null，
 * 调用方保留宿主原值，不把半成品写进记录或数据库。
 */
internal object PasswordsTotpPolicy {

    const val PAYLOAD_MARKER = "__mfptp"
    const val BLOB_TOTP_KEY = "t"
    const val EXT_STR_NEEDLE = "syncExtensionStr1"
    const val PASSWORD_RECORD_URI = "content://miui.autofill/password_record"

    const val RESYNC_PREFS = "hyperrefine_passwords_totp"
    const val RESYNC_KEY = "resync_envelope_done"

    const val COL_SECRET = "totpSecret"
    const val COL_ALGORITHM = "totpAlgorithm"
    const val COL_ISSUER = "totpIssuer"
    const val COL_DIGITS = "totpDigits"
    const val DEFAULT_DIGITS = 6

    data class Payload(
        val secret: String,
        val algorithm: String?,
        val issuer: String?,
        val digits: Int,
    )

    fun buildPayload(
        secret: String,
        algorithm: String?,
        issuer: String?,
        digits: Int?,
    ): String? {
        if (secret.isEmpty()) return null
        return runCatching {
            JSONObject().apply {
                put(PAYLOAD_MARKER, 1)
                put("s", secret)
                if (!algorithm.isNullOrEmpty()) put("a", algorithm)
                if (!issuer.isNullOrEmpty()) put("i", issuer)
                put("d", digits ?: DEFAULT_DIGITS)
            }.toString()
        }.getOrNull()
    }

    fun extractPayload(payload: String): Payload? {
        if (payload.isEmpty()) return null
        return runCatching {
            val json = JSONObject(payload)
            if (json.optInt(PAYLOAD_MARKER, 0) != 1) return@runCatching null
            val secret = json.optString("s", "")
            if (secret.isEmpty()) return@runCatching null
            Payload(
                secret = secret,
                algorithm = if (json.has("a")) json.optString("a", "") else null,
                issuer = if (json.has("i")) json.optString("i", "") else null,
                digits = json.optInt("d", DEFAULT_DIGITS),
            )
        }.getOrNull()
    }

    /** 上传包装后的 blob JSON 是否仍是可解析对象。 */
    fun hasTotpEnvelope(blob: String): Boolean = runCatching {
        JSONObject(blob).has(BLOB_TOTP_KEY)
    }.getOrDefault(false)

    fun putEnvelope(blob: String, envelope: String): String? = runCatching {
        val json = JSONObject(blob)
        json.put(BLOB_TOTP_KEY, envelope)
        json.toString()
    }.getOrNull()
}
