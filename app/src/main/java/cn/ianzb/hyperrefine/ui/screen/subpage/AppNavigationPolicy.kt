package cn.ianzb.hyperrefine.ui.screen.subpage

import cn.ianzb.hyperrefine.ui.component.pref.normalizeSearchTarget
import top.yukonga.miuix.kmp.nav.core.NavBackStack
import top.yukonga.miuix.kmp.nav.core.NavKey

/**
 * 导航栈内二级页面的身份键：由页面 id 与业务参数（如图标 id）决定，不含搜索定位目标。
 * 定位目标变化时复用同一页面实例并原地更新路由，避免触发替换转场或丢失页面滚动状态。
 */
internal data class AppSubPageEntryKey(val pageId: String, val argument: String?)

internal fun AppPageRoute.SubPage.entryKey(): AppSubPageEntryKey =
    AppSubPageEntryKey(page.id, argument)

internal fun AppPageRoute.SubPage.normalized(): AppPageRoute.SubPage {
    val target = normalizeSearchTarget(searchTarget)
    return if (target == searchTarget) this else copy(searchTarget = target)
}

internal fun List<NavKey>.subPagesOfStack(): List<AppPageRoute.SubPage> =
    filterIsInstance<AppPageRoute.SubPage>()

/** 搜索定位目标只对当次落地页面生效；离开或复用一个页面时清除残留目标，避免返回重放定位与闪烁。 */
private fun List<AppPageRoute.SubPage>.clearSearchTargets(): List<AppPageRoute.SubPage> =
    if (none { it.searchTarget != null }) {
        this
    } else {
        map { if (it.searchTarget == null) it else it.copy(searchTarget = null) }
    }

/**
 * 二级页面入栈策略，只作用于 Main 根之上的二级页面序列：
 * - 普通、跨分类、相关设置、依赖与搜索跳转均直接压入实际目标，不按目录 parent 重建或裁剪历史；
 * - 重复点击栈顶同一身份页面（未带新 searchTarget）不重复入栈、不修改原定位；
 * - 栈顶同一身份页面携带新的非空 searchTarget 时原地更新栈顶路由，不新增层；
 * - 目标身份已存在于栈内非栈顶位置时，弹出其上方的页面复用原实例；显式给出不同非空
 *   searchTarget 时原地更新该实例的定位目标，否则清除旧目标，避免返回后重放定位与闪烁；
 * - 压入新页面时清除下方页面的 searchTarget（定位目标只消费一次）；
 * - 结果与入参的 entryKey 序列共享前缀，保证 NavDisplay 只做 Push / Pop / MultiPop / None。
 */
internal fun pushAppSubPage(
    current: List<AppPageRoute.SubPage>,
    route: AppPageRoute.SubPage,
): List<AppPageRoute.SubPage> {
    val target = route.normalized()
    if (!AppSubPage.isKnown(target.page.id)) return current
    val top = current.lastOrNull()
    if (top != null && top.entryKey() == target.entryKey()) {
        val newTarget = target.searchTarget
        return if (newTarget == null || newTarget == top.searchTarget) {
            current
        } else {
            current.dropLast(1) + target
        }
    }
    val existingIndex = current.indexOfLast { it.entryKey() == target.entryKey() }
    if (existingIndex >= 0) {
        val base = current.take(existingIndex + 1).clearSearchTargets()
        val existingTop = base.last()
        val newTarget = target.searchTarget
        return if (newTarget != null && newTarget != existingTop.searchTarget) {
            base.dropLast(1) + existingTop.copy(searchTarget = newTarget)
        } else {
            base
        }
    }
    return current.clearSearchTargets() + target
}

internal fun popAppSubPage(current: List<AppPageRoute.SubPage>): List<AppPageRoute.SubPage> =
    if (current.isEmpty()) current else current.dropLast(1).clearSearchTargets()

/**
 * 状态恢复时的规范化历史：过滤未知页面并折叠重复/循环条目，确保 entryKey 互不重复。
 */
internal fun canonicalAppSubPageHistory(
    entries: List<AppPageRoute.SubPage>,
): List<AppPageRoute.SubPage> =
    entries.fold(emptyList()) { acc, entry -> pushAppSubPage(acc, entry) }

/**
 * 将目标二级页面序列应用到完整 NavBackStack（栈底固定为 [AppPageRoute.Main]）：
 * 先原地写入重叠槽位的 route 变化（entryKey 不变，仅 searchTarget 等参数原地刷新），再裁剪尾部，
 * 最后追加尾部；由 [pushAppSubPage] / [popAppSubPage] 产生的 target 保证 contentKey 列表始终前缀相关。
 */
internal fun applyAppSubPages(
    stack: NavBackStack,
    target: List<AppPageRoute.SubPage>,
) {
    val currentSubs = stack.subPagesOfStack()
    val currentSize = currentSubs.size
    val targetSize = target.size
    val overlap = minOf(currentSize, targetSize)

    for (i in 0 until overlap) {
        if (currentSubs[i] != target[i]) {
            stack[i + 1] = target[i]
        }
    }
    while (stack.size - 1 > targetSize) {
        stack.removeAt(stack.lastIndex)
    }
    for (i in overlap until targetSize) {
        stack.add(target[i])
    }
}

internal fun applyAppSubPagePush(stack: NavBackStack, route: AppPageRoute.SubPage) {
    applyAppSubPages(stack, pushAppSubPage(stack.subPagesOfStack(), route))
}

internal fun applyAppSubPagePop(stack: NavBackStack) {
    applyAppSubPages(stack, popAppSubPage(stack.subPagesOfStack()))
}
