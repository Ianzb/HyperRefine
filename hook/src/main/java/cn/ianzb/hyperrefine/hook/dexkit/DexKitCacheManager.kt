package cn.ianzb.hyperrefine.hook.dexkit

import android.content.pm.ApplicationInfo
import android.os.Build
import android.util.Log
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.DexKitCacheBridge
import org.luckypray.dexkit.DexKitCacheBridge.RecyclableBridge
import org.luckypray.dexkit.annotations.DexKitExperimentalApi
import org.luckypray.dexkit.result.ClassData
import org.luckypray.dexkit.result.FieldData
import org.luckypray.dexkit.result.MethodData
import org.luckypray.dexkit.result.base.BaseData
import org.luckypray.dexkit.wrap.DexClass
import org.luckypray.dexkit.wrap.DexField
import org.luckypray.dexkit.wrap.DexMethod
import org.luckypray.dexkit.wrap.ISerializable
import java.io.File
import java.lang.reflect.Modifier
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes

/**
 * DexKit CacheBridge 生命周期与带缓存的成员解析。
 *
 * 缓存命中：直接从 [JsonFileCache] 反序列化，不创建原生桥。
 * 缓存未命中：通过 [RecyclableBridge.withBridge] 执行查询，序列化后写回缓存。
 */
@OptIn(DexKitExperimentalApi::class)
object DexKitCacheManager {

    const val TAG = "MiuixTemplate"

    /** 缓存目录名（App 端 root 清理时也使用该常量）。 */
    const val CACHE_DIR = "hyperrefine"
    const val CACHE_FILE = "dexkit_cache.json"

    private val lock = Any()

    @Volatile private var tag: String = TAG
    @Volatile private var target: PackageTarget? = null
    @Volatile private var bridge: RecyclableBridge? = null
    @Volatile private var bridgeFactory: (() -> RecyclableBridge)? = null
    @Volatile private var nativeLoaded = false
    @Volatile private var cache: JsonFileCache? = null
    @Volatile private var cacheInitialized = false

