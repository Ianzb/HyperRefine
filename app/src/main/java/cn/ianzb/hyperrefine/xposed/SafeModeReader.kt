package cn.ianzb.hyperrefine.xposed

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import cn.ianzb.hyperrefine.hook.safemode.SafeModePolicy
import io.github.libxposed.service.XposedService

/**
 * App 侧维护 hook 兜底（安全模式）状态。
 *
 * libxposed 远程偏好在 hooked app 内**只读**，hook 侧无法写入，因此改为：
 * - 目标进程在 hook 初始化前先发送一次启动信号，并在装载 hook 后补发生效状态（见 [HookStatusReceiver]），App 借此记录一次「进程启动」；
 * - 启动发生在窗口内的重复启动视为一次疑似 hook 崩溃，累计到阈值后把 `safe_mode_<pkg>` 写入远程偏好；
 * - hook 侧下次启动读到该标记即跳过全部 hook。
 *
 * 计数与开关以 App 本地（普通偏好）为准，再把安全模式开关单向同步到远程偏好 `GROUP`，
 * 供 hook 侧读取；手动开关同样生效。
 */
object SafeModeReader {

    /** 远程偏好分组名，需与 hook 侧 `SafeModeManager.GROUP` 一致。 */
    const val GROUP = "hyperrefine_safe_mode"

    private const val PREFS_NAME = "safe_mode_store"
    private const val SAFE_PREFIX = "safe_mode_"
    private const val COUNT_PREFIX = "crash_count_"
    private const val LAST_PREFIX = "last_start_"
    private const val USER_RESTART_PREFIX = "user_restart_"
    private const val START_TOKEN_PREFIX = "last_start_token_"

    @Volatile
    private var service: XposedService? = null

    private var prefs: SharedPreferences? = null

    /** 当前处于安全模式（hook 被自动禁用）的包名集合。 */
    var safeModePackages by mutableStateOf<Set<String>>(emptySet())
        private set

    fun initialize(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        refresh()
    }

    fun attach(service: XposedService?) {
        this.service = service
        refresh()
        syncToRemote()
    }

    /** 重新读取本地安全模式状态。 */
    fun refresh() {
        safeModePackages = readSafeSet()
    }

    internal fun backupEnabledPackages(): Set<String> = readSafeSet()

    internal fun restoreEnabledPackages(packages: Set<String>) {
        val previous = readSafeSet()
        val restored = packages.mapTo(HashSet()) { SafeModePolicy.canonical(it) }
        val enabled = restored - previous
        val disabled = previous - restored
        prefs?.edit {
            disabled.forEach { packageName ->
                remove("$SAFE_PREFIX$packageName")
                removeLegacySafeKey(packageName)
            }
            enabled.forEach { packageName ->
                putBoolean("$SAFE_PREFIX$packageName", true)
                removeLegacySafeKey(packageName)
            }
            (enabled + disabled).forEach { packageName ->
                remove("$COUNT_PREFIX$packageName")
                remove("$LAST_PREFIX$packageName")
                remove("$USER_RESTART_PREFIX$packageName")
                remove("$START_TOKEN_PREFIX$packageName")
            }
        }
        refresh()
        syncToRemote()
    }

    fun isInSafeMode(packageName: String): Boolean =
        SafeModePolicy.canonical(packageName) in safeModePackages

    /** 最近一次记录的崩溃次数。 */
    fun crashCount(packageName: String): Int =
        prefs?.getInt("$COUNT_PREFIX${SafeModePolicy.canonical(packageName)}", 0) ?: 0

    /** 用户在应用内主动重启目标应用（含「重启系统界面」）时调用；其后 30s 内的启动免计。 */
    fun noteUserRestart(packageName: String) {
        if (!SafeModePolicy.isWhitelisted(packageName)) return
        val pkg = SafeModePolicy.canonical(packageName)
        prefs?.edit { putLong("$USER_RESTART_PREFIX$pkg", System.currentTimeMillis()) }
    }

