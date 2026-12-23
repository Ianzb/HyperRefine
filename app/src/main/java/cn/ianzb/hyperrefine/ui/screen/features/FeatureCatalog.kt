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

internal enum class CatalogPageKind {
    GENERIC,
    SYSTEM_APPS,
    NETWORK_ICONS,
    ICON_SETTINGS,
    CAPSULE,
    APP_FONT,
    IME,
    PERCENT_CC_VOLUME,
    PERCENT_CC_BRIGHTNESS,
    PERCENT_SIDE_VOLUME,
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
)

internal data class CatalogAppGroup(
    val titleRes: Int,
    val rows: List<CatalogAppRow>,
)

internal data class CatalogPage(
    val id: String,
    val titleRes: Int,
    val kind: CatalogPageKind = CatalogPageKind.GENERIC,
    val parentId: String? = null,
    val sections: List<CatalogSection> = emptyList(),
    val appGroups: List<CatalogAppGroup> = emptyList(),
    val experimental: Boolean = false,
    val crossDeviceSettingsAction: Boolean = false,
    val appPackages: List<String> = emptyList(),
    val aliases: List<Int> = emptyList(),
    val headerNoteRes: Int = 0,
)

internal data class CatalogRootGroup(
    val titleRes: Int,
    val entryKeys: List<String>,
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

/**
 * 统计目录归属树（rootId 及其 parentId 后代）内的配置叶子数量：
 * 按配置键去重，排除 ARROW 导航卡与 `isRelatedJump` 跨分类关联入口分区；
 * 只按 `parentId` 归属递归，不跟随指向其它分支页面的 ARROW 跨分类跳转。
 */
internal fun countCatalogFeatureLeaves(pages: List<CatalogPage>, rootId: String): Int {
    val byId = pages.associateBy { it.id }
    if (rootId !in byId) return 0
    val childrenByParent = pages.filter { it.parentId != null }.groupBy { it.parentId!! }
    val keys = LinkedHashSet<String>()
    val visited = mutableSetOf<String>()
    fun visit(pageId: String) {
        if (!visited.add(pageId)) return
        val page = byId[pageId] ?: return
        page.sections.forEach { section ->
            if (section.isRelatedJump) return@forEach
            section.specs.forEach { spec ->
                if (spec.type != OptionType.ARROW) keys.add(spec.key)
            }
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
    private val specsByKey: Map<String, OptionSpec> = specs.associateBy { it.key }

    val rootGroups: List<CatalogRootGroup> = listOf(
        CatalogRootGroup(
            R.string.feature_group_system_ui,
            listOf(
                KEY_STATUS_BAR_ROOT,
                KEY_CONTROL_CENTER,
                KEY_NOTIFICATION_CENTER,
                KEY_VOLUME_SOUND,
                KEY_LOCK_DISPLAY,
                KEY_MULTITASK_HOME,
                KEY_APPEARANCE,
            ),
        ),
        CatalogRootGroup(
            R.string.feature_group_system_features,
            listOf(
                KEY_DISPLAY_SCREEN,
                KEY_WINDOW_MANAGER,
                KEY_SYSTEM_PERFORMANCE,
                KEY_NETWORK_COMMUNICATION,
                KEY_SECURITY_PRIVACY,
                KEY_DEVICE_CONNECT,
            ),
        ),
        CatalogRootGroup(
            R.string.feature_group_apps,
            listOf(
                KEY_APP_ENHANCEMENTS,
                KEY_SYSTEM_APPS,
            ),
        ),
        CatalogRootGroup(
            R.string.feature_group_experimental,
            listOf(KEY_ASSISTANT),
        ),
    )

    private val rootEntryKeys: Set<String> = rootGroups.flatMap { it.entryKeys }.toSet()

    val pages: List<CatalogPage> = buildDomainCatalogPages(specsByKey)
    val pagesById: Map<String, CatalogPage> = pages.associateBy { it.id }
    private val pageScopePackagesById: Map<String, List<String>> = pages.associate { page ->
        page.id to pageScopePackages(page.appPackages, page.sections)
    }

    private val ownerByKey: Map<String, CatalogPage> = buildMap {
        pages.forEach { page ->
            page.sections.forEach { section ->
                section.specs.forEach { spec ->
                    if (!containsKey(spec.key)) put(spec.key, page)
                }
            }
        }
    }
    private val sectionByKey: Map<String, CatalogSection> = buildMap {
        pages.forEach { page ->
            page.sections.forEach { section ->
                section.specs.forEach { spec ->
                    if (!containsKey(spec.key)) put(spec.key, section)
                }
            }
        }
    }

    val searchLabels: Map<String, List<Int>> = buildMap {
        rootGroups.forEach { group ->
            group.entryKeys.forEach { key -> put(key, listOf(group.titleRes)) }
        }
        pages.forEach { page ->
            page.sections.forEach { section ->
                val labels = labelsFor(page.id, section.titleRes)
                section.specs.forEach { spec ->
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

    /** 当前页及目录归属子页面的配置叶子数：递归汇总、按配置键去重、排除 ARROW 与关联跳转分区。 */
    val featureCountByPage: Map<String, Int> = pages.associate { page ->
        page.id to countCatalogFeatureLeaves(pages, page.id)
    }

    val appSearchEntries: List<CatalogAppSearchEntry> = buildList {
        val systemApps = pages.firstOrNull { it.id == KEY_SYSTEM_APPS } ?: return@buildList
        for (group in systemApps.appGroups) {
            for (row in group.rows) {
                val page = pagesById[row.pageId] ?: continue
                val scopePackages = pageScopePackagesById[page.id].orEmpty()
                add(
                    CatalogAppSearchEntry(
                        destination = CatalogDestination(page.id),
                        titleRes = row.titleRes,
                        iconPackage = row.iconPackage,
                        packageNames = scopePackages,
                        availabilityPackages = scopePackages,
                        aliases = page.aliases,
                        featureCount = featureCountByPage[page.id] ?: 0,
                        gateAvailabilityPackages = pageEntryGatePackages(scopePackages, page.sections),
                    ),
                )
            }
        }
    }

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
     * - 系统应用聚合列表页由全局 appTrackingPackages 统一刷新，返回空列表；
     * - 应用详情页保留自身可用性目标与图标来源包；
     * - 其余页面汇总本页组件分区包、各叶子与 ARROW（含跨页关联入口）的可用性目标包，过滤非真实应用包。
     */
    fun pageTrackingPackages(pageId: String): List<String> {
        val page = pagesById[pageId] ?: return emptyList()
        if (page.appGroups.isNotEmpty()) return emptyList()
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

    /** 页面进入/跨页跳转门控的可用性目标包：与页面内叶子可用性口径一致，页内含纯系统叶子时不门控应用安装。 */
    fun pageAvailabilityPackages(pageId: String): List<String> =
        appSearchEntry(pageId)?.gateAvailabilityPackages ?: pageScopePackagesById[pageId].orEmpty()

    private val iconDetailComponentByKey: Map<String, String> = mapOf(
        StatusBarKeys.WIFI_ACTIVITY to StatusBarIconRegistry.WIFI,
        StatusBarKeys.HIDE_TYPE to StatusBarIconRegistry.MOBILE,
        StatusBarKeys.DUAL_MODE to StatusBarIconRegistry.MOBILE,
        StatusBarKeys.DUAL_SCALE to StatusBarIconRegistry.MOBILE,
        StatusBarKeys.DUAL_LEFT_GAP to StatusBarIconRegistry.MOBILE,
        StatusBarKeys.DUAL_RIGHT_GAP to StatusBarIconRegistry.MOBILE,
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
        val owner = ownerByKey[specKey] ?: return emptyList()
        val spec = specsByKey[specKey] ?: return emptyList()
        if (spec.type == OptionType.ARROW) {
            val destinationPageId = destinationFor(specKey)?.pageId
            if (destinationPageId != null && destinationPageId != owner.id) {
                return pageAvailabilityPackages(destinationPageId)
            }
        }
        return featureAvailabilityPackages(
            appEntry = appSearchEntriesByPageId[owner.id],
            sectionComponentPackage = sectionByKey[specKey]?.componentPackage,
            specTargetPackages = spec.targetPackages,
        )
    }

    fun childrenOf(pageId: String): List<CatalogPage> = childrenByParentId[pageId].orEmpty()

    fun isRootEntry(key: String): Boolean = key in rootEntryKeys

    fun rootGroupFor(pageId: String): CatalogRootGroup? {
        val page = pagesById[pageId] ?: return null
        var top = page
        while (true) {
            val parent = top.parentId?.let { pagesById[it] } ?: break
            top = parent
        }
        return rootGroups.firstOrNull { top.id in it.entryKeys }
    }

    /** 页面在导航中的完整标题链：根分组 → 各层页面标题。 */
    fun pageTitlePath(pageId: String): List<Int> {
        val page = pagesById[pageId] ?: return emptyList()
        val root = rootGroupFor(pageId) ?: return emptyList()
        val chain = generateSequence(page) { it.parentId?.let { pagesById[it] } }
            .map { it.titleRes }
            .toList()
            .asReversed()
        return listOf(root.titleRes) + chain
    }

    fun labelsFor(pageId: String, sectionTitleRes: Int = 0): List<Int> {
        val path = pageTitlePath(pageId)
        if (path.isEmpty()) return emptyList()
        return if (sectionTitleRes != 0 && path.size < 4) path + sectionTitleRes else path
    }

    fun destinationFor(key: String): CatalogDestination? {
        if (key == KEY_AOD) return CatalogDestination(KEY_LOCK_DISPLAY, KEY_AOD_FULL)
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
        if (page.appGroups.isNotEmpty()) return emptyList()
        return realTargetPackages(
            page.sections
                .flatMap { it.specs }
                .filter { it.type != OptionType.ARROW }
                .flatMap { it.targetPackages },
        )
    }
}

internal object FeatureCatalog {
    const val SB_ICON_DETAIL_ID = CATALOG_SB_ICON_DETAIL_ID
    const val CATALOG_VERSION = 10

    private val data = FeatureCatalogData()

    val rootGroups: List<CatalogRootGroup> get() = data.rootGroups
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

    fun isRootEntry(key: String): Boolean = data.isRootEntry(key)

    fun rootGroupFor(pageId: String): CatalogRootGroup? = data.rootGroupFor(pageId)

    fun pageTitlePath(pageId: String): List<Int> = data.pageTitlePath(pageId)

    fun labelsFor(pageId: String, sectionTitleRes: Int = 0): List<Int> =
        data.labelsFor(pageId, sectionTitleRes)

    fun destinationFor(key: String): CatalogDestination? = data.destinationFor(key)

    fun restartPackages(pageId: String): List<String> = data.restartPackages(pageId)
}
