package cn.ianzb.hyperrefine.ui.component.search

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.status.HookStatusTargets
import cn.ianzb.hyperrefine.prefs.OptionRegistry
import cn.ianzb.hyperrefine.ui.component.appTopBarSafeInsets
import cn.ianzb.hyperrefine.ui.component.pref.SEARCH_TARGET_FIRST_CARD
import cn.ianzb.hyperrefine.ui.screen.features.CatalogDestination
import cn.ianzb.hyperrefine.ui.screen.features.CatalogRuntimeDestinations
import cn.ianzb.hyperrefine.ui.screen.features.FeatureCatalog
import cn.ianzb.hyperrefine.ui.screen.features.SystemAppIcon
import cn.ianzb.hyperrefine.ui.screen.features.SystemAppInstallRefresh
import cn.ianzb.hyperrefine.ui.screen.features.realTargetPackages
import cn.ianzb.hyperrefine.ui.screen.features.rememberAppInstallState
import cn.ianzb.hyperrefine.ui.screen.features.rememberCatalogOptionAvailability
import cn.ianzb.hyperrefine.ui.screen.features.rememberEntryInstall
import cn.ianzb.hyperrefine.ui.screen.features.resolveHomeEntrySummary
import cn.ianzb.hyperrefine.xposed.XposedServiceManager
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.glass.GlassSearchOverlayDefaults
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.Text as MiuixText

/**
 * 搜索结果条目的位置索引：配置键 → 标题路径（本页分区 / 子页面路径）。
 *
 * 索引由组件页面（`HookOptionsPage`）在组合时登记，搜索界面只读它来渲染结果摘要，
 * 这样搜索可以跨页面复用，同时摘要仍能显示「功能所在分区 / 子页面」。
 */
object AppSearchIndex {

    private val labels = mutableStateMapOf<String, List<Int>>()
    private val subPages = mutableStateMapOf<String, Boolean>()
    private var versionState by mutableIntStateOf(0)

    /** 路径索引变化版本：供搜索候选缓存判断是否需要重建。 */
    val version: Int get() = versionState

    /**
     * 批量登记（幂等）：同一个键重复登记会覆盖为最新路径与目标类型。
     *
     * @param subPageKeys 命中后打开子页面（而不是滚动到本页分区）的配置键集合。
     */
    fun putAll(mapping: Map<String, List<Int>>, subPageKeys: Set<String> = emptySet()) {
        var changed = false
        mapping.forEach { (key, path) ->
            if (labels[key] != path) {
                labels[key] = path
                changed = true
            }
            val opens = key in subPageKeys
            if (subPages[key] != opens) {
                subPages[key] = opens
                changed = true
            }
        }
        if (changed) versionState++
    }

    /** 返回该配置项的标题路径（字符串资源 id 列表），未登记时返回 null。 */
    fun labelFor(key: String): List<Int>? = labels[key]

    /** 该配置项命中后是否打开二级页面；未登记或分区项返回 false。 */
    fun opensSubPage(key: String): Boolean = subPages[key] == true
}

private val globalSearchCache = SearchCandidateCache()

/**
 * 全局搜索结果列表。
 *
 * 功能结果来自 [OptionRegistry] 与 [AppSearchIndex]；系统应用条目来自
 * [FeatureCatalog.appSearchEntries]，支持应用名、包名与别名搜索，应用名完全匹配优先。
 * 候选与本地化文本按语言 / 配置版本缓存，结果按最终目的页去重并分项懒加载。
 *
 * @param query 搜索关键词。
 * @param onPick 点击结果时回调，参数为该结果对应的完整目录目标（含定位键与参数）。
 */
