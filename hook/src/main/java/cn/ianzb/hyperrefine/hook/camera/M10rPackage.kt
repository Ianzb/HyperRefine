package cn.ianzb.hyperrefine.hook.camera

import android.content.pm.PackageManager
import android.util.Base64
import java.io.InputStream

/**
 * M10-R 离线模型包（独立 APK）的身份、版本与签名固定值。
 * 包名与 Provider 沿用上游模型包标识，来源与许可见根目录 NOTICE.md。
 */
object M10rPackage {
    const val NAME = "com.hypermax.m10r"
    const val PROVIDER_AUTHORITY = "com.hypermax.m10r.render"
    const val VERSION = 2
    const val PREVIEW_ASSET = "leica_filter_param_m10r_preview.bin"

    private const val RELEASE_CERT_BASE64 = "pJxf+r8VlvTcrQN6GoLQdZKde6iamt7P3v6ru5R5afM="
    private val releaseCert: ByteArray by lazy { Base64.decode(RELEASE_CERT_BASE64, Base64.DEFAULT) }

    fun isRelease(pm: PackageManager): Boolean = runCatching {
        pm.hasSigningCertificate(NAME, releaseCert, PackageManager.CERT_INPUT_SHA256)
    }.getOrDefault(false)

    fun isTrusted(pm: PackageManager, openAsset: (String) -> InputStream?): Boolean {
        if (isRelease(pm)) return true
        val pin = runCatching { openAsset("m10r.cert")?.use { it.readBytes() } }.getOrNull() ?: return false
        return runCatching {
            pm.hasSigningCertificate(NAME, pin, PackageManager.CERT_INPUT_SHA256)
        }.getOrDefault(false)
    }
}
