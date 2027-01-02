package cn.ianzb.hyperrefine.ui.screen.features

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType
import cn.ianzb.hyperrefine.ui.screen.features.catalog.buildDomainCatalogPages
import cn.ianzb.hyperrefine.ui.screen.features.catalog.extraCatalogAppRows
import cn.ianzb.hyperrefine.ui.screen.features.catalog.homeCatalogGroups

internal enum class CatalogPageKind {
    GENERIC,
    NETWORK_ICONS,
    ICON_SETTINGS,
    CAPSULE,
    APP_FONT,
    IME,
    PERCENT_CC_VOLUME,
    PERCENT_CC_BRIGHTNESS,
    PERCENT_SIDE_VOLUME,
    SHARE_TARGET_RULES,
    PINNED_NOTIFICATION_RULES,
}

internal data class CatalogSection(
    val titleRes: Int,
    val specs: List<OptionSpec>,
    val componentPackage: String? = null,
    val isRelatedJump: Boolean = false,
)

internal data class CatalogAppRow(
    val pageId: String,
    val titleRes: Int,
    val iconPackage: String,
    val summaryRes: Int = 0,
    /** 显式必要作用域；为空时由 `pageRequiredScopePackages` 按单一作用域规则推导，跨多作用域页返回空列表。 */
    val scopePackages: List<String> = emptyList(),
)

internal data class CatalogHomeGroup(
    val titleRes: Int,
    val rows: List<CatalogAppRow>,
)

internal data class CatalogPage(
    val id: String,
    val titleRes: Int,
    val kind: CatalogPageKind = CatalogPageKind.GENERIC,
    val parentId: String? = null,
    val sections: List<CatalogSection> = emptyList(),
    val experimental: Boolean = false,
    val crossDeviceSettingsAction: Boolean = false,
    val appPackages: List<String> = emptyList(),
    val aliases: List<Int> = emptyList(),
    val headerNoteRes: Int = 0,
)

internal data class CatalogDestination(
    val pageId: String,
    /** 具体功能或依赖跳转的目标键；普通页面导航为 null。 */
    val searchTarget: String? = null,
    val argument: String? = null,
)

internal data class CatalogAppSearchEntry(
    val destination: CatalogDestination,
    val titleRes: Int,
    /** 图标来源，仅用于展示，不参与安装可用性判断。 */
    val iconPackage: String,
    /** 页面功能实际作用域包，用于包名搜索、详情展示与刷新跟踪。 */
    val packageNames: List<String>,
    /** 页面可用性目标包（页面包集合），只来自实际作用域，不包含 iconPackage。 */
    val availabilityPackages: List<String>,
    val aliases: List<Int>,
    val featureCount: Int,
    /** 页面进入/跳转门控可用性目标：页内含纯系统作用域叶子时为空（不按宿主应用安装状态拦截进入）。 */
    val gateAvailabilityPackages: List<String> = availabilityPackages,
    val summaryRes: Int = 0,
    /** 必要作用域（含 system 归一化包名），用于已激活状态下的作用域未勾选异常提示。 */
    val scopePackages: List<String> = emptyList(),
)

/** 动态页面在运行时登记的搜索目标（例如单个状态栏图标设置项）。 */
internal object CatalogRuntimeDestinations {
    private val destinations = mutableMapOf<String, CatalogDestination>()
    private var versionState by mutableIntStateOf(0)

    val version: Int get() = versionState

    fun register(mapping: Map<String, CatalogDestination>) {
        var changed = false
        mapping.forEach { (key, destination) ->
            if (destinations[key] != destination) {
                destinations[key] = destination
                changed = true
            }
        }
        if (changed) versionState++
    }

    fun find(key: String): CatalogDestination? = destinations[key]
}

internal const val CATALOG_SB_ICON_DETAIL_ID = "sb_icon_detail"

internal fun expandedCatalogSpecs(specs: List<OptionSpec>): List<OptionSpec> =
    specs.flatMap { spec -> listOf(spec) + expandedCatalogSpecs(spec.groupSpecs) }

/**
 * 统计目录归属树（rootId 及其 parentId 后代）内的配置叶子数量：
 * 按配置键去重，排除 ARROW 导航卡与 `isRelatedJump` 跨分类关联入口分区；
 * 多选组合项展开其子配置键计数，只按 `parentId` 归属递归，不跟随指向其它分支页面的 ARROW 跨分类跳转。
 */
