package cn.ianzb.hyperrefine.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * App 侧统一配置存储。
 *
 * - 物理存储：普通 SharedPreferences
 * - 跨进程：同步镜像到 LSPosed 远程偏好（hook 进程只读）
 */
@Suppress("unused")
object PrefsStore {

    const val PREFS_NAME = "hyperrefine_prefs"

    /** 远程偏好分组名，需与 :hook 的 HookPrefs.GROUP 一致。 */
    const val REMOTE_GROUP = "hyperrefine_remote"

    internal const val KEY_PREFIX = "prefs_key_"

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var remote: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
        HomeNativeConfigMirror.init(context)
    }

    fun attachRemote(remotePrefs: SharedPreferences?) {
        remote = remotePrefs
        syncToRemote()
    }

    /**
     * 把本地已保存的全部配置同步到远程偏好，确保 hook 进程（含开机后）能读到。
     */
    fun syncToRemote() {
        val target = remote ?: return
        val local = prefs ?: return
        val values = local.all
        target.edit {
            target.all.keys.filter { it.startsWith(KEY_PREFIX) && it !in values }.forEach { remove(it) }
            values.forEach { (storageKey, value) -> writeValue(storageKey, value) }
        }
        HomeNativeConfigMirror.onPrefsChanged()
    }

    fun isRemoteAttached(): Boolean = remote != null

    fun key(key: String): String =
        if (key.startsWith(KEY_PREFIX)) key else KEY_PREFIX + key

    private inline fun <T> safeRead(defaultValue: T, read: (SharedPreferences) -> T): T {
        val store = prefs ?: return defaultValue
        return try {
            read(store)
        } catch (_: ClassCastException) {
            defaultValue
        }
    }

    fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        safeRead(defaultValue) { it.getBoolean(key(key), defaultValue) }

    fun getInt(key: String, defaultValue: Int): Int =
        safeRead(defaultValue) { it.getInt(key(key), defaultValue) }

    fun getLong(key: String, defaultValue: Long): Long =
        safeRead(defaultValue) { it.getLong(key(key), defaultValue) }

    fun getFloat(key: String, defaultValue: Float): Float =
        safeRead(defaultValue) { it.getFloat(key(key), defaultValue) }

    fun getString(key: String, defaultValue: String?): String? =
        safeRead(defaultValue) { it.getString(key(key), defaultValue) ?: defaultValue }

    fun getStringSet(key: String, defaultValue: Set<String>): Set<String> =
        safeRead(defaultValue) { it.getStringSet(key(key), defaultValue) ?: defaultValue }

    fun put(key: String, value: Any?) {
        val storageKey = key(key)
        applyTo(prefs, storageKey, value)
        applyTo(remote, storageKey, value)
        HomeNativeConfigMirror.onPrefsChanged(storageKey)
    }

    fun remove(key: String) {
        val storageKey = key(key)
        prefs?.edit { remove(storageKey) }
        remote?.edit { remove(storageKey) }
        HomeNativeConfigMirror.onPrefsChanged(storageKey)
    }

    fun getAll(): Map<String, Any?> =
        prefs?.all?.mapKeys { it.key.removePrefix(KEY_PREFIX) } ?: emptyMap()

    internal fun isBackupKey(key: String): Boolean = !key.removePrefix(KEY_PREFIX).startsWith("runtime_")

    /** 恢复本地配置并同步到已连接的远程偏好。 */
    internal fun restoreBackup(values: Map<String, Any?>, replace: Boolean) {
        fun restore(target: SharedPreferences?) {
            if (target == null) return
            target.edit {
                if (replace) {
                    target.all.keys.filter {
                        it.startsWith(KEY_PREFIX) && isBackupKey(it) &&
                            !it.removePrefix(KEY_PREFIX).startsWith("migration_")
                    }.forEach { remove(it) }
                }
                values.forEach { (name, value) -> writeValue(key(name), value) }
            }
        }
        restore(prefs)
        restore(remote)
        HomeNativeConfigMirror.onPrefsChanged()
    }

    /** Snapshot both stores separately before touching either one. */
    internal fun prepareUndo(keys: Set<String>): () -> Unit {
        val stores = listOfNotNull(prefs, remote).map { it to it.all }
        val affected = keys.mapTo(HashSet()) { key(it) }
        stores.forEach { (_, before) -> affected.addAll(before.keys.filter { it.startsWith(KEY_PREFIX) && isBackupKey(it) }) }
        return {
            try {
                for ((store, before) in stores) {
                    store.edit {
                        for (storageKey in affected) {
                            writeValue(storageKey, before[storageKey])
                        }
                    }
                }
            } finally {
                HomeNativeConfigMirror.onPrefsChanged()
            }
        }
    }

    fun clearAll() {
        prefs?.edit { clear() }
        remote?.edit { clear() }
        HomeNativeConfigMirror.onPrefsChanged()
    }

    private fun applyTo(target: SharedPreferences?, storageKey: String, value: Any?) {
        if (target == null) return
        target.edit { writeValue(storageKey, value) }
    }

    internal fun SharedPreferences.Editor.writeValue(storageKey: String, value: Any?) {
        when (value) {
            null -> remove(storageKey)
            is Boolean -> putBoolean(storageKey, value)
            is Int -> putInt(storageKey, value)
            is Long -> putLong(storageKey, value)
            is Float -> putFloat(storageKey, value)
            is Double -> putFloat(storageKey, value.toFloat())
            is String -> putString(storageKey, value)
            is Set<*> -> putStringSet(storageKey, value.filterIsInstance<String>().toSet())
            else -> putString(storageKey, value.toString())
        }
    }
}
