package cn.ianzb.hyperrefine.ui.component.pref

import android.content.Intent
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import cn.ianzb.hyperrefine.prefs.OptionSpec
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal const val SEARCH_TARGET_EXTRA = "cn.ianzb.hyperrefine.search_target"
internal val LocalSearchTarget = staticCompositionLocalOf<String?> { null }

/** 等待列表首次测量的上限（毫秒）：超时视为空列表，清理本次定位请求。 */
private const val SEARCH_LANDING_MEASURE_TIMEOUT_MS = 1_000L

/**
 * 搜索结果命中页面入口 / 系统应用行时的约定定位键：打开目标二级页面后，
 * 由页面把目标解析为该页首张功能卡片（没有任何配置卡片时为首个分区卡片），
 * 与命中具体功能配置项一样执行滚动定位与灰色闪烁。
 *
 * 不含路由分隔符 `|`，可直接随搜索目标经路由 / Intent 传递；普通导航仍传 `null`，
 * 不触发任何定位与高亮。
 */
internal const val SEARCH_TARGET_FIRST_CARD = "__hyperrefine_first_card__"

internal fun normalizeSearchTarget(target: String?): String? =
    target?.trim()?.takeIf { it.isNotEmpty() }

/**
 * 把传入的搜索目标解析为本页的定位目标：
 * - [SEARCH_TARGET_FIRST_CARD]：优先取本页搜索目标表中的第一张功能卡片；本页没有任何配置项时
 *   退化到首个分区 + [SEARCH_TARGET_FIRST_CARD] 卡片键（由该页把约定键挂到首个卡片上）；
 * - 其他非空键：按 [buildSearchTargets] 映射到所属卡片（含 `masterKey` 别名与 `MULTI_SELECT` 子项）；
 * - null / 空白或本页不存在该键：返回 null，不触发定位。
 */
internal fun resolveSearchLandingTarget(
    rawKey: String?,
    searchTargets: Map<String, SearchTarget>,
    sections: List<HookSection>,
): SearchTarget.Section? {
    val key = normalizeSearchTarget(rawKey) ?: return null
    if (key == SEARCH_TARGET_FIRST_CARD) {
        return searchTargets.values.firstNotNullOfOrNull { it as? SearchTarget.Section }
            ?: sections.firstOrNull()?.let { SearchTarget.Section(it, SEARCH_TARGET_FIRST_CARD) }
    }
    return searchTargets[key] as? SearchTarget.Section
}

internal fun Intent.withSearchTarget(key: String?): Intent {
    val target = normalizeSearchTarget(key) ?: return this
    return putExtra(SEARCH_TARGET_EXTRA, target)
}

/**
 * 带搜索落地定位能力的 `LazyColumn`（目录页 / 二级页面使用）。
 *
 * 与 [HookOptionsPage]、[HookSectionList] 共用 [SearchJumpState] 的同一套规则：
 * 等页面进入转场落位（默认 [SEARCH_JUMP_SUBPAGE_ENTER_WAIT_MS]）→ 分区锚点滚动 → 目标卡片完整可见
 * → 顶栏同步 → 仅目标卡片灰色双脉冲闪烁。目标键由路由通过 [LocalSearchTarget] 传入，只消费一次；
 * 命中 `masterKey` 或 `MULTI_SELECT` 子项时归属并高亮其所在的那张配置项卡片；命中
 * [SEARCH_TARGET_FIRST_CARD] 时解析为本页首张功能卡片（页面入口 / 系统应用行的搜索结果）。
 *
 * 与模板标准分区的差异：目录页列表在分区之间还可能穿插页头、说明等自定义条目（以及同一分区被
 * 拆成多行渲染的规则列表），因此分区项下标由 [searchSectionItem] 在构建列表时记录，而不是按
 * `sections` 顺序直接相加；具体流程完全复用 [SearchJumpState.executeJumpAt]。
 *
 * @param sections 本页渲染的分区列表，用于建立配置键 → 分区 / 目标卡片的映射。
 * @param waitMs 开始滚动高亮前的等待时长，默认按二级页面进入转场取值。
 */
