package cn.ianzb.hyperrefine.hook.systemui.notification

/**
 * 通知置顶应用规则的纯 Kotlin 编解码与校验。
 *
 * 持久化格式为每行一条 `packageName:priority`，priority 为非负整数；
 * 数值越小越靠前，不同应用允许使用相同优先级。
 */
object PinnedNotificationRuleCodec {
    const val MAX_RULES = 64
    const val MIN_PRIORITY = 0
    const val MAX_ENCODED_LENGTH = 4096

    private val PACKAGE_REGEX = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

    data class Rule(val packageName: String, val priority: Int)

    sealed class SelectionError {
        data object EmptyPackage : SelectionError()
        data object InvalidPackage : SelectionError()
        data object InvalidPriority : SelectionError()
        data class PackageExists(val packageName: String) : SelectionError()
        data object TooMany : SelectionError()
    }

    fun isValidPackageName(packageName: String): Boolean =
        packageName.length <= 255 && PACKAGE_REGEX.matches(packageName)

    fun isValidPriority(priority: Int): Boolean = priority >= MIN_PRIORITY

    /** 解析配置文本；非法或重复 packageName 的行会被丢弃，同一应用后出现的规则生效。 */
    fun parse(raw: String?): List<Rule> {
        if (raw.isNullOrBlank()) return emptyList()
        val byPackage = LinkedHashMap<String, Int>()
        raw.lineSequence().forEach { line ->
            val text = line.trim()
            if (text.isEmpty()) return@forEach
            val separator = text.lastIndexOf(':')
            if (separator <= 0) return@forEach
            val pkg = text.substring(0, separator).trim()
            val priority = text.substring(separator + 1).trim().toIntOrNull() ?: return@forEach
            if (!isValidPackageName(pkg) || !isValidPriority(priority)) return@forEach
            byPackage[pkg] = priority
        }
        return byPackage.entries
            .map { Rule(it.key, it.value) }
            .sortedWith(compareBy<Rule> { it.priority }.thenBy { it.packageName })
            .take(MAX_RULES)
    }

    fun parseMap(raw: String?): Map<String, Int> = parse(raw).associate { it.packageName to it.priority }

    fun encode(rules: Collection<Rule>): String = rules
        .filter { isValidPackageName(it.packageName) && isValidPriority(it.priority) }
        .distinctBy { it.packageName }
        .sortedWith(compareBy<Rule> { it.priority }.thenBy { it.packageName })
        .take(MAX_RULES)
        .joinToString("\n") { "${it.packageName}:${it.priority}" }

    fun encodeMap(map: Map<String, Int>): String =
        encode(map.map { Rule(it.key, it.value) })

    fun validate(
        rules: Collection<Rule>,
        packageName: String,
        priorityText: String,
        originalPackage: String? = null,
    ): SelectionError? {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return SelectionError.EmptyPackage
        if (!isValidPackageName(pkg)) return SelectionError.InvalidPackage
        val priority = priorityText.trim().toIntOrNull()
        if (priority == null || !isValidPriority(priority)) return SelectionError.InvalidPriority
        val editingPkg = originalPackage?.trim()?.takeIf { it.isNotEmpty() }
        if (rules.any { it.packageName == pkg && it.packageName != editingPkg }) {
            return SelectionError.PackageExists(pkg)
        }
        if (editingPkg == null && rules.size >= MAX_RULES) return SelectionError.TooMany
        return null
    }

    fun isValidEncoded(raw: String): Boolean {
        if (raw.length > MAX_ENCODED_LENGTH) return false
        if (raw.isBlank()) return true
        val packages = HashSet<String>()
        var count = 0
        raw.lineSequence().forEach { line ->
            val text = line.trim()
            if (text.isEmpty()) return@forEach
            val separator = text.lastIndexOf(':')
            if (separator <= 0 || separator == text.lastIndex) return false
            val pkg = text.substring(0, separator).trim()
            val priority = text.substring(separator + 1).trim().toIntOrNull() ?: return false
            if (!isValidPackageName(pkg) || !isValidPriority(priority)) return false
            if (!packages.add(pkg)) return false
            if (++count > MAX_RULES) return false
        }
        return true
    }
}
