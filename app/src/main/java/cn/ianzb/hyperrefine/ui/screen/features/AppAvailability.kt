package cn.ianzb.hyperrefine.ui.screen.features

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
 * - 配置项未声明目标包时，应用页回退到页面可用性目标包；
 * - 非应用页且未声明目标包时不门控。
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
    return appEntry?.availabilityPackages.orEmpty()
}
