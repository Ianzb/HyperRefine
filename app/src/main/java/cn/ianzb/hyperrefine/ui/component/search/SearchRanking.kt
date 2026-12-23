package cn.ianzb.hyperrefine.ui.component.search

import cn.ianzb.hyperrefine.hook.device.DeviceType
import cn.ianzb.hyperrefine.ui.screen.features.CatalogDestination

internal enum class SearchResultKind {
    APP,
    FEATURE,
}

internal data class AppSearchCandidate(
    val pageId: String,
    val title: String,
    val packageNames: List<String>,
    val aliases: List<String>,
    val iconPackage: String,
    val summary: String,
    val featureCount: Int,
    val destination: CatalogDestination? = null,
    val availabilityPackages: List<String> = packageNames,
    val gateAvailabilityPackages: List<String> = availabilityPackages,
)

internal data class FeatureSearchCandidate(
    val key: String,
    val title: String,
    val breadcrumb: String,
    val description: String = "",
    val destination: CatalogDestination? = null,
    val availabilityPackages: List<String> = emptyList(),
    val deviceScope: Set<DeviceType>? = null,
    val keywords: String = "",
)

internal data class RankedSearchItem(
    val key: String,
    val kind: SearchResultKind,
    val title: String,
    val summary: String,
    val rank: Int,
    val iconPackage: String? = null,
    val featureCount: Int = 0,
    val destination: CatalogDestination? = null,
    val availabilityPackages: List<String> = emptyList(),
    val deviceScope: Set<DeviceType>? = null,
    val gateAvailabilityPackages: List<String> = availabilityPackages,
)

internal fun parseSearchAliases(raw: String): List<String> =
    raw.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }

/** 去掉路径末尾与结果标题重复的段落，保留上级分组/页面层级上下文。 */
internal fun breadcrumbWithoutTrailingTitle(
    segments: List<String>,
    title: String,
): List<String> {
    val trimmedTitle = title.trim()
    if (trimmedTitle.isEmpty()) return segments.map { it.trim() }.filter { it.isNotEmpty() }
    return segments.map { it.trim() }
        .filter { it.isNotEmpty() }
        .dropLastWhile { it == trimmedTitle }
}

internal object AppSearchRanking {

    private const val APP_TITLE_EXACT = 0
    private const val FEATURE_TITLE_EXACT = 1
    private const val APP_TITLE_PREFIX = 2
    private const val FEATURE_TITLE_PREFIX = 3
    private const val APP_ALIAS_EXACT = 4
    private const val APP_TITLE_CONTAINS = 5
    private const val FEATURE_TITLE_CONTAINS = 6
    private const val APP_ALIAS_PREFIX = 7
    private const val APP_ALIAS_CONTAINS = 8
    private const val APP_PACKAGE_EXACT = 9
    private const val APP_PACKAGE_PREFIX = 10
    private const val APP_PACKAGE_CONTAINS = 11
    private const val FEATURE_PATH_CONTAINS = 12
    private const val FEATURE_DESCRIPTION_CONTAINS = 13
    private const val FEATURE_KEYWORDS_CONTAINS = 14

    private data class AppMatch(
        val rank: Int,
        val matchedAlias: String? = null,
        val matchedPackage: String? = null,
    )

    private val resultOrder: Comparator<RankedSearchItem> =
        compareBy<RankedSearchItem> { it.rank }
            .thenBy { it.title }
            .thenBy { it.kind.ordinal }
            .thenBy { it.key }

    fun rank(
        query: String,
        apps: List<AppSearchCandidate>,
        features: List<FeatureSearchCandidate>,
    ): List<RankedSearchItem> {
        val keyword = query.trim()
        if (keyword.isEmpty()) return emptyList()
        val appHits = apps.mapNotNull { app -> rankApp(app, keyword) }
        val featureHits = features.mapNotNull { feature -> rankFeature(feature, keyword) }
        val sorted = (appHits + featureHits).sortedWith(resultOrder)
        return dedupeByDestination(sorted)
    }

