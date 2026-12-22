package cn.ianzb.hyperrefine.hook.carlink

/**
 * 自定义体验应用配置解析与合并规则。
 *
 * 包名只接受合法的 Android 应用包名格式；同一包名出现在多个模式中时，
 * 按 4 -> 6 -> 7 的顺序后者覆盖前者，与界面中的选择顺序一致。
 */
object ExperienceAppsPolicy {

    const val MODE_4: Int = 4
    const val MODE_6: Int = 6
    const val MODE_7: Int = 7

    val SUPPORTED_MODES: Set<Int> = setOf(MODE_4, MODE_6, MODE_7)

    private val PACKAGE_NAME_PATTERN =
        Regex("""^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$""")

    fun isSupportedMode(mode: Int): Boolean = mode in SUPPORTED_MODES

    fun isValidPackageName(packageName: String): Boolean =
        PACKAGE_NAME_PATTERN.matches(packageName)

    fun parsePackageList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(',', '，', ';', '；', '\n', '\r', ' ', '\t')
            .map { it.trim() }
            .filter { it.isNotEmpty() && isValidPackageName(it) }
            .distinct()
    }

    fun parsePackageSet(packages: Set<String>?): List<String> {
        if (packages.isNullOrEmpty()) return emptyList()
        return packages.flatMap { parsePackageList(it) }.distinct()
    }

    fun overrides(
        mode4: List<String>,
        mode6: List<String>,
        mode7: List<String>,
    ): Map<String, Int> {
        val result = LinkedHashMap<String, Int>()
        addMode(result, mode4, MODE_4)
        addMode(result, mode6, MODE_6)
        addMode(result, mode7, MODE_7)
        return result
    }

    fun normalPackages(mode4: List<String>, mode6: List<String>): List<String> {
        val result = LinkedHashSet<String>()
        for (packageName in mode4 + mode6) {
            if (isValidPackageName(packageName)) result.add(packageName)
        }
        return result.toList()
    }

    /**
     * 将已安装的新应用追加到现有列表。
     *
     * 过滤非法包名；已存在或未安装的包名不追加；列表无变化时返回 null，
     * 便于调用方保留原结果对象。
     */
    fun mergeInstalledPackages(
        existing: List<String>,
        additions: List<String>,
        isInstalled: (String) -> Boolean,
    ): List<String>? {
        val merged = LinkedHashSet<String>(existing)
        val originalSize = merged.size
        for (packageName in additions.toSet()) {
            if (!isValidPackageName(packageName)) continue
            if (isInstalled(packageName)) merged.add(packageName)
        }
        return if (merged.size != originalSize) merged.toList() else null
    }

    private fun addMode(result: MutableMap<String, Int>, packages: List<String>, mode: Int) {
        if (!isSupportedMode(mode)) return
        for (packageName in packages) {
            if (isValidPackageName(packageName)) result[packageName] = mode
        }
    }
}
