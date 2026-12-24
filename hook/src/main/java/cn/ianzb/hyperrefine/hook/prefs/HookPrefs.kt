package cn.ianzb.hyperrefine.hook.prefs

import android.content.SharedPreferences
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hook 进程侧的配置读取（只读）。
 *
 * 数据由 App 侧写入 LSPosed 远程偏好，hook 进程通过
 * [io.github.libxposed.api.XposedInterface.getRemotePreferences] 读取。
 *
 * 键名需与 App 侧 `PrefsStore` 保持一致（统一加 `prefs_key_` 前缀）。
 */
@Suppress("unused")
object HookPrefs {

    /** 远程偏好分组名，需与 App 侧保持一致。 */
    const val GROUP = "hyperrefine_remote"

    private const val KEY_PREFIX = "prefs_key_"

    @Volatile
    private var prefs: SharedPreferences? = null

    /** 已注册的偏好变化监听（持有强引用，避免被 GC 后不再回调）。 */
    private val changeListeners =
        java.util.Collections.synchronizedList(mutableListOf<SharedPreferences.OnSharedPreferenceChangeListener>())

    /**
     * 绑定远程偏好实例；重复调用传入不同实例（如框架重载后重新下发）时，
     * 已注册的监听会从旧实例注销并迁移到新实例，迁移失败的监听不再保留强引用。
     */
    fun init(remote: SharedPreferences) {
        synchronized(changeListeners) {
            val previous = prefs
            prefs = remote
            if (previous === remote) return
            val existing = changeListeners.toList()
            changeListeners.clear()
            if (previous != null) {
                existing.forEach { listener ->
                    try {
                        previous.unregisterOnSharedPreferenceChangeListener(listener)
                    } catch (_: Throwable) {
                    }
                }
            }
            existing.forEach { listener ->
                try {
                    remote.registerOnSharedPreferenceChangeListener(listener)
                    changeListeners.add(listener)
                } catch (_: Throwable) {
                    // 新实例不支持注册时放弃该监听与强引用，避免泄漏闭包或插件类加载器。
                }
            }
        }
    }

    /**
     * 注册偏好变化监听（宿主 / 框架不支持时静默忽略）。
     *
     * 供需要「改配置即时生效」的功能使用（如深色模式壁纸压暗的滑条）；
     * 不支持的场景下功能会在目标进程重启后生效。
     */
    fun registerListener(onChange: () -> Unit) {
        registerListenerHandle(onChange)
    }

    /**
     * 注册可释放的偏好监听并返回监听句柄，供可重复加载的组件在释放时注销。
     * 仅在宿主成功注册后才返回句柄并保留强引用；未初始化或注册抛异常时返回 `null` 且不保留强引用。
     * [unregisterListener] 会同时移除系统注册与强引用。
     */
    fun registerListenerHandle(onChange: () -> Unit): SharedPreferences.OnSharedPreferenceChangeListener? =
        registerForKeys(emptySet(), onChange)

    /** Accept prefixed or logical keys. A null key means all preferences were cleared. */
    internal fun registerForKeys(
        keys: Set<String>,
        onChange: () -> Unit,
    ): SharedPreferences.OnSharedPreferenceChangeListener? {
        val watched = keys.flatMapTo(HashSet()) { listOf(it, key(it)) }
        val errorLogged = AtomicBoolean(false)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
            if (watched.isNotEmpty() && !changed.isNullOrEmpty() && changed !in watched) {
                return@OnSharedPreferenceChangeListener
            }
            try {
                onChange()
            } catch (t: Throwable) {
                if (errorLogged.compareAndSet(false, true)) {
                    HookHelper.log("HookPrefs listener failed", t)
                }
            }
        }
        synchronized(changeListeners) {
            val target = prefs ?: return null
            return try {
                target.registerOnSharedPreferenceChangeListener(listener)
                changeListeners.add(listener)
                listener
            } catch (_: Throwable) {
                null
            }
        }
    }

    /** 注销 [registerListenerHandle] 返回的监听，并同步移除强引用防止闭包或插件类加载器泄漏。 */
    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
        if (listener == null) return
        synchronized(changeListeners) {
            changeListeners.remove(listener)
            try {
                prefs?.unregisterOnSharedPreferenceChangeListener(listener)
            } catch (_: Throwable) {
            }
        }
    }

    private fun key(key: String): String =
        if (key.startsWith(KEY_PREFIX)) key else KEY_PREFIX + key

    private inline fun <T> safe(defaultValue: T, read: (SharedPreferences) -> T): T {
        val target = prefs ?: return defaultValue
        return try {
            read(target)
        } catch (_: ClassCastException) {
            defaultValue
        }
    }

    fun getBoolean(key: String, defaultValue: Boolean = false): Boolean =
        safe(defaultValue) { it.getBoolean(key(key), defaultValue) }

    fun getString(key: String, defaultValue: String? = null): String? =
        safe(defaultValue) { it.getString(key(key), defaultValue) }

    fun getInt(key: String, defaultValue: Int = 0): Int =
        safe(defaultValue) { it.getInt(key(key), defaultValue) }

    /** 兼容滑块写入的 Float / Long / String 整数值；取不到时使用默认值。 */
    fun getIntFlexible(key: String, defaultValue: Int = 0): Int = safe(defaultValue) { prefs ->
        getIntFlexible(prefs.all, key, defaultValue)
    }

    fun getIntFlexible(values: Map<String, *>, key: String, defaultValue: Int): Int =
        when (val value = values[key(key)]) {
            is Int -> value
            is Long -> value.toInt()
            is Float -> value.toInt()
            is String -> value.toIntOrNull() ?: defaultValue
            else -> defaultValue
        }

    fun getLong(key: String, defaultValue: Long = 0L): Long =
        safe(defaultValue) { it.getLong(key(key), defaultValue) }

    fun getFloat(key: String, defaultValue: Float = 0f): Float =
        safe(defaultValue) { it.getFloat(key(key), defaultValue) }

    /** 是否显式写入过该键；用于区分「未设置」与「设置为默认值」。 */
    fun contains(key: String): Boolean = prefs?.contains(key(key)) == true

    fun getStringSet(key: String, defaultValue: Set<String> = emptySet()): Set<String> =
        safe(defaultValue) { it.getStringSet(key(key), defaultValue) ?: defaultValue }

    fun getAll(): Map<String, *> = prefs?.all ?: emptyMap<String, Any>()
}