internal fun countCatalogFeatureLeaves(pages: List<CatalogPage>, rootId: String): Int {
    val byId = pages.associateBy { it.id }
    if (rootId !in byId) return 0
    val childrenByParent = pages.filter { it.parentId != null }.groupBy { it.parentId!! }
    val keys = LinkedHashSet<String>()
    val visited = mutableSetOf<String>()
    fun addLeaf(spec: OptionSpec) {
        if (spec.type == OptionType.ARROW) return
        if (spec.groupSpecs.isNotEmpty()) {
            spec.groupSpecs.forEach(::addLeaf)
        } else {
            keys.add(spec.key)
        }
    }
    fun visit(pageId: String) {
        if (!visited.add(pageId)) return
        val page = byId[pageId] ?: return
        page.sections.forEach { section ->
            if (section.isRelatedJump) return@forEach
            section.specs.forEach(::addLeaf)
        }
        childrenByParent[pageId].orEmpty().forEach { child -> visit(child.id) }
    }
    visit(rootId)
    return keys.size
}

/**
 * 功能目录唯一数据源：页面归属、标题、搜索路径、系统应用行与目标应用。
 */
internal class FeatureCatalogData(declaration: List<OptionSpec> = featureSpecs()) {
    private val specs: List<OptionSpec> = declaration
    private val specsByKey: Map<String, OptionSpec> =
        expandedCatalogSpecs(specs).associateBy { it.key }

    val homeGroups: List<CatalogHomeGroup> = homeCatalogGroups()

    private val homeEntryKeys: Set<String> =
        homeGroups.flatMap { group -> group.rows }.map(CatalogAppRow::pageId).toSet()

    private val rowByPageId: Map<String, CatalogAppRow> =
        (homeGroups.flatMap { it.rows } + extraCatalogAppRows()).associateBy(CatalogAppRow::pageId)

    val pages: List<CatalogPage> = buildDomainCatalogPages(specsByKey)
    val pagesById: Map<String, CatalogPage> = pages.associateBy { it.id }

    private val ownerByKey: Map<String, CatalogPage> = buildMap {
        pages.forEach { page ->
            page.sections.forEach { section ->
                expandedCatalogSpecs(section.specs).forEach { spec ->
                    if (!containsKey(spec.key)) put(spec.key, page)
                }
            }
        }
    }
    private val sectionByKey: Map<String, CatalogSection> = buildMap {
        pages.forEach { page ->
            page.sections.forEach { section ->
                expandedCatalogSpecs(section.specs).forEach { spec ->
                    if (!containsKey(spec.key)) put(spec.key, section)
                }
            }
        }
    }

    val searchLabels: Map<String, List<Int>> = buildMap {
        pages.forEach { page ->
            page.sections.forEach { section ->
                val labels = labelsFor(page.id, section.titleRes)
                expandedCatalogSpecs(section.specs).forEach { spec ->
                    if (!containsKey(spec.key)) put(spec.key, labels)
                }
            }
        }
        pages.forEach { page ->
            if (specsByKey.containsKey(page.id)) put(page.id, pageTitlePath(page.id))
        }
    }

    private val childrenByParentId: Map<String, List<CatalogPage>> =
        pages.filter { it.parentId != null }.groupBy { it.parentId!! }

