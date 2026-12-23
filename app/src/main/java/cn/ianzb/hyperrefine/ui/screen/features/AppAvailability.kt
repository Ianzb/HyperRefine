package cn.ianzb.hyperrefine.ui.screen.features

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.device.DeviceType
import cn.ianzb.hyperrefine.prefs.OptionType

/** 安装检测的聚合快照：页面与搜索共用同一套“任一目标包已安装即可用”规则。 */
internal data class AppInstallStatus(
    val loading: Boolean,
    val installed: Boolean,
)

/**
 * 聚合多包安装状态：
 * - 任一真实目标包已安装 → 立即可用；
 * - 否则只要还有包在检测 → 继续等待；
 * - 全部检测完且都未安装 → 不可用。
 * 空目标列表视为不依赖安装状态。
 */
internal fun aggregateInstallStatus(statuses: List<AppInstallStatus>): AppInstallStatus {
    if (statuses.isEmpty()) return AppInstallStatus(loading = false, installed = true)
    if (statuses.any { !it.loading && it.installed }) return AppInstallStatus(loading = false, installed = true)
    if (statuses.any { it.loading }) return AppInstallStatus(loading = true, installed = false)
    return AppInstallStatus(loading = false, installed = false)
}

/** 去掉通配符与系统占位符，只保留真正用于安装判定的包名。 */
internal fun realTargetPackages(packages: List<String>): List<String> =
    packages.filter { it.isNotBlank() && it != "*" && it != "system" }.distinct()

/**
 * 多组件应用的部分缺失提示：仅在多个组件检测完毕、部分已安装而另一部分缺失时返回缺失包名；
 * 单组件、全部已装、全部未装（聚合状态已表达“未安装”）或仍在检测时返回空列表。
 */
internal fun partialMissingPackages(
    statuses: List<Pair<String, AppInstallStatus>>,
): List<String> {
    if (statuses.size < 2 || statuses.any { it.second.loading }) return emptyList()
    val missing = statuses.filterNot { it.second.installed }.map { it.first }
    return if (missing.isEmpty() || missing.size == statuses.size) emptyList() else missing
}

/** 设备形态不在 [scope] 白名单时返回对应简短原因资源；满足白名单或未声明时返回 null。 */
internal fun deviceScopeUnavailableReasonRes(scope: Set<DeviceType>?, current: DeviceType): Int? {
    if (scope.isNullOrEmpty() || current in scope) return null
    return when {
        scope == setOf(DeviceType.PAD, DeviceType.FOLD) -> R.string.option_unavailable_device_pad_fold
        scope == setOf(DeviceType.PAD) -> R.string.option_unavailable_device_pad
        scope == setOf(DeviceType.FOLD) -> R.string.option_unavailable_device_fold
        scope == setOf(DeviceType.PHONE) -> R.string.option_unavailable_device_phone
        else -> R.string.option_unavailable_device_other
    }
}

internal enum class OptionUnavailableKind {
    NONE,
    PACKAGE_NOT_INSTALLED,
    DEVICE_SCOPE,
}

internal data class OptionAvailabilityDecision(
    val available: Boolean,
    val loading: Boolean,
    val kind: OptionUnavailableKind,
    val reasonNames: List<String> = emptyList(),
    val deviceReasonRes: Int? = null,
)

internal data class CatalogOptionAvailability(
    val available: Boolean,
    val loading: Boolean,
    val reason: String?,
)

/**
 * 安装状态 + 设备形态的单一可用性判定（详情页、跨页入口、搜索结果共用）：
 * - [statuses] 传各真实目标包状态（也可传聚合后的单元素状态列表，判定结果等价）；
 * - 目标包全部未安装且检测完成时优先给未安装原因（[shortNames] 为空则用通用文案）；
 * - 其余情况下设备形态不符时给设备原因（含包仍在检测中的场景）；
 * - 可用性与旧规则一致：`!loading && installed && 设备在白名单内`（空目标列表视为不依赖安装）。
 */
internal fun resolveOptionAvailability(
    targets: List<String>,
    statuses: List<AppInstallStatus>,
    shortNames: List<String?>,
    deviceScope: Set<DeviceType>?,
    currentDeviceType: DeviceType,
): OptionAvailabilityDecision {
    val realTargets = realTargetPackages(targets)
    val aggregate = aggregateInstallStatus(statuses)
    val deviceReasonRes = deviceScopeUnavailableReasonRes(deviceScope, currentDeviceType)
    val packageReasonNeeded = realTargets.isNotEmpty() &&
        statuses.none { it.loading } && statuses.none { it.installed }
    return when {
        packageReasonNeeded -> {
            val names = realTargets.mapIndexedNotNull { index, pkg ->
                val name = shortNames.getOrNull(index)?.trim().orEmpty()
                if (name.isNotEmpty() && name != pkg) name else null
            }.distinct()
            OptionAvailabilityDecision(
                available = false,
                loading = false,
                kind = OptionUnavailableKind.PACKAGE_NOT_INSTALLED,
                reasonNames = names,
            )
        }
        deviceReasonRes != null -> OptionAvailabilityDecision(
            available = false,
            loading = aggregate.loading,
            kind = OptionUnavailableKind.DEVICE_SCOPE,
            deviceReasonRes = deviceReasonRes,
        )
        else -> OptionAvailabilityDecision(
            available = !aggregate.loading && aggregate.installed,
            loading = aggregate.loading,
            kind = OptionUnavailableKind.NONE,
        )
    }
}

