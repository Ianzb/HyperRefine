package cn.ianzb.hyperrefine.ui.component.search

internal data class SearchCandidateSnapshot(
    val appCandidates: List<AppSearchCandidate>,
    val featureCandidates: List<FeatureSearchCandidate>,
)

internal data class SearchCacheKey(
    val localeTag: String,
    val configurationVersion: Int,
    val registryVersion: Int,
    val indexVersion: Int,
    val runtimeDestinationVersion: Int,
    val catalogVersion: Int,
)

/**
 * 搜索候选与排序结果缓存：只读配置项/资源一次并复用；
 * 语言、配置、注册内容或动态目标变化时通过 [SearchCacheKey] 整体失效。
 */
internal class SearchCandidateCache {

    private var cacheKey: SearchCacheKey? = null
    private var cachedSnapshot: SearchCandidateSnapshot? = null
    private var cachedQuery: String? = null
    private var cachedRankedSnapshot: SearchCandidateSnapshot? = null
    private var cachedResults: List<RankedSearchItem> = emptyList()

    var snapshotBuilds: Int = 0
        private set
    var rankComputations: Int = 0
        private set

    fun snapshot(
        key: SearchCacheKey,
        build: () -> SearchCandidateSnapshot,
    ): SearchCandidateSnapshot {
        val existing = cachedSnapshot
        if (existing != null && cacheKey == key) return existing
        val built = build()
        cacheKey = key
        cachedSnapshot = built
        cachedQuery = null
        cachedRankedSnapshot = null
        cachedResults = emptyList()
        snapshotBuilds++
        return built
    }

    fun rank(query: String, snapshot: SearchCandidateSnapshot): List<RankedSearchItem> {
        val keyword = query.trim()
        if (keyword.isEmpty()) return emptyList()
        if (cachedRankedSnapshot === snapshot && cachedQuery == keyword) return cachedResults
        val ranked = AppSearchRanking.rank(
            query = keyword,
            apps = snapshot.appCandidates,
            features = snapshot.featureCandidates,
        )
        cachedQuery = keyword
        cachedRankedSnapshot = snapshot
        cachedResults = ranked
        rankComputations++
        return ranked
    }

    fun clear() {
        cacheKey = null
        cachedSnapshot = null
        cachedQuery = null
        cachedRankedSnapshot = null
        cachedResults = emptyList()
    }
}
