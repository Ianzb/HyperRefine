package cn.ianzb.hyperrefine.prefs

import android.content.Context
import android.os.ParcelFileDescriptor
import android.util.Log
import cn.ianzb.hyperrefine.hook.home.HomeKeys
import io.github.libxposed.service.XposedService
import java.io.File
import java.io.FileOutputStream
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 把纯原生桌面进程无法通过 Java 偏好读取的开关镜像到原生可读文件。
 *
 * 纯原生桌面（无 classes.dex）只会加载 `libnativehook.so`，不会运行 Java Xposed 入口。
 * 原生库默认关闭，只在配置文件中读到 `home_hide_recents_world_circulate=1` 时才启用补丁；
 * 任何缺文件/非法值都按关闭处理。
 *
 * 桌面是 directBootAware 进程，可能在首次解锁前就启动，此时外部媒体存储不可读。
 * 因此额外通过 Root 把同一配置原子写入 `/data/user_de/0/com.miui.home/files/`（设备保护
 * 存储，解锁前即可读），并保留外部媒体目录与 LSPosed 远程文件作为降级通道。
 */
object HomeNativeConfigMirror {

    const val FILE_NAME = "hyperrefine-native.conf"
    internal const val DEVICE_PROTECTED_CONFIG_PATH =
        "/data/user_de/0/com.miui.home/files/$FILE_NAME"
    private const val TAG = "HyperRefineNativeConfig"
    private const val KEY = HomeKeys.HIDE_RECENTS_WORLD_CIRCULATE