    /**
     * 全目录页面（含纯导航页）的统一可用性与必要作用域模型：
     * - 有自身叶子或显式 `appPackages` 的页面按本页实际功能推导；
     * - 纯导航页（无直接叶子且直接作用域为空）沿 `parentId` 子页递归汇总可用性目标，
     *   只要任一子分支不按应用安装门控即可进入，父页同样不按应用安装门控；
     * - 必要作用域统一由 [pageRequiredScopePackages] 计算，入口行、搜索、详情共用同一结果。
     */
    private val pageScopeModelById: Map<String, PageScopeModel> by lazy {
        val memo = HashMap<String, PageScopeModel>()
        val visiting = HashSet<String>()
        fun compute(pageId: String): PageScopeModel {
            memo[pageId]?.let { return it }
            val page = pagesById[pageId] ?: return PageScopeModel(emptyList(), emptyList(), emptyList())
            if (!visiting.add(pageId)) return PageScopeModel(emptyList(), emptyList(), emptyList())
            try {
                val directScope = pageScopePackages(page.appPackages, page.sections)
                val hasDirectLeaves = page.sections.any { section ->
                    !section.isRelatedJump && section.specs.any { it.type != OptionType.ARROW }
                }
                val explicitRowScopes = rowByPageId[page.id]?.scopePackages.orEmpty()
                val model = if (hasDirectLeaves || directScope.isNotEmpty()) {
                    PageScopeModel(
                        availabilityPackages = directScope,
                        gateAvailabilityPackages = pageEntryGatePackages(directScope, page.sections),
                        requiredScopePackages = pageRequiredScopePackages(
                            explicitRowScopes = explicitRowScopes,
                            appPackages = page.appPackages,
                            sections = page.sections,
                        ),
                    )
                } else {
                    val childModels = childrenByParentId[page.id].orEmpty().map { compute(it.id) }
                    if (childModels.isNotEmpty()) {
                        val childGates = childModels.map { it.gateAvailabilityPackages }
                        PageScopeModel(
                            availabilityPackages = realTargetPackages(childModels.flatMap { it.availabilityPackages }),
                            gateAvailabilityPackages = if (childGates.any { it.isEmpty() }) {
                                emptyList()
                            } else {
                                realTargetPackages(childGates.flatten())
                            },
                            requiredScopePackages = pageRequiredScopePackages(
                                explicitRowScopes = explicitRowScopes,
                                appPackages = page.appPackages,
                                sections = page.sections,
                                childRequiredScopes = childModels.map { it.requiredScopePackages },
                            ),
                        )
                    } else {
                        PageScopeModel(
                            availabilityPackages = emptyList(),
                            gateAvailabilityPackages = emptyList(),
                            requiredScopePackages = pageRequiredScopePackages(
                                explicitRowScopes = explicitRowScopes,
                                appPackages = page.appPackages,
                                sections = page.sections,
                            ),
                        )
                    }
                }
                memo[pageId] = model
                return model
            } finally {
                visiting.remove(pageId)
            }
        }
        pages.associate { page -> page.id to compute(page.id) }
    }

    /** 当前页及目录归属子页面的配置叶子数：递归汇总、按配置键去重、排除 ARROW 与关联跳转分区。 */
    val featureCountByPage: Map<String, Int> = pages.associate { page ->
        page.id to countCatalogFeatureLeaves(pages, page.id)
    }

    val appSearchEntries: List<CatalogAppSearchEntry> = buildList {
        for (row in homeGroups.flatMap { it.rows } + extraCatalogAppRows()) {
            val page = pagesById[row.pageId] ?: continue
            val model = pageScopeModelById[page.id] ?: continue
            add(
                CatalogAppSearchEntry(
                    destination = CatalogDestination(page.id),
                    titleRes = row.titleRes,
                    iconPackage = row.iconPackage,
                    packageNames = model.availabilityPackages,
                    availabilityPackages = model.availabilityPackages,
                    aliases = page.aliases,
                    featureCount = featureCountByPage[page.id] ?: 0,
                    gateAvailabilityPackages = model.gateAvailabilityPackages,
                    summaryRes = row.summaryRes,
                    scopePackages = model.requiredScopePackages,
                ),
            )
        }
    }.distinctBy { it.destination.pageId }

    private val appSearchEntriesByPageId: Map<String, CatalogAppSearchEntry> =
        appSearchEntries.associateBy { it.destination.pageId }

    /** 系统应用页面可用性目标的并集；不包含仅作图标来源的包。 */
    val appAvailabilityPackages: List<String> = appSearchEntries
        .flatMap { it.availabilityPackages }
        .distinct()

    /** 系统应用图标来源包，仅用于列表/搜索的图标加载与刷新。 */
    val appIconPackages: List<String> = realTargetPackages(appSearchEntries.map { it.iconPackage })

    /** 系统应用列表与全局搜索整体刷新需要跟踪的包：可用性目标 + 图标来源。 */
    val appTrackingPackages: List<String> = (appAvailabilityPackages + appIconPackages).distinct()

    /** 搜索结果可用性刷新需跟踪的全部包：应用行跟踪包 + 所有配置项可用性目标包（含输入法等非应用行包）。 */
    val searchTrackingPackages: List<String> by lazy {
        realTargetPackages(
            buildList {
                addAll(appTrackingPackages)
                pages.forEach { page ->
                    page.sections.forEach { section ->
                        section.specs.forEach { spec -> addAll(availabilityPackages(spec.key)) }
                    }
                }
            },
        )
    }

