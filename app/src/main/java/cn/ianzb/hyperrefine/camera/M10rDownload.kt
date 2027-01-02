package cn.ianzb.hyperrefine.camera

import cn.ianzb.hyperrefine.hook.camera.M10rPackage
import cn.ianzb.hyperrefine.util.VerifiedDownload
import java.io.File

/** 下载并校验固定的 M10-R 离线模型包；上游来源与许可见根目录 NOTICE.md。 */
internal object M10rDownload {
    const val VERSION = M10rPackage.VERSION
    // 上游模型包固定发布地址，来源与许可见根目录 NOTICE.md。
    const val URL_APK =
        "https://github.com/LDS-XiaoYe/HyperMax/releases/download/m10r-v1.1/HyperMax-M10R.apk"
    const val SIZE = 74920872L
    // 固定已签名的发布包，同时校验清单、签名证书与两个模型。
    const val SHA256 = "5d7b1db7fef1ec9fabb4ca103a9647c1dc6d618505b790fb38b206839a9b1000"

    fun apk(cache: File): File = File(cache, "m10r/M10R-Model.apk")

    fun part(cache: File): File = File(cache, "m10r/m10r-$VERSION.part")

    fun digestMatches(file: File, expected: String): Boolean =
        VerifiedDownload.digestMatches(file, expected)

    fun verified(file: File, size: Long = SIZE, sha256: String = SHA256): Boolean =
        VerifiedDownload.verified(file, size, sha256)

    suspend fun download(
        cacheDir: File,
        onProgress: suspend (Int) -> Unit = {},
    ): Boolean = download(cacheDir, URL_APK, SIZE, SHA256, onProgress)

    internal suspend fun download(
        cacheDir: File,
        url: String,
        size: Long,
        sha256: String,
        onProgress: suspend (Int) -> Unit = {},
    ): Boolean = VerifiedDownload.download(
        target = apk(cacheDir),
        part = part(cacheDir),
        url = url,
        size = size,
        sha256 = sha256,
        onProgress = onProgress,
    )
}