    private val lock = Any()
    private val deviceExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "HyperRefineHomeConfig").apply { isDaemon = true }
    }

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var service: XposedService? = null

    private var lastLocalContent: String? = null
    private var lastRemoteContent: String? = null
    private var lastDeviceContent: String? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        Log.i(TAG, "init key=$KEY enabled=${PrefsStore.getBoolean(KEY, false)}")
        onPrefsChanged()
    }

    fun onServiceBound(service: XposedService) {
        this.service = service
        synchronized(lock) { lastRemoteContent = null }
        Log.i(TAG, "xposed service bound; remote config channel active file=$FILE_NAME")
        onPrefsChanged()
    }

    fun onServiceDied() {
        service = null
        synchronized(lock) { lastRemoteContent = null }
        Log.w(TAG, "xposed service died; remote config channel unavailable until rebound")
    }

    /** 偏好变更后调用；内容未变化且文件仍存在时不重复写盘。 */
    fun onPrefsChanged(storageKey: String? = null) {
        // 仅批量同步或桌面开关变更时访问文件，避免滑块拖动触发外部存储查询。
        if (storageKey != null && storageKey != PrefsStore.key(KEY)) return
        val enabled = PrefsStore.getBoolean(KEY, false)
        val content = render(enabled)
        syncLocal(content, enabled)
        syncRemote(content, enabled)
        syncDeviceProtected(content, enabled)
    }

    internal fun render(enabled: Boolean): String =
        "# HyperRefine native config (auto-generated)\n" +
            "version=1\n" +
            "$KEY=${if (enabled) "1" else "0"}\n"

    /** 通过 Root 在原生命名空间中原子替换设备保护配置，属主与桌面数据目录一致。 */
    internal fun deviceProtectedCommand(content: String): String {
        val encoded = Base64.getEncoder().encodeToString(content.toByteArray(Charsets.UTF_8))
        val pkg = HomeKeys.TARGET_PACKAGE
        return """
            set -e
            umask 077
            cd /data/user_de/0/$pkg
            owner=${'$'}(stat -c '%u:%g' .)
            if [ ! -d files ]; then
              mkdir files
              chown "${'$'}owner" files
              restorecon files
            fi
            tmp=files/.$FILE_NAME.tmp
            rm -f "${'$'}tmp"
            printf '%s' '$encoded' | base64 -d > "${'$'}tmp"
            chown "${'$'}owner" "${'$'}tmp"
            chmod 600 "${'$'}tmp"
            mv -fT "${'$'}tmp" files/$FILE_NAME
            restorecon "files/$FILE_NAME"
        """.trimIndent()
    }

    private fun syncDeviceProtected(content: String, enabled: Boolean) {
        synchronized(lock) {
            if (lastDeviceContent == content) return
            lastDeviceContent = content
        }
        try {
            deviceExecutor.execute {
                val synced = writeDeviceProtected(content)
                if (synced) {
                    Log.i(
                        TAG,
                        "device-protected config synced enabled=$enabled path=$DEVICE_PROTECTED_CONFIG_PATH",
                    )
                } else {
                    Log.w(TAG, "device-protected config sync failed; external media channel remains active")
                    synchronized(lock) {
                        if (lastDeviceContent == content) lastDeviceContent = null
                    }
                }
            }
        } catch (t: Throwable) {
            synchronized(lock) {
                if (lastDeviceContent == content) lastDeviceContent = null
            }
            Log.w(TAG, "device-protected config schedule failed", t)
        }
    }

    private fun writeDeviceProtected(content: String): Boolean {
        val command = deviceProtectedCommand(content)
        if (runRootCommand(listOf("su", "-M", "-c", command), warnOnFailure = false)) return true
        return runRootCommand(listOf("su", "-c", command), warnOnFailure = true)
    }

    private fun runRootCommand(argv: List<String>, warnOnFailure: Boolean): Boolean {
        val process = try {
            ProcessBuilder(argv).redirectErrorStream(true).start()
        } catch (t: Throwable) {
            if (warnOnFailure) Log.w(TAG, "root config sync unavailable", t)
            return false
        }
        return try {
            val finished = process.waitFor(10, TimeUnit.SECONDS)
            val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
            if (!finished) {
                process.destroyForcibly()
                if (warnOnFailure) Log.w(TAG, "root config sync timed out")
                false
            } else if (process.exitValue() != 0) {
                if (warnOnFailure) {
                    Log.w(TAG, "root config sync exit=${process.exitValue()} output=${output.take(200)}")
                }
                false
            } else {
                true
            }
        } catch (t: Throwable) {
            process.destroyForcibly()
            if (warnOnFailure) Log.w(TAG, "root config sync failed", t)
            false
        }
    }

    private fun syncLocal(content: String, enabled: Boolean) {
        val context = appContext ?: return
        val dir = context.getExternalMediaDirs()?.firstOrNull() ?: return
        synchronized(lock) {
            val file = File(dir, FILE_NAME)
            if (lastLocalContent == content && file.exists()) return
            try {
                if (!dir.exists() && !dir.mkdirs()) {
                    Log.w(TAG, "local dir unavailable: ${dir.absolutePath}")
                    return
                }
                val tmp = File(dir, "$FILE_NAME.tmp")
                FileOutputStream(tmp).use { output ->
                    output.write(content.toByteArray(Charsets.UTF_8))
                    output.flush()
                    output.fd.sync()
                }
                if (!tmp.renameTo(file)) {
                    tmp.delete()
                    Log.w(TAG, "local config atomic replace failed; existing config preserved")
                    return
                }
                file.setReadable(true, false)
                lastLocalContent = content
                Log.i(TAG, "local config synced enabled=$enabled path=${file.absolutePath}")
            } catch (t: Throwable) {
                Log.w(TAG, "local config sync failed", t)
            }
        }
    }

    private fun syncRemote(content: String, enabled: Boolean) {
        val target = service ?: return
        synchronized(lock) {
            if (lastRemoteContent == content) return
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(target.openRemoteFile(FILE_NAME)).use { output ->
                    output.write(content.toByteArray(Charsets.UTF_8))
                    output.flush()
                }
                lastRemoteContent = content
                Log.i(TAG, "remote config synced enabled=$enabled file=$FILE_NAME")
            } catch (t: Throwable) {
                Log.w(TAG, "remote config sync failed (local channel remains active)", t)
            }
        }
    }
}
