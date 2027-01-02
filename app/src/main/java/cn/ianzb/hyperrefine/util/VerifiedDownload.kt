package cn.ianzb.hyperrefine.util

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * 按固定大小与 SHA-256 校验的断点续传下载。
 *
 * 目标文件或临时文件由调用方决定，所有路径都保留在各自缓存子目录内。
 */
internal object VerifiedDownload {
    private const val HEX = "0123456789abcdef"

    fun digestMatches(file: File, expected: String): Boolean {
        if (!file.isFile) return false
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(65536)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            val bytes = digest.digest()
            val out = CharArray(bytes.size * 2)
            for (i in bytes.indices) {
                val value = bytes[i].toInt() and 0xFF
                out[i * 2] = HEX[value ushr 4]
                out[i * 2 + 1] = HEX[value and 0x0F]
            }
            String(out).equals(expected, ignoreCase = true)
        } catch (t: IOException) {
            false
        } catch (t: NoSuchAlgorithmException) {
            false
        }
    }

    fun verified(file: File, size: Long, sha256: String): Boolean =
        file.isFile && file.length() == size && digestMatches(file, sha256)

    suspend fun download(
        target: File,
        part: File,
        url: String,
        size: Long,
        sha256: String,
        onProgress: suspend (Int) -> Unit = {},
    ): Boolean = withContext(Dispatchers.IO) {
        if (size <= 0) return@withContext false
        if (verified(target, size, sha256)) {
            onProgress(100)
            return@withContext true
        }
        val dir = target.parentFile ?: return@withContext false
        if (dir.exists() && !dir.isDirectory) return@withContext false
        if (!dir.exists() && !dir.mkdirs()) return@withContext false
        if (part.exists() && part.length() >= size) part.delete()
        var offset = if (part.isFile) part.length().coerceAtLeast(0L) else 0L
        var connection: HttpURLConnection? = null
        val completion = currentCoroutineContext()[Job]?.invokeOnCompletion {
            try {
                connection?.disconnect()
            } catch (_: Exception) {
            }
        }
        try {
            if (offset > 0) onProgress((offset * 99 / size).toInt())
            val opened = URL(url).openConnection()
            if (opened !is HttpURLConnection) throw IOException("Unsupported download URL")
            val conn = opened
            connection = conn
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.useCaches = false
            conn.setRequestProperty("Accept-Encoding", "identity")
            if (offset > 0) conn.setRequestProperty("Range", "bytes=$offset-")
            val status = conn.responseCode
            if (status == 200) {
                offset = 0L
            } else if (status != 206 || conn.getHeaderField("Content-Range") !=
                "bytes $offset-${size - 1}/$size"
            ) {
                throw IOException("Unexpected download response $status")
            }
            currentCoroutineContext().ensureActive()
            conn.inputStream.use { input ->
                FileOutputStream(part, offset > 0).use { out ->
                    val buffer = ByteArray(65536)
                    var total = offset
                    var previous = (offset * 99 / size).toInt()
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > size) throw IOException("Download interrupted")
                        out.write(buffer, 0, count)
                        val percent = (total * 99 / size).toInt()
                        if (percent != previous) {
                            previous = percent
                            onProgress(percent)
                        }
                    }
                    if (total != size) throw IOException("Incomplete download")
                }
            }
            if (!verified(part, size, sha256)) {
                part.delete()
                throw IOException("Download hash mismatch")
            }
            if (target.exists() && !target.delete()) throw IOException("Cannot replace downloaded file")
            if (!part.renameTo(target)) throw IOException("Cannot save downloaded file")
            onProgress(100)
            true
        } catch (t: CancellationException) {
            throw t
        } catch (t: Exception) {
            currentCoroutineContext().ensureActive()
            false
        } finally {
            completion?.dispose()
            try {
                connection?.disconnect()
            } catch (_: Exception) {
            }
        }
    }
}