    /**
     * 记录一次目标进程启动。窗口内的重复启动累计为疑似崩溃，达到阈值即置安全模式并同步到远程偏好。
     *
     * [processName] 含 `:` 的子进程（如 `com.android.systemui:plugin`）不参与计数，
     * 避免与主进程的上报混合造成误判。
     * [startToken] 同一次进程启动的早期信号与生效状态上报共用，重复上报不重复计数。
     */
    fun recordProcessStart(
        packageName: String,
        processName: String = packageName,
        startToken: String? = null,
    ) {
        if (!SafeModePolicy.shouldCountStart(packageName, processName)) return
        val pkg = SafeModePolicy.canonical(packageName)
        val p = prefs ?: return
        if (!startToken.isNullOrBlank() &&
            p.getString("$START_TOKEN_PREFIX$pkg", null) == startToken
        ) {
            return
        }
        val now = System.currentTimeMillis()
        // 用户主动重启后的首次启动：记为一次正常启动，不参与崩溃计数。
        val userRestartAt = p.getLong("$USER_RESTART_PREFIX$pkg", 0L)
        if (userRestartAt != 0L && now - userRestartAt in 0..SafeModePolicy.USER_RESTART_GRACE_MS) {
            p.edit {
                putLong("$LAST_PREFIX$pkg", now)
                putInt("$COUNT_PREFIX$pkg", 1)
                remove("$USER_RESTART_PREFIX$pkg")
                if (!startToken.isNullOrBlank()) {
                    putString("$START_TOKEN_PREFIX$pkg", startToken)
                }
            }
            refresh()
            syncToRemote()
            return
        }
        val last = p.getLong("$LAST_PREFIX$pkg", 0L)
        val count = if (last != 0L && now - last in 0..SafeModePolicy.SURVIVE_WINDOW_MS) {
            p.getInt("$COUNT_PREFIX$pkg", 0) + 1
        } else {
            1
        }
        p.edit {
            putLong("$LAST_PREFIX$pkg", now)
            putInt("$COUNT_PREFIX$pkg", count)
            if (!startToken.isNullOrBlank()) {
                putString("$START_TOKEN_PREFIX$pkg", startToken)
            }
            if (count >= SafeModePolicy.thresholdFor(pkg)) {
                putBoolean("$SAFE_PREFIX$pkg", true)
                removeLegacySafeKey(pkg)
            }
        }
        refresh()
        syncToRemote()
    }

    /** 退出安全模式并清空该包的崩溃计数。 */
    fun reset(packageName: String) = setSafeMode(packageName, false)

    /**
     * 手动启用 / 关闭某应用的安全模式。
     *
     * 启用后 hook 进程会在下次启动时跳过该包全部 hook；关闭时同时清空崩溃计数。
     */
    fun setSafeMode(packageName: String, enabled: Boolean) {
        val pkg = SafeModePolicy.canonical(packageName)
        val p = prefs ?: return
        p.edit {
            if (enabled) {
                putBoolean("$SAFE_PREFIX$pkg", true)
                removeLegacySafeKey(pkg)
            } else {
                remove("$SAFE_PREFIX$pkg")
                removeLegacySafeKey(pkg)
                remove("$COUNT_PREFIX$pkg")
                remove("$LAST_PREFIX$pkg")
                remove("$USER_RESTART_PREFIX$pkg")
                remove("$START_TOKEN_PREFIX$pkg")
            }
        }
        refresh()
        syncToRemote()
    }

    /** 退出全部安全模式。 */
    fun resetAll() {
        prefs?.edit { clear() }
        refresh()
        syncToRemote()
    }

    private fun SharedPreferences.Editor.removeLegacySafeKey(packageName: String) {
        if (packageName == "system") remove("${SAFE_PREFIX}android")
    }

    private fun readSafeSet(): Set<String> =
        prefs?.all
            ?.filter { it.key.startsWith(SAFE_PREFIX) && it.value == true }
            ?.keys
            ?.mapTo(HashSet()) { SafeModePolicy.canonical(it.removePrefix(SAFE_PREFIX)) }
            ?: emptySet()

    /** 把本地安全模式开关同步到远程偏好，供 hook 侧读取。 */
    private fun syncToRemote() {
        val remote = runCatching { service?.getRemotePreferences(GROUP) }.getOrNull() ?: return
        val localSafe = readSafeSet()
        try {
            remote.edit {
                remote.all.keys
                    .filter { it.startsWith(SAFE_PREFIX) }
                    .forEach { key ->
                        val canonical = SafeModePolicy.canonical(key.removePrefix(SAFE_PREFIX))
                        if (canonical !in localSafe || key != "$SAFE_PREFIX$canonical") {
                            remove(key)
                        }
                    }
                localSafe.forEach { putBoolean("$SAFE_PREFIX$it", true) }
            }
        } catch (_: Throwable) {
        }
    }
}