    fun init(target: PackageTarget, tag: String) {
        synchronized(lock) {
            this.target = target
            this.tag = tag.ifEmpty { TAG }

            val appInfo = target.applicationInfo
                ?: throw IllegalStateException("DexKit requires ApplicationInfo: ${target.packageName}")

            if (!cacheInitialized) {
                val jsonCache = createJsonFileCache(appInfo, target)
                try {
                    DexKitCacheBridge.init(jsonCache)
                } catch (_: IllegalStateException) {
                    // 当前进程已初始化过，复用即可
                }
                cache = jsonCache
                cacheInitialized = true
            }

            bridgeFactory = {
                if (!nativeLoaded) {
                    System.loadLibrary("dexkit")
                    nativeLoaded = true
                }
                createRecyclableBridge(appInfo, target.classLoader)
            }
            Log.d(TAG, "$tag: DexKit initialized for ${target.packageName}")
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun <T> findMember(key: String, finder: IDexKit): T? {
        val classLoader = target?.classLoader ?: error("DexKit classLoader unavailable")
        val currentCache = cache ?: error("DexKit not initialized")
        return resolveMember(currentCache, key, classLoader) {
            query { finder.dexkit(it).toDescriptor() }
        } as T
    }

    @Suppress("UNCHECKED_CAST")
    fun <T> findMemberList(key: String, finder: IDexKitList): List<T>? {
        val classLoader = target?.classLoader ?: error("DexKit classLoader unavailable")
        val currentCache = cache ?: error("DexKit not initialized")
        return resolveMemberList(currentCache, key, classLoader) {
            query { rawBridge ->
                finder.dexkit(rawBridge).map { (it as BaseData).toDescriptor() }
            }
        } as List<T>
    }

    private fun <Result : Any> query(finder: (DexKitBridge) -> Result): Result {
        val currentBridge = ensureBridge()
        lateinit var result: Result
        currentBridge.withBridge { result = finder(it) }
        return result
    }

    private fun ensureBridge(): RecyclableBridge {
        bridge?.let { return it }
        synchronized(lock) {
            bridge?.let { return it }
            val factory = bridgeFactory ?: error("DexKit not initialized")
            return factory().also { bridge = it }
        }
    }

    internal fun resolveMember(
        cache: JsonFileCache,
        key: String,
        classLoader: ClassLoader,
        finder: () -> MemberDescriptor,
    ): Any = resolveOrQuery(cache, key, cache.getString(key, null), { serialized ->
        deserializeAndResolve(serialized, classLoader)
    }) {
        val descriptor = finder()
        val member = descriptor.resolve(classLoader)
        cache.putString(key, descriptor.serialize())
        member
    }

    internal fun resolveMemberList(
        cache: JsonFileCache,
        key: String,
        classLoader: ClassLoader,
        finder: () -> List<MemberDescriptor>,
    ): List<Any> = resolveOrQuery(cache, key, cache.getStringList(key, null), { serialized ->
        serialized.map { deserializeAndResolve(it, classLoader) }
    }) {
        val descriptors = finder()
        val members = descriptors.map { it.resolve(classLoader) }
        cache.putStringList(key, descriptors.map { it.serialize() })
        members
    }

    private inline fun <Stored : Any, Result : Any> resolveOrQuery(
        cache: JsonFileCache,
        key: String,
        cached: Stored?,
        resolveCached: (Stored) -> Result,
        query: () -> Result,
    ): Result {
        if (cached == null) return query()
        try {
            return resolveCached(cached)
        } catch (failure: Throwable) {
            if (failure !is Exception && failure !is LinkageError) throw failure
            cache.remove(key)
            cache.report("invalid cache entry $key (${failure.javaClass.simpleName}), retrying finder")
        }
        return runCatching(query)
            .onSuccess { cache.report("refreshed cache entry $key") }
            .onFailure { cache.report("cache refresh failed for $key (${it.javaClass.simpleName})") }
            .getOrThrow()
    }

    fun releaseBridge() {
        synchronized(lock) {
            cache?.flush()
            bridge?.close()
            bridge = null
            bridgeFactory = null
            target = null
            Log.d(TAG, "$tag: DexKit bridge closed")
        }
    }

    /** 当前进程内清空全部 DexKit 缓存。 */
    fun clearAllCache() {
        synchronized(lock) {
            if (cacheInitialized) {
                DexKitCacheBridge.clearAllCache()
                cache?.flush()
            }
        }
    }

    /**
     * 直接从磁盘删除所有缓存文件（root 场景由 App 端调用；这里提供非 root 兜底）。
     */
    fun deleteAllCacheFiles(context: android.content.Context, scopeList: Collection<String>?) {
        if (scopeList.isNullOrEmpty()) return
        for (folderName in scopeList) {
            try {
                val baseDir = File(context.filesDir.parent, "../$folderName/cache/$CACHE_DIR")
                deleteRecursively(baseDir)
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to delete DexKit cache for $folderName", t)
            }
        }
    }

    private fun createJsonFileCache(appInfo: ApplicationInfo, target: PackageTarget): JsonFileCache {
        val cacheDir = File(File(appInfo.dataDir, "cache"), CACHE_DIR)
        if (!cacheDir.exists()) cacheDir.mkdirs()
        val cacheFile = File(cacheDir, CACHE_FILE)

        val versionCode = runCatching {
            Reflect.findField(ApplicationInfo::class.java, "longVersionCode").getLong(appInfo)
        }.getOrNull()
        val pkgVersion = apkIdentity(appInfo.sourceDir, appInfo.splitSourceDirs, versionCode)
        val isSystemUi = "com.android.systemui" == target.packageName
        val osVersion = if (isSystemUi) Build.VERSION.INCREMENTAL else null

        return JsonFileCache(cacheFile, pkgVersion, osVersion, tag)
    }

    private fun createRecyclableBridge(appInfo: ApplicationInfo, classLoader: ClassLoader?): RecyclableBridge {
        val appTag = tag
        val splitDirs = appInfo.splitSourceDirs
        return if (!splitDirs.isNullOrEmpty() && classLoader != null) {
            Log.d(TAG, "$tag: DexKit loading by classLoader (split APK)")
            DexKitCacheBridge.create(appTag, classLoader)
        } else {
            DexKitCacheBridge.create(appTag, appInfo.sourceDir)
        }
    }

    internal fun apkIdentity(
        sourceDir: String?,
        splitSourceDirs: Array<out String?>?,
        versionCode: Long? = null,
    ): String? {
        val paths = listOf(sourceDir) + splitSourceDirs.orEmpty()
        return buildString {
            if (versionCode != null && versionCode > 0) append("version=$versionCode|")
            for (path in paths) {
                if (path.isNullOrBlank()) return null
                val attributes = try {
                    Files.readAttributes(File(path).toPath(), BasicFileAttributes::class.java)
                } catch (_: Exception) {
                    return null
                }
                val modified = attributes.lastModifiedTime().toMillis()
                if (!attributes.isRegularFile || attributes.size() <= 0 || modified <= 0) return null
                append("${path.length}:$path:${attributes.size()}:$modified|")
            }
        }
    }

    private fun deserializeAndResolve(serialized: String, classLoader: ClassLoader): Any =
        MemberDescriptor(ISerializable.deserialize(serialized)).resolve(classLoader)

    internal class MemberDescriptor(
        private val wrapper: ISerializable,
        private val isStatic: Boolean? = null,
    ) {
        fun serialize(): String = wrapper.serialize()

        fun resolve(classLoader: ClassLoader): Any = when (wrapper) {
            is DexMethod -> wrapper.getMethodInstance(classLoader, isStatic)
            is DexField -> wrapper.getFieldInstance(classLoader, isStatic)
            is DexClass -> wrapper.getInstance(classLoader)
            else -> throw IllegalStateException("Unknown ISerializable type: ${wrapper.javaClass}")
        }
    }

    private fun BaseData.toDescriptor(): MemberDescriptor = when (this) {
        is FieldData -> MemberDescriptor(toDexField(), Modifier.isStatic(modifiers))
        is MethodData -> MemberDescriptor(toDexMethod(), Modifier.isStatic(modifiers))
        is ClassData -> MemberDescriptor(toDexClass())
        else -> throw IllegalStateException("Unknown BaseData type: $javaClass")
    }

    private fun deleteRecursively(file: File) {
        if (!file.exists()) return
        if (file.isDirectory) file.listFiles()?.forEach { deleteRecursively(it) }
        file.delete()
    }
}
