package cn.ianzb.hyperrefine.hook.powerkeeper

/**
 * 电池优化白名单批量写入过滤策略：
 * - 单项写入保持原样放行（现有手动添加路径不受影响）；
 * - 批量写入（系统规则同步会把目标应用与 always-white 应用合并为一批）只放行用户在省电策略中
 *   明确设为「无限制」的应用，其余系统或云配置自动恢复项继续跳过。
 */
internal object PreventBatteryWhitelistPolicy {

    const val BG_CONTROL_NO_RESTRICT = "noRestrict"

    fun selectAllowedPackages(
        packages: List<String>,
        userNoRestrictPackages: Set<String>,
    ): List<String> {
        if (packages.size <= 1) return packages
        return packages.filter { it.isNotBlank() && it in userNoRestrictPackages }
    }
}
