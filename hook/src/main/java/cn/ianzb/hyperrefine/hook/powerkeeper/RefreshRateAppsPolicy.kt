package cn.ianzb.hyperrefine.hook.powerkeeper

/**
 * 自定义高刷新率应用的纯 JVM 策略：包名列表解析与目标刷新率计算。
 */
object RefreshRateAppsPolicy {

    const val MIN_FPS = 30
    const val MAX_FPS = 240

    private const val MAX_PACKAGE_LENGTH = 255
    private val SEPARATORS = Regex("[\\s,，;；]+")
    private val PACKAGE_NAME = Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")

    /**
     * 解析以换行、逗号、分号或空白分隔的包名列表，忽略无效项并保持去重顺序。
     */
    fun parsePackages(raw: String?): Set<String> {
        if (raw.isNullOrBlank()) return emptySet()
        val result = LinkedHashSet<String>()
        raw.split(SEPARATORS).forEach { token ->
            val pkg = token.trim()
            if (pkg.length <= MAX_PACKAGE_LENGTH && PACKAGE_NAME.matches(pkg)) {
                result.add(pkg)
            }
        }
        return result
    }

    /**
     * 计算需要提升到的刷新率；不放大到超过用户选择的上限与设备支持上限，无需变化时返回 null。
     */
    fun resolveTargetFps(currentFps: Int, maxSupportedFps: Int, userMaxFps: Int): Int? {
        if (currentFps !in 1..MAX_FPS) return null
        if (maxSupportedFps !in MIN_FPS..MAX_FPS) return null
        if (userMaxFps !in MIN_FPS..MAX_FPS) return null
        val cap = minOf(maxSupportedFps, userMaxFps)
        return cap.takeIf { it > currentFps }
    }
}
