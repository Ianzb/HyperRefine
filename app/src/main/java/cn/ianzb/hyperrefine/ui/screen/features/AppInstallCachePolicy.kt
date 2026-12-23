package cn.ianzb.hyperrefine.ui.screen.features

/**
 * 安装状态加载并发协调：刷新进行中再次收到 refresh 时记录待刷新标记，
 * 当前任务完成后立即补跑一次，避免把刷新前的旧结果当作最终结果。
 */
internal class InstallRefreshTracker {
    private val lock = Any()
    private val inFlight = HashSet<String>()
    private val pendingRefresh = HashSet<String>()

    /** 首次加载占位：已在加载中则直接返回 false，不额外排队。 */
    fun onRequest(packageName: String): Boolean = synchronized(lock) {
        if (packageName.isBlank()) false else inFlight.add(packageName)
    }

    /** 显式刷新占位：空闲时立即开始；已在加载中时记录待刷新标记并返回 false。 */
    fun onRefresh(packageName: String): Boolean = synchronized(lock) {
        if (packageName.isBlank()) return@synchronized false
        if (inFlight.add(packageName)) {
            true
        } else {
            pendingRefresh.add(packageName)
            false
        }
    }

    /**
     * 完成一次加载：若加载期间收到过新的 refresh，则保持 inFlight 占位并返回 true，
     * 由调用方立即再执行一轮解析；否则释放 inFlight 并返回 false。
     */
    fun onComplete(packageName: String): Boolean = synchronized(lock) {
        if (packageName !in inFlight) return@synchronized false
        if (pendingRefresh.remove(packageName)) {
            true
        } else {
            inFlight.remove(packageName)
            false
        }
    }

    fun isInFlight(packageName: String): Boolean = synchronized(lock) { packageName in inFlight }

    fun hasPendingRefresh(packageName: String): Boolean = synchronized(lock) { packageName in pendingRefresh }
}

/** 按包名 + APK 路径 + 修改时间 + 像素尺寸缓存图标的 LRU 缓存：APK 更新或尺寸变化自动失效，并清理同包旧条目。 */
internal class AppIconCache<V>(private val maxEntries: Int = 128) {
    private data class Key(
        val packageName: String,
        val sourceDir: String,
        val lastModified: Long,
        val sizePx: Int,
    )

    private val entries = LinkedHashMap<Key, V>(16, 0.75f, true)

    init {
        require(maxEntries > 0) { "maxEntries must be positive" }
    }

    val size: Int get() = synchronized(entries) { entries.size }

    fun get(packageName: String, sourceDir: String, lastModified: Long, sizePx: Int): V? =
        synchronized(entries) { entries[Key(packageName, sourceDir, lastModified, sizePx)] }

    fun put(packageName: String, sourceDir: String, lastModified: Long, sizePx: Int, value: V) {
        synchronized(entries) {
            val key = Key(packageName, sourceDir, lastModified, sizePx)
            val staleKeys = entries.keys.filter { it.packageName == packageName && it != key }
            staleKeys.forEach { entries.remove(it) }
            entries[key] = value
            while (entries.size > maxEntries) {
                val eldest = entries.keys.firstOrNull() ?: break
                entries.remove(eldest)
            }
        }
    }

    fun remove(packageName: String) {
        synchronized(entries) {
            entries.keys.removeAll { it.packageName == packageName }
        }
    }
}