@Composable
internal fun AppSearchResults(
    query: String,
    onPick: (CatalogDestination) -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    searchTopPadding: () -> Dp = { 0.dp },
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val localeTag = remember(configuration) {
        context.resources.configuration.locales[0]?.toLanguageTag().orEmpty()
    }
    val configurationVersion = remember(configuration) { configuration.hashCode() }
    val registryVersion = OptionRegistry.version
    val indexVersion = AppSearchIndex.version
    val runtimeDestinationVersion = CatalogRuntimeDestinations.version
    val trackedPackages = remember { FeatureCatalog.searchTrackingPackages }
    SystemAppInstallRefresh(trackedPackages)
    if (query.isBlank()) return
    val keyword = query.trim()
    val snapshot = remember(
        context,
        localeTag,
        configurationVersion,
        registryVersion,
        indexVersion,
        runtimeDestinationVersion,
    ) {
        globalSearchCache.snapshot(
            key = SearchCacheKey(
                localeTag = localeTag,
                configurationVersion = configurationVersion,
                registryVersion = registryVersion,
                indexVersion = indexVersion,
                runtimeDestinationVersion = runtimeDestinationVersion,
                catalogVersion = FeatureCatalog.CATALOG_VERSION,
            ),
        ) {
            buildSearchSnapshot(context)
        }
    }
    val results = remember(snapshot, keyword) {
        globalSearchCache.rank(keyword, snapshot)
    }
    val resultsTop = appTopBarSafeInsets().asPaddingValues().calculateTopPadding() +
        GlassSearchOverlayDefaults.BarHeight + GlassSearchOverlayDefaults.VerticalPadding * 2
    val hasResults = results.isNotEmpty()
    val padding = remember(resultsTop, searchTopPadding, hasResults) {
        val horizontal = if (hasResults) 12.dp else 28.dp
        val gap = if (hasResults) 4.dp else 12.dp
        val base = PaddingValues(horizontal = horizontal, vertical = 24.dp)
        object : PaddingValues by base {
            override fun calculateTopPadding() = resultsTop + gap + searchTopPadding()
        }
    }
    if (!hasResults) {
        MiuixText(
            text = stringResource(R.string.search_empty),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            style = MiuixTheme.textStyles.footnote2,
            modifier = modifier.padding(padding),
        )
        return
    }
    val surfaceColor = MiuixTheme.colorScheme.surfaceContainer
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = padding,
    ) {
        itemsIndexed(
            items = results,
            key = { _, result -> "${result.kind.name}:${result.key}" },
        ) { index, result ->
            val radius = 16.dp
            val isFirst = index == 0
            val isLast = index == results.lastIndex
            val itemModifier = Modifier
                .fillMaxWidth()
                .squircleSurface(
                    color = surfaceColor,
                    topStart = if (isFirst) radius else 0.dp,
                    topEnd = if (isFirst) radius else 0.dp,
                    bottomEnd = if (isLast) radius else 0.dp,
                    bottomStart = if (isLast) radius else 0.dp,
                )
            SearchResultRow(
                result = result,
                keyword = keyword,
                onPick = onPick,
                modifier = itemModifier,
            )
        }
    }
}

private fun buildSearchSnapshot(context: Context): SearchCandidateSnapshot {
    val appEntries = FeatureCatalog.appSearchEntries
    val appCandidates = appEntries.map { entry ->
        val title = context.getString(entry.titleRes)
        val pathSegments = breadcrumbWithoutTrailingTitle(
            FeatureCatalog.pageTitlePath(entry.destination.pageId)
                .dropLast(1)
                .map { context.getString(it) },
            title,
        )
        val path = pathSegments.joinToString(" / ")
        val count = context.getString(R.string.catalog_app_feature_count, entry.featureCount)
        AppSearchCandidate(
            pageId = entry.destination.pageId,
            title = title,
            packageNames = entry.packageNames,
            aliases = entry.aliases.flatMap { parseSearchAliases(context.getString(it)) },
            iconPackage = entry.iconPackage,
            summary = listOf(path, count).filter { it.isNotBlank() }.joinToString(" · "),
            featureCount = entry.featureCount,
            destination = searchJumpDestination(entry.destination),
            availabilityPackages = realTargetPackages(entry.availabilityPackages),
            gateAvailabilityPackages = realTargetPackages(entry.gateAvailabilityPackages),
        )
    }
    val featureCandidates = OptionRegistry.all().mapNotNull { spec ->
        val path = AppSearchIndex.labelFor(spec.key) ?: return@mapNotNull null
        val title = context.getString(spec.titleRes)
        FeatureSearchCandidate(
            key = spec.key,
            title = title,
            breadcrumb = breadcrumbWithoutTrailingTitle(path.map { context.getString(it) }, title)
                .joinToString(" / "),
            description = spec.summaryRes.takeIf { it != 0 }?.let { context.getString(it) }.orEmpty(),
            keywords = FeatureSearchKeywords.textFor(context, spec.summaryRes),
            destination = searchJumpDestination(
                CatalogRuntimeDestinations.find(spec.key)
                    ?: FeatureCatalog.destinationFor(spec.key),
            ),
            availabilityPackages = FeatureCatalog.availabilityPackages(spec.key),
            deviceScope = spec.deviceScope,
        )
    }
    return SearchCandidateSnapshot(
        appCandidates = appCandidates,
        featureCandidates = featureCandidates,
    )
}

/**
 * 为搜索结果补齐定位目标：系统应用行与页面入口（`searchTarget == null` 的普通导航目标）
 * 在搜索场景下使用 [SEARCH_TARGET_FIRST_CARD] 约定，进入目标二级页面后定位并闪烁首张功能卡片；
 * 具体功能配置项保持原有配置键目标不变。只影响搜索候选，普通导航仍使用 `searchTarget = null`。
 */
