package cn.ianzb.hyperrefine.ui.screen.features

/**
 * 首页平铺入口是否显示：默认全部显示（未安装灰显提示），开启「隐藏未安装应用」后仅隐藏
 * 安装检测完成且门控不可进入的条目；纯系统 / 跨进程可进入条目（entryAvailable = true）不隐藏。
 */
internal fun shouldShowHomeEntry(
    entryAvailable: Boolean,
    loading: Boolean,
    hideUninstalled: Boolean,
): Boolean = !(hideUninstalled && !loading && !entryAvailable)

/**
 * 首页入口摘要文案：异常状态优先于自定义副标题；正常状态有自定义副标题时显示副标题，
 * 否则显示「已安装 · N 项功能」（无功能计数时只显示状态）。
 */
internal fun resolveHomeEntrySummary(
    loading: Boolean,
    hostInstalled: Boolean,
    entryAvailable: Boolean,
    scopeMissing: Boolean,
    featureCount: Int,
    summaryText: String?,
    checkingText: String,
    installedText: String,
    partialText: String,
    notInstalledText: String,
    scopeMissingText: String,
    featureCountText: String,
): String {
    if (loading) return checkingText
    val countSuffix = if (featureCount > 0) featureCountText else null
    fun withCount(status: String) = listOfNotNull(status, countSuffix).joinToString(" · ")
    return when {
        !entryAvailable -> withCount(notInstalledText)
        !hostInstalled -> withCount(partialText)
        scopeMissing -> scopeMissingText
        summaryText != null -> summaryText
        else -> withCount(installedText)
    }
}
