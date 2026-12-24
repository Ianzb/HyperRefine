package cn.ianzb.hyperrefine.xposed

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import cn.ianzb.hyperrefine.hook.safemode.SafeModePolicy
import cn.ianzb.hyperrefine.hook.safemode.SafeModeStartPolicy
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
    private const val PKG_VERSION_PREFIX = "pkg_version_"
    private const val PKG_UPDATE_PREFIX = "pkg_update_"
    private const val MODULE_VERSION_PREFIX = "pkg_module_version_"

    @Volatile
    private var service: XposedService? = null

    private var prefs: SharedPreferences? = null

    @Volatile
    private var appContext: Context? = null

    /** 当前处于安全模式（hook 被自动禁用）的包名集合。 */
    var safeModePackages by mutableStateOf<Set<String>>(emptySet())
        private set

    fun initialize(context: Context) {
        appContext = context.applicationContext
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

    internal fun prepareRestoreUndo(): () -> Unit {
        val store = checkNotNull(prefs)
        val before = store.all
        return {
            store.edit {
                clear()
                with(cn.ianzb.hyperrefine.prefs.PrefsStore) {
                    before.forEach { (key, value) -> writeValue(key, value) }
                }
            }
            refresh()
            syncToRemote()
        }
    }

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
        safeInt(prefs, "$COUNT_PREFIX${SafeModePolicy.canonical(packageName)}", 0).coerceAtLeast(0)

    /** 用户在应用内主动重启目标应用（含「重启系统界面」）时调用；其后 30s 内的启动免计。 */
    @Synchronized
    fun noteUserRestart(packageName: String) {
        if (!SafeModePolicy.isWhitelisted(packageName)) return
        val pkg = SafeModePolicy.canonical(packageName)
        prefs?.edit { putLong("$USER_RESTART_PREFIX$pkg", System.currentTimeMillis()) }
    }

    /**
     * 记录一次目标进程启动。窗口内的重复启动累计为疑似崩溃，达到阈值即置安全模式并同步到远程偏好。
     *
     * [processName] 仅统计主进程（框架为 `system_server`），忽略独立命名及冒号子进程，
     * 避免与主进程的上报混合造成误判。包或模块更新、手动重启宽限与重复启动去重由
     * [SafeModeStartPolicy] 统一判定；已有安全模式状态不会因更新自动清除。
     */
    @Synchronized
    fun recordProcessStart(
        packageName: String,
        processName: String = packageName,
        startToken: String? = null,
    ) {
        if (!SafeModePolicy.shouldCountStart(packageName, processName)) return
        val pkg = SafeModePolicy.canonical(packageName)
        val p = prefs ?: return
        val state = readStartState(p, pkg)
        if (!startToken.isNullOrBlank() && startToken == state.lastStartToken) return
        val identity = packageIdentity(pkg)
        val outcome = SafeModeStartPolicy.evaluate(
            packageName = packageName,
            processName = processName,
            startToken = startToken,
            nowMs = System.currentTimeMillis(),
            state = state,
            identity = identity,
        )
        if (outcome.ignore) return
        val next = outcome.nextState
        p.edit {
            putLong("$LAST_PREFIX$pkg", next.lastStartAtMs)
            putInt("$COUNT_PREFIX$pkg", next.count)
            if (next.lastStartToken.isNullOrBlank()) {
                remove("$START_TOKEN_PREFIX$pkg")
            } else {
                putString("$START_TOKEN_PREFIX$pkg", next.lastStartToken)
            }
            if (next.userRestartAtMs == 0L) {
                remove("$USER_RESTART_PREFIX$pkg")
            } else {
                putLong("$USER_RESTART_PREFIX$pkg", next.userRestartAtMs)
            }
            putLong("$PKG_VERSION_PREFIX$pkg", next.identity.packageVersionCode)
            putLong("$PKG_UPDATE_PREFIX$pkg", next.identity.packageLastUpdateTime)
            putLong("$MODULE_VERSION_PREFIX$pkg", next.identity.moduleVersionCode)
            if (outcome.enterSafeMode) {
                putBoolean("$SAFE_PREFIX$pkg", true)
                removeLegacySafeKey(pkg)
            }
        }
        if (outcome.enterSafeMode) {
            refresh()
            syncToRemote()
        }
    }

    private fun readStartState(p: SharedPreferences, pkg: String): SafeModeStartPolicy.State =
        SafeModeStartPolicy.State(
            count = safeInt(p, "$COUNT_PREFIX$pkg", 0).coerceAtLeast(0),
            lastStartAtMs = safeLong(p, "$LAST_PREFIX$pkg", 0L),
            lastStartToken = safeString(p, "$START_TOKEN_PREFIX$pkg"),
            userRestartAtMs = safeLong(p, "$USER_RESTART_PREFIX$pkg", 0L),
            identity = SafeModeStartPolicy.PackageIdentity(
                packageVersionCode = safeLong(
                    p, "$PKG_VERSION_PREFIX$pkg",
                    SafeModeStartPolicy.PackageIdentity.UNKNOWN,
                ),
                packageLastUpdateTime = safeLong(
                    p, "$PKG_UPDATE_PREFIX$pkg",
                    SafeModeStartPolicy.PackageIdentity.UNKNOWN,
                ),
                moduleVersionCode = safeLong(
                    p, "$MODULE_VERSION_PREFIX$pkg",
                    SafeModeStartPolicy.PackageIdentity.UNKNOWN,
                ),
            ),
        )

    private fun packageIdentity(pkg: String): SafeModeStartPolicy.PackageIdentity? {
        val context = appContext ?: return null
        val pm = context.packageManager
        val moduleVersion = runCatching {
            pm.getPackageInfo(context.packageName, 0).longVersionCode
        }.getOrDefault(SafeModeStartPolicy.PackageIdentity.UNKNOWN)
        val queryPackage = if (pkg == "system") "android" else pkg
        val info = runCatching { pm.getPackageInfo(queryPackage, 0) }.getOrNull()
        if (moduleVersion == SafeModeStartPolicy.PackageIdentity.UNKNOWN && info == null) return null
        return SafeModeStartPolicy.PackageIdentity(
            packageVersionCode = info?.longVersionCode ?: SafeModeStartPolicy.PackageIdentity.UNKNOWN,
            packageLastUpdateTime = info?.lastUpdateTime ?: SafeModeStartPolicy.PackageIdentity.UNKNOWN,
            moduleVersionCode = moduleVersion,
        )
    }

    private fun safeInt(p: SharedPreferences?, key: String, default: Int): Int {
        val store = p ?: return default
        return runCatching { store.getInt(key, default) }
            .recoverCatching { (store.all[key] as? Number)?.toInt() ?: default }
            .getOrDefault(default)
    }

    private fun safeLong(p: SharedPreferences?, key: String, default: Long): Long {
        val store = p ?: return default
        return runCatching { store.getLong(key, default) }
            .recoverCatching { (store.all[key] as? Number)?.toLong() ?: default }
            .getOrDefault(default)
    }

    private fun safeString(p: SharedPreferences?, key: String): String? {
        val store = p ?: return null
        return runCatching { store.getString(key, null) }
            .recoverCatching { store.all[key] as? String }
            .getOrNull()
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