    /**
     * 单个目录页打开时需要跟踪安装状态的真实应用包：
     * - 应用详情页保留自身可用性目标与图标来源包；
     * - 其余页面汇总本页组件分区包、各叶子与 ARROW（含跨页关联入口）的可用性目标包，过滤非真实应用包。
     */
    fun pageTrackingPackages(pageId: String): List<String> {
        val page = pagesById[pageId] ?: return emptyList()
        val packages = buildList {
            appSearchEntriesByPageId[pageId]?.let { entry ->
                addAll(entry.availabilityPackages)
                add(entry.iconPackage)
            }
            page.sections.forEach { section ->
                section.componentPackage?.let(::add)
                section.specs.forEach { spec -> addAll(availabilityPackages(spec.key)) }
            }
        }
        return realTargetPackages(packages)
    }

    /** 页面进入/跨页跳转门控的可用性目标包：与首页入口行 `gateAvailabilityPackages` 完全一致。 */
    fun pageAvailabilityPackages(pageId: String): List<String> =
        pageScopeModelById[pageId]?.gateAvailabilityPackages.orEmpty()

    private val iconDetailComponentByKey: Map<String, String> = mapOf(
        StatusBarKeys.WIFI_ACTIVITY to StatusBarIconRegistry.WIFI,
        StatusBarKeys.HIDE_TYPE to StatusBarIconRegistry.MOBILE,
        StatusBarKeys.DUAL_MODE to StatusBarIconRegistry.MOBILE,
        StatusBarKeys.DUAL_SCALE to StatusBarIconRegistry.MOBILE,
        StatusBarKeys.DUAL_LEFT_GAP to StatusBarIconRegistry.MOBILE,
        StatusBarKeys.DUAL_RIGHT_GAP to StatusBarIconRegistry.MOBILE,
        StatusBarExtraKeys.MOBILE_ACTIVITY to StatusBarIconRegistry.MOBILE,
        StatusBarExtraKeys.MOBILE_TYPE_TEXT_CUSTOM to StatusBarIconRegistry.MOBILE,
        StatusBarExtraKeys.BATTERY_HIDE_ICON to StatusBarIconRegistry.BATTERY,
        StatusBarExtraKeys.BATTERY_HIDE_DIGITAL to StatusBarIconRegistry.BATTERY,
        StatusBarExtraKeys.BATTERY_HIDE_PERCENT_MARK to StatusBarIconRegistry.BATTERY,
        StatusBarExtraKeys.BATTERY_HIDE_CHARGE to StatusBarIconRegistry.BATTERY,
    )

    operator fun get(pageId: String): CatalogPage? = pagesById[pageId]

    fun ownerOf(specKey: String): CatalogPage? = ownerByKey[specKey]

    fun appSearchEntry(pageId: String): CatalogAppSearchEntry? =
        appSearchEntriesByPageId[pageId]

    private val availabilityPackagesByKey: Map<String, List<String>> by lazy {
        specsByKey.keys.associateWith(::resolveAvailabilityPackages)
    }

    /**
     * 配置项安装可用性依赖的包：
     * - 跳转入口（目标页不同于所属页）统一按最终目标页面的可用性目标判断；
     * - 普通配置项优先取组件分区包，其次取自身目标包中的真实应用包；
     * - 显式声明了目标包但只含 `system` 等系统占位符时不门控应用安装状态；未声明目标包时才回退所属应用页作用域。
     */
    fun availabilityPackages(specKey: String): List<String> =
        availabilityPackagesByKey[specKey].orEmpty()

    private fun resolveAvailabilityPackages(specKey: String): List<String> {
        val spec = specsByKey[specKey] ?: return emptyList()
        val owner = ownerByKey[specKey]
        if (spec.type == OptionType.ARROW) {
            val destinationPageId = destinationFor(specKey)?.pageId
            if (destinationPageId != null && destinationPageId != owner?.id) {
                return pageAvailabilityPackages(destinationPageId)
            }
        }
        if (owner == null) return emptyList()
        return featureAvailabilityPackages(
            appEntry = appSearchEntriesByPageId[owner.id],
            sectionComponentPackage = sectionByKey[specKey]?.componentPackage,
            specTargetPackages = spec.targetPackages,
        )
    }

    fun childrenOf(pageId: String): List<CatalogPage> = childrenByParentId[pageId].orEmpty()

    fun isHomeEntry(key: String): Boolean = key in homeEntryKeys

