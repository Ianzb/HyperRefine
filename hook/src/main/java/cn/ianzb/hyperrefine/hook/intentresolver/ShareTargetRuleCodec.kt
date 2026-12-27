package cn.ianzb.hyperrefine.hook.intentresolver

/**
 * 分享面板目标应用排序规则的纯 Kotlin 编解码与校验。
 *
 * 持久化格式为每行一条 `packageName:index`，index 取值 -1..100：
 * - -1 表示隐藏该应用，可配置多个；
 * - 0..100 表示排序位置，不允许重复。
 */
object ShareTargetRuleCodec {
    const val MAX_RULES = 64
    const val HIDDEN_INDEX = -1
    const val MIN_INDEX = -1
    const val MAX_INDEX = 100
    const val MAX_ENCODED_LENGTH = 4096

    private val PACKAGE_REGEX = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

    data class Rule(val packageName: String, val index: Int)

    sealed class SelectionError {
        data object EmptyPackage : SelectionError()
        data object InvalidPackage : SelectionError()
        data object InvalidIndex : SelectionError()
        data class PackageExists(val packageName: String) : SelectionError()
        data class IndexOccupied(val index: Int, val packageName: String) : SelectionError()
        data object TooMany : SelectionError()
    }

    fun isValidPackageName(packageName: String): Boolean =
        packageName.length <= 255 && PACKAGE_REGEX.matches(packageName)

    fun isValidIndex(index: Int): Boolean = index in MIN_INDEX..MAX_INDEX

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
            val index = text.substring(separator + 1).trim().toIntOrNull() ?: return@forEach
            if (!isValidPackageName(pkg) || !isValidIndex(index)) return@forEach
            byPackage[pkg] = index
        }
        return byPackage.entries
            .map { Rule(it.key, it.value) }
            .sortedWith(compareBy<Rule> { if (it.index == HIDDEN_INDEX) Int.MAX_VALUE else it.index }.thenBy { it.packageName })
            .take(MAX_RULES)
    }

    fun parseMap(raw: String?): Map<String, Int> = parse(raw).associate { it.packageName to it.index }

    fun encode(rules: Collection<Rule>): String = rules
        .filter { isValidPackageName(it.packageName) && isValidIndex(it.index) }
        .distinctBy { it.packageName }
        .sortedWith(compareBy<Rule> { if (it.index == HIDDEN_INDEX) Int.MAX_VALUE else it.index }.thenBy { it.packageName })
        .take(MAX_RULES)
        .joinToString("\n") { "${it.packageName}:${it.index}" }

    fun encodeMap(map: Map<String, Int>): String =
        encode(map.map { Rule(it.key, it.value) })

    /**
     * 校验新增或编辑一条规则。[originalPackage] 为空表示新增；非空表示编辑该应用。
     */
    fun validate(
        rules: Collection<Rule>,
        packageName: String,
        indexText: String,
        originalPackage: String? = null,
    ): SelectionError? {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return SelectionError.EmptyPackage
        if (!isValidPackageName(pkg)) return SelectionError.InvalidPackage
        val index = indexText.trim().toIntOrNull()
        if (index == null || !isValidIndex(index)) return SelectionError.InvalidIndex
        val editingPkg = originalPackage?.trim()?.takeIf { it.isNotEmpty() }
        if (rules.any { it.packageName == pkg && it.packageName != editingPkg }) {
            return SelectionError.PackageExists(pkg)
        }
        if (index != HIDDEN_INDEX) {
            val occupied = rules.firstOrNull { it.index == index && it.packageName != editingPkg }
            if (occupied != null) return SelectionError.IndexOccupied(index, occupied.packageName)
        }
        if (editingPkg == null && rules.size >= MAX_RULES) return SelectionError.TooMany
        return null
    }

    /** 备份导入校验：整段文本必须可无损解析，任一非法行或冲突都拒绝。 */
    fun isValidEncoded(raw: String): Boolean {
        if (raw.length > MAX_ENCODED_LENGTH) return false
        if (raw.isBlank()) return true
        val packages = HashSet<String>()
        val indexes = HashSet<Int>()
        var count = 0
        raw.lineSequence().forEach { line ->
            val text = line.trim()
            if (text.isEmpty()) return@forEach
            val separator = text.lastIndexOf(':')
            if (separator <= 0 || separator == text.lastIndex) return false
            val pkg = text.substring(0, separator).trim()
            val index = text.substring(separator + 1).trim().toIntOrNull() ?: return false
            if (!isValidPackageName(pkg) || !isValidIndex(index)) return false
            if (!packages.add(pkg)) return false
            if (index != HIDDEN_INDEX && !indexes.add(index)) return false
            if (++count > MAX_RULES) return false
        }
        return true
    }
}
