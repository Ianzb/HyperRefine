package cn.ianzb.hyperrefine.prefs

import android.content.Context
import android.os.ParcelFileDescriptor
import android.util.Log
import cn.ianzb.hyperrefine.hook.home.HomeKeys
import io.github.libxposed.service.XposedService
import java.io.File
import java.io.FileOutputStream

/**
 * 把纯原生桌面进程无法通过 Java 偏好读取的开关镜像到原生可读文件。
 *
 * 纯原生桌面（无 classes.dex）只会加载 `libnativehook.so`，不会运行 Java Xposed 入口。
 * 原生库默认关闭，只在 `Android/media/cn.ianzb.hyperrefine/hyperrefine-native.conf` 中读到
 * `home_hide_recents_world_circulate=1` 时才启用补丁；任何缺文件/非法值都按关闭处理。
 * 同时尽力写入 LSPosed 远程文件（与 `StatusBarArtworkOptions` 使用同一远程文件机制），
 * 远程文件不可用时不影响本地媒体目录通道。
 */
object HomeNativeConfigMirror {

    const val FILE_NAME = "hyperrefine-native.conf"
    private const val TAG = "HyperRefineNativeConfig"
    private const val KEY = HomeKeys.HIDE_RECENTS_WORLD_CIRCULATE

    private val lock = Any()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var service: XposedService? = null

    private var lastLocalContent: String? = null
    private var lastRemoteContent: String? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        onPrefsChanged()
    }

    fun onServiceBound(service: XposedService) {
        this.service = service
        synchronized(lock) { lastRemoteContent = null }
        onPrefsChanged()
    }

    fun onServiceDied() {
        service = null
        synchronized(lock) { lastRemoteContent = null }
    }

    /** 偏好变更后调用；内容未变化且文件仍存在时不重复写盘。 */
    fun onPrefsChanged(storageKey: String? = null) {
        // 仅批量同步或桌面开关变更时访问文件，避免滑块拖动触发外部存储查询。
        if (storageKey != null && storageKey != PrefsStore.key(KEY)) return
        val enabled = PrefsStore.getBoolean(KEY, false)
        val content = render(enabled)
        syncLocal(content, enabled)
        syncRemote(content, enabled)
    }

    internal fun render(enabled: Boolean): String =
        "# HyperRefine native config (auto-generated)\n" +
            "version=1\n" +
            "$KEY=${if (enabled) "1" else "0"}\n"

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
                    FileOutputStream(file).use { output ->
                        output.write(content.toByteArray(Charsets.UTF_8))
                        output.flush()
                        output.fd.sync()
                    }
                    tmp.delete()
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