/** 常见目标包的简短中文名称资源；未知包返回 null，调用方回退到不含包名的通用说明。 */
internal fun shortPackageNameRes(packageName: String): Int? = when (packageName) {
    "com.sohu.inputmethod.sogou.xiaomi" -> R.string.sogou_ime_title
    "com.xiaomi.type" -> R.string.voice_assist_ime_title
    "com.miui.phrase" -> R.string.phrase_reorder_section
    "com.android.systemui" -> R.string.feature_system_ui
    "com.miui.home" -> R.string.section_home
    "com.android.fileexplorer" -> R.string.top_bar_advanced_file_explorer
    "com.miui.powerkeeper" -> R.string.section_powerkeeper
    "com.android.settings" -> R.string.tab_settings
    "com.miui.securitycenter" -> R.string.app_security_center_title
    "com.miui.personalassistant" -> R.string.feature_assistant
    "com.miui.packageinstaller" -> R.string.package_installer_title
    "com.android.camera" -> R.string.app_camera_title
    "com.miui.notes" -> R.string.top_bar_advanced_notes
    "com.miui.calculator" -> R.string.top_bar_advanced_calculator
    "com.miui.voicetrigger" -> R.string.extra_voicetrigger_title
    "com.miui.voiceassist" -> R.string.app_voice_assist_title
    else -> null
}

/**
 * 部分缺失提示的简短应用名称：优先取短名称映射，其次取分区名称；
 * 绝不回退到原始包名，解析不到简短名称时跳过该项；结果保持顺序并去重。
 */
internal fun missingComponentDisplayNames(
    missingPackages: List<String>,
    shortNameByPackage: Map<String, String>,
    sectionTitleByPackage: Map<String, String>,
): List<String> = missingPackages.mapNotNull { packageName ->
    val shortName = shortNameByPackage[packageName]?.trim().orEmpty()
    val sectionTitle = sectionTitleByPackage[packageName]?.trim().orEmpty()
    when {
        shortName.isNotEmpty() && shortName != packageName -> shortName
        sectionTitle.isNotEmpty() && sectionTitle != packageName -> sectionTitle
        else -> null
    }
}.distinct()

/**
 * 页面功能实际作用域的并集：
 * - 显式 `appPackages` 优先；
 * - 否则由分区的组件包与叶子配置项目标包推导；
 * - 不读取条目图标的 `iconPackage`，避免图标来源影响可用性。
 */
internal fun pageScopePackages(
    explicitPackages: List<String>,
    sections: List<CatalogSection>,
): List<String> {
    val explicit = realTargetPackages(explicitPackages)
    if (explicit.isNotEmpty()) return explicit
    val derived = buildList {
        sections.forEach { section ->
            section.componentPackage?.takeIf { it.isNotBlank() }?.let(::add)
            section.specs
                .filter { it.type != OptionType.ARROW }
                .forEach { spec -> addAll(realTargetPackages(spec.targetPackages)) }
        }
    }
    return realTargetPackages(derived)
}

/**
 * 单个配置项的功能实际作用域：
 * - 带组件分区标记时以该组件包为准；
 * - 否则优先使用配置项自身的目标包；
 * - 显式声明了目标包但只含 `system` 等系统占位符时按系统作用域处理，不回退到所属应用包门控；
 * - 配置项未声明目标包时，应用页回退到页面可用性目标包；非应用页且未声明目标包时不门控。
 */
internal fun featureAvailabilityPackages(
    appEntry: CatalogAppSearchEntry?,
    sectionComponentPackage: String?,
    specTargetPackages: List<String>,
): List<String> {
    val component = sectionComponentPackage?.takeIf { it.isNotBlank() }
    if (component != null) return listOf(component)
    val own = realTargetPackages(specTargetPackages)
    if (own.isNotEmpty()) return own
    if (specTargetPackages.isNotEmpty()) return emptyList()
    return appEntry?.availabilityPackages.orEmpty()
}

/**
 * 页面进入 / 跨页跳转门控的安装可用性目标：
 * 页内直接包含纯系统作用域叶子（显式声明 `targetPackages` 但无真实应用包）时，页内存在不依赖宿主
 * 应用安装即可用的功能，返回空列表表示页面进入不按应用安装状态门控（页内各开关仍按自身作用域独立灰显）；
 * 其余页面原样返回 [baseAvailabilityPackages]。返回值要么等于 [baseAvailabilityPackages]，要么为空。
 */
internal fun pageEntryGatePackages(
    baseAvailabilityPackages: List<String>,
    sections: List<CatalogSection>,
): List<String> {
    val hasPureSystemLeaf = sections.any { section ->
        !section.isRelatedJump && section.specs.any { spec ->
            spec.type != OptionType.ARROW &&
                spec.targetPackages.isNotEmpty() &&
                realTargetPackages(spec.targetPackages).isEmpty()
        }
    }
    return if (hasPureSystemLeaf) emptyList() else baseAvailabilityPackages
}

/** 系统应用列表行可点击进入的安装可用性：页面门控目标为空表示不按应用安装状态拦截进入。 */
internal fun pageEntryInstallEnabled(gatePackages: List<String>, hostInstalled: Boolean): Boolean =
    gatePackages.isEmpty() || hostInstalled

/**
 * 系统应用本体安装状态文案（列表行、搜索应用条目、详情页顶部卡片共用）：
 * 宿主应用未安装但页面门控允许进入时统一显示「部分功能可用」，而非「未安装」。
 */
internal fun catalogAppStatusTextRes(
    loading: Boolean,
    hostInstalled: Boolean,
    entryAvailable: Boolean,
): Int = when {
    loading -> R.string.catalog_app_status_checking
    hostInstalled -> R.string.catalog_app_status_installed
    entryAvailable -> R.string.catalog_app_partial_available
    else -> R.string.catalog_app_not_installed
}
