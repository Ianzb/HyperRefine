package cn.ianzb.hyperrefine.ui.component.pref

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.ui.component.search.AppSearchJump
import cn.ianzb.hyperrefine.ui.util.LocalPreferenceBackdrop
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 分区卡片列表（二级页面与自定义页面复用）。
 *
 * 以 `LazyColumn` 渲染 [sections]（每个分区一张 [HookSectionCard] + 若干 [HookOptionView]），
 * 并接入与 [HookOptionsPage] 相同的搜索定位与灰色闪烁规则：
 *
 * - **二级页面搜索交接**：搜索命中二级页面内配置项时，父页面在打开本页前把目标键交给
 *   [AppSearchJump]；本列表在进入后消费该请求，等页面转场落位（500 ms）再滚动定位并闪烁目标卡片。
 * - **页面内待定位键**：也可通过 [externalSearchKey] 直接传入配置键（与 [HookOptionsPage] 语义一致）。
 *
 * 列表需由调用方接上 `pageScrollModifiers`（二级页面模板见 docs/API.md 6.1）；
 * [scrollBehavior] 传入 `LocalSubPageScrollBehavior.current` 后，搜索定位会像主页面一样
 * 按最终滚动位置同步顶栏收起 / 展开状态。
 *
 * @param sections 分区列表（按顺序渲染，列表项键按顺序唯一生成，允许不同分区的 `titleRes` 相同）。
 * @param listState 列表滚动状态。
 * @param modifier 作用在 `LazyColumn` 上的修饰符（含 `fillMaxSize` / `pageScrollModifiers` 等）。
 * @param contentPadding 列表内边距（使用 `SubPageScaffold` 提供的 `contentPadding`）。
 * @param scrollBehavior 顶栏滚动行为；为 null 时不同步顶栏。
 * @param onArrowClick 箭头卡片点击回调。
 * @param externalSearchKey 页面自身传入的待定位配置键；为 null 表示没有待处理项。
 * @param onExternalSearchHandled [externalSearchKey] 接管完毕后的回调。
 */
@Composable
fun HookSectionList(
    sections: List<HookSection>,
    listState: LazyListState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    scrollBehavior: ScrollBehavior? = null,
    onArrowClick: (OptionSpec) -> Unit = {},
    externalSearchKey: String? = null,
    onExternalSearchHandled: () -> Unit = {},
) {
    val jumpState = remember { SearchJumpState() }
    val saturatePx = rememberSearchJumpSaturatePx()
    val searchTargets = remember(sections) { buildSearchTargets(sections, emptyList()) }

    // 页面自身传入的待定位键：立即回调父级清空状态，再转为页内定位请求。
    LaunchedEffect(externalSearchKey) {
        val key = externalSearchKey ?: return@LaunchedEffect
        onExternalSearchHandled()
        val target = searchTargets[key] as? SearchTarget.Section ?: return@LaunchedEffect
        jumpState.start(target)
    }

    // 消费搜索命中二级页面时交接过来的目标键；进入本页后只消费一次。
    val pendingJump = AppSearchJump.pending
    LaunchedEffect(pendingJump) {
        val pending = pendingJump ?: return@LaunchedEffect
        AppSearchJump.consume(pending)
        val target = searchTargets[pending.specKey] as? SearchTarget.Section ?: return@LaunchedEffect
        jumpState.start(target)
    }

    LaunchedEffect(jumpState.request) {
        val target = jumpState.request?.target ?: return@LaunchedEffect
        jumpState.executeJump(
            target = target,
            sections = sections,
            listState = listState,
            scrollBehavior = scrollBehavior,
            leadingItemCount = 0,
            saturatePx = saturatePx,
            waitMs = SEARCH_JUMP_SUBPAGE_ENTER_WAIT_MS,
        )
    }

    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = contentPadding,
    ) {
        sections.forEachIndexed { index, section ->
            item(key = index) {
                HookSectionCard(
                    section = section,
                    modifier = jumpState.sectionModifier(section),
                ) {
                    section.specs.forEach { spec ->
                        HookOptionView(
                            spec = spec,
                            modifier = jumpState.cardModifier(
                                section = section,
                                specKey = spec.key,
                                highlightColor = MiuixTheme.colorScheme.onSurface,
                            ),
                            onArrowClick = { onArrowClick(spec) },
                            backdrop = LocalPreferenceBackdrop.current,
                        )
                    }
                }
            }
        }
    }
}