internal fun searchJumpDestination(destination: CatalogDestination?): CatalogDestination? =
    destination?.let {
        if (it.searchTarget == null) it.copy(searchTarget = SEARCH_TARGET_FIRST_CARD) else it
    }

@Composable
private fun SearchResultRow(
    result: RankedSearchItem,
    keyword: String,
    onPick: (CatalogDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (result.kind == SearchResultKind.APP) {
        AppSearchResultRow(result = result, keyword = keyword, onPick = onPick, modifier = modifier)
    } else {
        FeatureSearchResultRow(result = result, keyword = keyword, onPick = onPick, modifier = modifier)
    }
}

@Composable
private fun AppSearchResultRow(
    result: RankedSearchItem,
    keyword: String,
    onPick: (CatalogDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = rememberAppInstallState(
        packages = result.availabilityPackages,
        preferredIconPackage = result.iconPackage,
    )
    val entryInstall = rememberEntryInstall(
        gatePackages = result.gateAvailabilityPackages,
        availabilityPackages = result.availabilityPackages,
        availabilityState = state,
    )
    val pageId = result.destination?.pageId ?: result.key
    val requiredScopes = remember(pageId) { FeatureCatalog.requiredScopePackages(pageId) }
    val scope = XposedServiceManager.scope
    val activated = XposedServiceManager.isActivated
    val scopeMissing = activated && requiredScopes.isNotEmpty() &&
        !HookStatusTargets.isScopeGranted(requiredScopes, scope)
    val statusNote = resolveHomeEntrySummary(
        loading = state.loading || entryInstall.loading,
        hostInstalled = !state.loading && state.installed,
        entryAvailable = entryInstall.entryAvailable,
        scopeMissing = scopeMissing,
        featureCount = 0,
        summaryText = null,
        checkingText = stringResource(R.string.catalog_app_status_checking),
        installedText = stringResource(R.string.catalog_app_status_installed),
        partialText = stringResource(R.string.catalog_app_partial_available),
        notInstalledText = stringResource(R.string.catalog_app_not_installed),
        scopeMissingText = stringResource(R.string.catalog_scope_not_granted),
        featureCountText = "",
    )
    BasicComponent(
        modifier = modifier,
        onClick = {
            if (entryInstall.entryAvailable) onPick(result.destination ?: CatalogDestination(result.key))
        },
        enabled = entryInstall.entryAvailable,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SystemAppIcon(state = state, size = 36.dp)
            Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                SearchResultTexts(
                    result = result,
                    keyword = keyword,
                    reason = null,
                    statusNote = statusNote,
                )
            }
        }
    }
}

@Composable
private fun FeatureSearchResultRow(
    result: RankedSearchItem,
    keyword: String,
    onPick: (CatalogDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val availability = rememberCatalogOptionAvailability(
        packages = result.availabilityPackages,
        deviceScope = result.deviceScope,
    )
    BasicComponent(
        modifier = modifier,
        onClick = {
            if (availability.available) onPick(result.destination ?: CatalogDestination(result.key))
        },
        enabled = availability.available,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            SearchResultTexts(result = result, keyword = keyword, reason = availability.reason)
        }
    }
}

@Composable
private fun SearchResultTexts(
    result: RankedSearchItem,
    keyword: String,
    reason: String?,
    statusNote: String? = null,
) {
    val colors = MiuixTheme.colorScheme
    MiuixText(
        text = highlightMatch(result.title, keyword, colors.primary),
        style = MiuixTheme.textStyles.main,
        color = colors.onSurface,
    )
    if (result.summary.isNotBlank()) {
        MiuixText(
            text = highlightMatch(result.summary, keyword, colors.primary),
            style = MiuixTheme.textStyles.body2,
            color = colors.onSurfaceVariantSummary,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
    if (!statusNote.isNullOrBlank()) {
        MiuixText(
            text = statusNote,
            style = MiuixTheme.textStyles.body2,
            color = colors.onSurfaceVariantSummary,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
    if (!reason.isNullOrBlank()) {
        MiuixText(
            text = reason,
            style = MiuixTheme.textStyles.footnote2,
            color = colors.disabledOnSecondaryVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

private fun highlightMatch(text: String, keyword: String, color: Color) = buildAnnotatedString {
    append(text)
    val style = SpanStyle(color = color)
    var start = text.indexOf(keyword, ignoreCase = true)
    while (start >= 0) {
        val end = start + keyword.length
        addStyle(style, start, end)
        start = text.indexOf(keyword, startIndex = end, ignoreCase = true)
    }
}
