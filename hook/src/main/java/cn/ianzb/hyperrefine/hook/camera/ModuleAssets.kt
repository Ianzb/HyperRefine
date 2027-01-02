package cn.ianzb.hyperrefine.hook.camera

import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile

/** 从模块 APK 读取 assets，供注入到目标进程的 Hook 使用。 */
internal object ModuleAssets {
    private const val MAX_BYTES = 8 * 1024 * 1024
    private val cache = ConcurrentHashMap<String, ByteArray>()

    private fun valid(name: String): Boolean =
        name.isNotEmpty() && !name.startsWith("/") && !name.contains("..")

    fun read(name: String): ByteArray? {
        if (!valid(name)) return null
        cache[name]?.let { return it }
        val path = HookHelper.moduleApkPath() ?: return null
        val bytes = runCatching {
            ZipFile(path).use { zip ->
                val entry = zip.getEntry("assets/$name") ?: return@use null
                zip.getInputStream(entry).use { input ->
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_BYTES) return@use null
                        out.write(buffer, 0, count)
                    }
                    out.toByteArray()
                }
            }
        }.onFailure {
            HookHelper.log("${M3Contract.TAG}: read module asset $name failed", it)
        }.getOrNull() ?: return null
        val existing = cache.putIfAbsent(name, bytes)
        return existing ?: bytes
    }

    fun open(name: String): InputStream? = read(name)?.let(::ByteArrayInputStream)

    fun has(name: String): Boolean {
        if (!valid(name)) return false
        if (cache.containsKey(name)) return true
        val path = HookHelper.moduleApkPath() ?: return false
        return runCatching { ZipFile(path).use { it.getEntry("assets/$name") != null } }.getOrDefault(false)
    }
}