@Composable
internal fun SearchLandingLazyColumn(
    sections: List<HookSection>,
    state: LazyListState,
    scrollBehavior: ScrollBehavior?,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    userScrollEnabled: Boolean = true,
    waitMs: Long = SEARCH_JUMP_SUBPAGE_ENTER_WAIT_MS,
    content: SearchLandingScope.() -> Unit,
) {
    val key = normalizeSearchTarget(LocalSearchTarget.current)
    val landing = remember(sections) { SectionLanding() }
    val jumpState = remember { SearchJumpState() }
    val saturatePx = rememberSearchJumpSaturatePx()
    val searchTargets = remember(sections) { buildSearchTargets(sections, emptyList()) }
    val target = remember(searchTargets, key, sections) {
        resolveSearchLandingTarget(key, searchTargets, sections)
    }
    // 每次携带搜索目标打开页面（包括返回后再次打开同一页面）只发起一次定位与闪烁：
    // 不使用 rememberSaveable 恢复已处理标记，避免复用条目状态时跳过本次定位。
    var started by remember(key) { mutableStateOf(false) }

    // 进入页面立即发起定位请求（与页面转场等待在请求协程中统一处理，不等待首次测量）；
    // 列表项下标由 LazyColumn DSL 构建时登记，由下面的请求协程等待首次测量后读取。
    LaunchedEffect(key, target) {
        if (key == null || started) return@LaunchedEffect
        val sectionTarget = target ?: return@LaunchedEffect
        started = true
        jumpState.start(sectionTarget)
    }

    LaunchedEffect(jumpState.request) {
        val request = jumpState.request ?: return@LaunchedEffect
        val sectionTarget = request.target
        // 等列表首次测量；DSL 在测量前同步执行并登记分区下标。列表始终为空时超时清理请求，避免协程与状态滞留。
        val measured = withTimeoutOrNull(SEARCH_LANDING_MEASURE_TIMEOUT_MS) {
            snapshotFlow { state.layoutInfo.totalItemsCount }.first { it > 0 }
            true
        }
        if (measured == null) {
            jumpState.clear(request)
            return@LaunchedEffect
        }
        var itemIndex = landing.sectionIndices[sectionTarget.section]
        var frames = 0
        while (itemIndex == null && frames < 10) {
            withFrameNanos { }
            itemIndex = landing.sectionIndices[sectionTarget.section]
            frames++
        }
        val count = state.layoutInfo.totalItemsCount
        if (itemIndex == null || itemIndex !in 0 until count) {
            jumpState.clear(request)
            return@LaunchedEffect
        }
        jumpState.executeJumpAt(
            request = request,
            target = sectionTarget,
            sectionItemIndex = itemIndex,
            listState = state,
            scrollBehavior = scrollBehavior,
            saturatePx = saturatePx,
            waitMs = waitMs,
        )
    }

    LazyColumn(
        state = state,
        modifier = modifier,
        contentPadding = contentPadding,
        userScrollEnabled = userScrollEnabled,
    ) {
        landing.sectionIndices.clear()
        val scope = SearchLandingScope(this, landing, jumpState)
        scope.content()
    }
}

/**
 * 列表构建作用域：在 `LazyColumn` 的 DSL 中精确记录每个分区首次出现时的列表项下标，
 * 并让 [searchSectionItem] 的内容拿到该分区内目标卡片的定位 / 高亮修饰符作用域。
 */
internal class SearchLandingScope internal constructor(
    private val delegate: LazyListScope,
    private val landing: SectionLanding,
    private val jumpState: SearchJumpState,
) : LazyListScope by delegate {
    private var nextIndex = 0

    /**
     * 添加一个分区项，并把 [SearchJumpCardScope] 传给内容。
     *
     * 同一分区被拆成多个列表项时（例如规则列表：首项是分区卡片与添加入口，后续每行一张规则卡片），
     * 只有首次出现的那一项承载分区锚点；目标卡片修饰符按配置键匹配，仍只落在配置项自身的那一行。
     */
    fun searchSectionItem(
        section: HookSection,
        content: @Composable LazyItemScope.(SearchJumpCardScope) -> Unit,
    ) {
        val itemIndex = nextIndex
        val first = !landing.sectionIndices.containsKey(section)
        if (first) landing.sectionIndices[section] = itemIndex
        item(null, null) {
            val owner = this@SearchLandingScope
            val scope = SearchJumpCardScope(
                section = section,
                sectionModifier = if (first) owner.jumpState.sectionModifier(section) else Modifier,
                jumpState = owner.jumpState,
                highlightColor = MiuixTheme.colorScheme.onSurface,
            )
            content(scope)
        }
    }

    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        nextIndex++
        delegate.item(key, contentType, content)
    }

    override fun items(
        count: Int,
        key: ((index: Int) -> Any)?,
        contentType: (index: Int) -> Any?,
        itemContent: @Composable LazyItemScope.(index: Int) -> Unit,
    ) {
        nextIndex += count
        delegate.items(count, key, contentType, itemContent)
    }
}

/** 分区项内的搜索定位 / 高亮作用域：只针对当前分区与命中的配置项卡片返回修饰符。 */
internal class SearchJumpCardScope internal constructor(
    val section: HookSection,
    val sectionModifier: Modifier,
    private val jumpState: SearchJumpState,
    private val highlightColor: Color,
) {
    fun cardModifier(spec: OptionSpec): Modifier = cardModifier(spec.key)

    fun cardModifier(specKey: String): Modifier =
        jumpState.cardModifier(
            section = section,
            specKey = specKey,
            highlightColor = highlightColor,
        )
}

internal class SectionLanding {
    val sectionIndices = mutableMapOf<HookSection, Int>()
}