    /** 页面在导航中的完整标题链：首页根入口页 → 各层 parentId 子页标题（首页分组名只是分组标题，不入链）。 */
    fun pageTitlePath(pageId: String): List<Int> {
        val page = pagesById[pageId] ?: return emptyList()
        return generateSequence(page) { it.parentId?.let { pagesById[it] } }
            .map { it.titleRes }
            .toList()
            .asReversed()
    }

    /** 页面必要作用域（与 [CatalogAppSearchEntry.scopePackages] 同源），仅用于缺失提示与按需申请。 */
    fun requiredScopePackages(pageId: String): List<String> =
        pageScopeModelById[pageId]?.requiredScopePackages.orEmpty()

    fun labelsFor(pageId: String, sectionTitleRes: Int = 0): List<Int> {
        val path = pageTitlePath(pageId)
        if (path.isEmpty()) return emptyList()
        return if (sectionTitleRes != 0 && path.size < 4) path + sectionTitleRes else path
    }

    fun destinationFor(key: String): CatalogDestination? {
        if (key == KEY_AOD) return CatalogDestination(KEY_AOD_DISPLAY, KEY_AOD_FULL)
        val page = pagesById[key]
        if (page != null && page.kind != CatalogPageKind.ICON_SETTINGS) {
            return CatalogDestination(page.id)
        }
        val owner = ownerByKey[key] ?: return null
        iconDetailComponentByKey[key]?.let { component ->
            return CatalogDestination(CATALOG_SB_ICON_DETAIL_ID, key, component)
        }
        return CatalogDestination(owner.id, key)
    }

    /**
     * 页面刷新动作只包含本页直接叶子配置项的真实目标，不汇总子页面或系统应用行。
     */
    fun restartPackages(pageId: String): List<String> {
        val page = pagesById[pageId] ?: return emptyList()
        return realTargetPackages(
            page.sections
                .flatMap { expandedCatalogSpecs(it.specs) }
                .filter { it.type != OptionType.ARROW && it.groupSpecs.isEmpty() }
                .flatMap { it.targetPackages },
        )
    }
}

private data class PageScopeModel(
    val availabilityPackages: List<String>,
    val gateAvailabilityPackages: List<String>,
    val requiredScopePackages: List<String>,
)

internal object FeatureCatalog {
    const val SB_ICON_DETAIL_ID = CATALOG_SB_ICON_DETAIL_ID
    const val CATALOG_VERSION = 22

    private val data = FeatureCatalogData()

    val homeGroups: List<CatalogHomeGroup> get() = data.homeGroups
    val pages: List<CatalogPage> get() = data.pages
    val pagesById: Map<String, CatalogPage> get() = data.pagesById
    val searchLabels: Map<String, List<Int>> get() = data.searchLabels
    val featureCountByPage: Map<String, Int> get() = data.featureCountByPage
    val appSearchEntries: List<CatalogAppSearchEntry> get() = data.appSearchEntries
    val appAvailabilityPackages: List<String> get() = data.appAvailabilityPackages
    val appIconPackages: List<String> get() = data.appIconPackages
    val appTrackingPackages: List<String> get() = data.appTrackingPackages
    val searchTrackingPackages: List<String> get() = data.searchTrackingPackages

    operator fun get(pageId: String): CatalogPage? = data[pageId]

    fun ownerOf(specKey: String): CatalogPage? = data.ownerOf(specKey)

    fun appSearchEntry(pageId: String): CatalogAppSearchEntry? = data.appSearchEntry(pageId)

    fun availabilityPackages(specKey: String): List<String> = data.availabilityPackages(specKey)

    fun pageAvailabilityPackages(pageId: String): List<String> = data.pageAvailabilityPackages(pageId)

    fun pageTrackingPackages(pageId: String): List<String> = data.pageTrackingPackages(pageId)

    fun childrenOf(pageId: String): List<CatalogPage> = data.childrenOf(pageId)

    fun isHomeEntry(key: String): Boolean = data.isHomeEntry(key)

    fun pageTitlePath(pageId: String): List<Int> = data.pageTitlePath(pageId)

    fun labelsFor(pageId: String, sectionTitleRes: Int = 0): List<Int> =
        data.labelsFor(pageId, sectionTitleRes)

    fun destinationFor(key: String): CatalogDestination? = data.destinationFor(key)

    fun restartPackages(pageId: String): List<String> = data.restartPackages(pageId)

    fun requiredScopePackages(pageId: String): List<String> = data.requiredScopePackages(pageId)
}