    /**
     * 同一最终跳转目标只保留一条结果，应用入口优先于同目标的配置项入口；
     * 具体功能配置项的目标是页内定位键，不会被应用入口去重掉。
     */
    private fun dedupeByDestination(items: List<RankedSearchItem>): List<RankedSearchItem> {
        if (items.none { it.destination != null }) return items
        val keptByDestination = LinkedHashMap<CatalogDestination, RankedSearchItem>()
        val standalone = ArrayList<RankedSearchItem>()
        items.forEach { item ->
            val destination = item.destination
            if (destination == null) {
                standalone += item
                return@forEach
            }
            val existing = keptByDestination[destination]
            if (existing == null ||
                (existing.kind != SearchResultKind.APP && item.kind == SearchResultKind.APP)
            ) {
                keptByDestination[destination] = item
            }
        }
        return (keptByDestination.values + standalone).sortedWith(resultOrder)
    }

    private fun rankApp(app: AppSearchCandidate, keyword: String): RankedSearchItem? {
        val matches = buildList {
            when {
                app.title.equals(keyword, ignoreCase = true) -> add(AppMatch(APP_TITLE_EXACT))
                app.title.startsWith(keyword, ignoreCase = true) -> add(AppMatch(APP_TITLE_PREFIX))
                app.title.contains(keyword, ignoreCase = true) -> add(AppMatch(APP_TITLE_CONTAINS))
            }
            app.aliases.forEach { alias ->
                when {
                    alias.equals(keyword, ignoreCase = true) ->
                        add(AppMatch(APP_ALIAS_EXACT, matchedAlias = alias))
                    alias.startsWith(keyword, ignoreCase = true) ->
                        add(AppMatch(APP_ALIAS_PREFIX, matchedAlias = alias))
                    alias.contains(keyword, ignoreCase = true) ->
                        add(AppMatch(APP_ALIAS_CONTAINS, matchedAlias = alias))
                }
            }
            app.packageNames.forEach { packageName ->
                when {
                    packageName.equals(keyword, ignoreCase = true) ->
                        add(AppMatch(APP_PACKAGE_EXACT, matchedPackage = packageName))
                    packageName.startsWith(keyword, ignoreCase = true) ->
                        add(AppMatch(APP_PACKAGE_PREFIX, matchedPackage = packageName))
                    packageName.contains(keyword, ignoreCase = true) ->
                        add(AppMatch(APP_PACKAGE_CONTAINS, matchedPackage = packageName))
                }
            }
        }
        val best = matches.minByOrNull { it.rank } ?: return null
        val summary = buildList {
            if (app.summary.isNotBlank()) add(app.summary)
            best.matchedAlias?.let { if (it != best.matchedPackage) add(it) }
            best.matchedPackage?.let { add(it) }
        }.joinToString("\n")
        return RankedSearchItem(
            key = app.pageId,
            kind = SearchResultKind.APP,
            title = app.title,
            summary = summary,
            rank = best.rank,
            iconPackage = app.iconPackage,
            featureCount = app.featureCount,
            destination = app.destination,
            availabilityPackages = app.availabilityPackages,
            gateAvailabilityPackages = app.gateAvailabilityPackages,
        )
    }

    private fun rankFeature(feature: FeatureSearchCandidate, keyword: String): RankedSearchItem? {
        val rank = when {
            feature.title.equals(keyword, ignoreCase = true) -> FEATURE_TITLE_EXACT
            feature.title.startsWith(keyword, ignoreCase = true) -> FEATURE_TITLE_PREFIX
            feature.title.contains(keyword, ignoreCase = true) -> FEATURE_TITLE_CONTAINS
            feature.breadcrumb.contains(keyword, ignoreCase = true) -> FEATURE_PATH_CONTAINS
            feature.description.contains(keyword, ignoreCase = true) -> FEATURE_DESCRIPTION_CONTAINS
            feature.keywords.contains(keyword, ignoreCase = true) -> FEATURE_KEYWORDS_CONTAINS
            else -> return null
        }
        val matchedDescription = feature.description.takeIf {
            it.contains(keyword, ignoreCase = true)
        }
        val summary = listOfNotNull(
            feature.breadcrumb.takeIf { it.isNotBlank() },
            matchedDescription,
        ).distinct().joinToString("\n").ifBlank { feature.description }
        return RankedSearchItem(
            key = feature.key,
            kind = SearchResultKind.FEATURE,
            title = feature.title,
            summary = summary,
            rank = rank,
            destination = feature.destination,
            availabilityPackages = feature.availabilityPackages,
            deviceScope = feature.deviceScope,
        )
    }
}
