package cn.ianzb.hyperrefine.prefs

internal data class DependencyRequirement(
    val dependencyKey: String,
    val dependsOnValue: Boolean = true,
    val dependsOnValues: Set<String> = emptySet(),
)

/**
 * 沿依赖链找到第一个未满足的前置条件；全部满足、键缺失或检测到环时返回 null。
 */
internal fun evaluateDependencyIssue(
    spec: OptionSpec,
    findSpec: (String) -> OptionSpec?,
    readBool: (String, Boolean) -> Boolean,
    readString: (String, String) -> String,
): DependencyRequirement? {
    var current = spec
    val visited = HashSet<String>()
    while (true) {
        val dependencyKey = current.dependsOn ?: return null
        if (!visited.add(dependencyKey)) return null
        val dependencySpec = findSpec(dependencyKey) ?: return null
        if (current.dependsOnValues.isNotEmpty()) {
            val value = readString(dependencyKey, dependencySpec.defaultString)
            if (value !in current.dependsOnValues) {
                return DependencyRequirement(dependencyKey, dependsOnValues = current.dependsOnValues)
            }
        } else {
            val dependencyValue = readBool(dependencyKey, dependencySpec.defaultBoolean)
            if (current.dependsOnValue != dependencyValue) {
                return DependencyRequirement(dependencyKey, dependsOnValue = current.dependsOnValue)
            }
        }
        current = dependencySpec
    }
}
