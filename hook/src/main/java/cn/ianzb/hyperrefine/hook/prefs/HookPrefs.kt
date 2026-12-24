package cn.ianzb.hyperrefine.hook.prefs

import android.content.SharedPreferences
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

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

    private val revision = AtomicLong(0L)

    /**
     * 按前缀或逻辑键独立计数的偏好代号。缓存各自持有自己的作用域，
     * 其它功能监听器收到偏好变化时不会推进本作用域。
     */
    class PrefRevision internal constructor(
        private val prefixes: Set<String>,
        private val keys: Set<String>,
    ) {
        private val version = AtomicLong(0L)

        fun get(): Long = version.get()

        internal fun matches(changed: String?): Boolean {
            if (changed.isNullOrEmpty()) return true
            val logical = changed.removePrefix(KEY_PREFIX)
            if (keys.isNotEmpty() && (changed in keys || logical in keys)) return true
            return prefixes.any { logical.startsWith(it) }
        }

        internal fun advanceIfMatches(changed: String?) {
            if (matches(changed)) version.incrementAndGet()
        }
    }

    private val revisionScopes =
        java.util.Collections.synchronizedList(mutableListOf<WeakReference<PrefRevision>>())

    /** 创建一个独立的偏好失效作用域；匹配范围外或其它功能的配置变化不会推进它。 */
    fun revisionScope(
        prefixes: Set<String> = emptySet(),
        keys: Set<String> = emptySet(),
    ): PrefRevision {
        require(prefixes.isNotEmpty() || keys.isNotEmpty()) { "empty revision scope" }
        val scope = PrefRevision(prefixes, keys)
        synchronized(revisionScopes) {
            revisionScopes.removeAll { it.get() == null }
            revisionScopes += WeakReference(scope)
        }
        return scope
    }

    private fun notifyRevisionScopes(changed: String?) {
        val live = synchronized(revisionScopes) { revisionScopes.mapNotNull { it.get() } }
        live.forEach { it.advanceIfMatches(changed) }
    }

    /** 全局偏好变更代号；供无独立作用域的历史调用方使用。 */
    fun revision(): Long = revision.get()

    /** 已注册的偏好变化监听（持有强引用，避免被 GC 后不再回调）。 */
    private val changeListeners =
        java.util.Collections.synchronizedList(mutableListOf<SharedPreferences.OnSharedPreferenceChangeListener>())

    private var nativeDispatcher: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var dispatcherPrefs: SharedPreferences? = null

    private class PreferenceRegistration(
        val accepts: (String?) -> Boolean,
        private val onChange: () -> Unit,
    ) : SharedPreferences.OnSharedPreferenceChangeListener {
        private val errorLogged = AtomicBoolean(false)

        fun deliver() {
            try {
                onChange()
            } catch (t: Throwable) {
                if (errorLogged.compareAndSet(false, true)) {
                    HookHelper.log("HookPrefs listener failed", t)
                }
            }
        }

        override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
            if (accepts(key)) deliver()
        }
    }

    private fun createDispatcher(): SharedPreferences.OnSharedPreferenceChangeListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
            dispatchPreferenceChanged(changed)
        }

    /**
     * 单次偏好事件只通知一次作用域与前缀/按键编号，再分发给命中过滤器的监听，
     * 避免同一事件在多个监听注册下重复推进缓存版本和重复遍历作用域。
     */
    private fun dispatchPreferenceChanged(changed: String?) {
        val registrations = synchronized(changeListeners) {
            changeListeners.mapNotNull { it as? PreferenceRegistration }
        }
        val matching = registrations.filter { it.accepts(changed) }
        notifyRevisionScopes(changed)
        if (matching.isEmpty()) return
        revision.incrementAndGet()
        matching.forEach { it.deliver() }
    }

    private fun detachDispatcherLocked() {
        val dispatcher = nativeDispatcher
        val target = dispatcherPrefs
        nativeDispatcher = null
        dispatcherPrefs = null
        if (dispatcher != null && target != null) {
            try {
                target.unregisterOnSharedPreferenceChangeListener(dispatcher)
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * 确保当前偏好实例已挂载唯一原生分发监听。
     * 注册失败时保留已有监听等待后续恢复，已挂载的旧实例监听会先解除。
     */
    private fun attachDispatcherLocked(): Boolean {
        val target = prefs ?: return false
        if (nativeDispatcher != null && dispatcherPrefs === target) return true
        detachDispatcherLocked()
        val dispatcher = createDispatcher()
        return try {
            target.registerOnSharedPreferenceChangeListener(dispatcher)
            nativeDispatcher = dispatcher
            dispatcherPrefs = target
            true
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * 绑定远程偏好实例；重复调用传入不同实例（如框架重载后重新下发）时，
     * 原生只保留一个分发监听，并迁移到新实例；迁移失败时保留已有监听，
     * 后续再次绑定或注册监听时重新尝试挂载恢复。
     */
    fun init(remote: SharedPreferences) {
        synchronized(changeListeners) {
            val previous = prefs
            if (previous === remote) {
                if (changeListeners.isNotEmpty()) attachDispatcherLocked()
                return
            }
            prefs = remote
            revision.incrementAndGet()
            // 偏好实例已更换，所有作用域都必须失效后重新读取新实例。
            notifyRevisionScopes(null)
            detachDispatcherLocked()
            if (changeListeners.isNotEmpty()) attachDispatcherLocked()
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
        return registerFiltered({ changed ->
            watched.isEmpty() || changed.isNullOrEmpty() || changed in watched
        }, onChange)
    }

    /** 按逻辑键前缀过滤偏好监听，避免无关配置变更触发状态栏等热路径刷新。 */
    internal fun registerForPrefixes(
        prefixes: Set<String>,
        onChange: () -> Unit,
    ): SharedPreferences.OnSharedPreferenceChangeListener? {
        if (prefixes.isEmpty()) return registerListenerHandle(onChange)
        return registerFiltered({ changed ->
            if (changed.isNullOrEmpty()) return@registerFiltered true
            val logical = changed.removePrefix(KEY_PREFIX)
            prefixes.any { logical.startsWith(it) }
        }, onChange)
    }

    private fun registerFiltered(
        accepts: (String?) -> Boolean,
        onChange: () -> Unit,
    ): SharedPreferences.OnSharedPreferenceChangeListener? {
        val listener = PreferenceRegistration(accepts, onChange)
        synchronized(changeListeners) {
            if (prefs == null) return null
            if (!attachDispatcherLocked()) return null
            changeListeners.add(listener)
            return listener
        }
    }

    /** 注销 [registerListenerHandle] 返回的监听，并同步移除强引用防止闭包或插件类加载器泄漏。 */
    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
        if (listener == null) return
        synchronized(changeListeners) {
            changeListeners.remove(listener)
            if (changeListeners.isEmpty()) {
                detachDispatcherLocked()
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

    fun getBoolean(values: Map<String, *>, key: String, defaultValue: Boolean): Boolean =
        values[key(key)] as? Boolean ?: defaultValue

    fun getString(values: Map<String, *>, key: String, defaultValue: String? = null): String? =
        values[key(key)] as? String ?: defaultValue

    fun getFloat(values: Map<String, *>, key: String, defaultValue: Float): Float =
        when (val value = values[key(key)]) {
            is Float -> value
            is Number -> value.toFloat()
            is String -> value.toFloatOrNull() ?: defaultValue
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
