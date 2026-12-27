package cn.ianzb.hyperrefine.ui.component.pref

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.prefs.ConfigState
import cn.ianzb.hyperrefine.prefs.OptionRegistry
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType
import cn.ianzb.hyperrefine.ui.component.AppLazyPage
import cn.ianzb.hyperrefine.ui.component.AppSectionCard
import cn.ianzb.hyperrefine.ui.component.AppTopAppBarIconAction
import cn.ianzb.hyperrefine.ui.component.search.APP_SEARCH_OVERLAY_TRANSITION_MS
import cn.ianzb.hyperrefine.ui.component.search.AppSearchIndex
import cn.ianzb.hyperrefine.ui.component.search.AppSearchJump
import cn.ianzb.hyperrefine.ui.util.LocalPreferenceBackdrop
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 一个组件分区。
 *
 * @param titleRes 分区标题（中文描述）字符串资源；传 `0` 表示该分区不显示小标题
 *   （用于「一级就是一张扁平卡片列表」的页面，避免再套一层无意义的小标题）。
 * @param specs 分区内包含的配置项，按顺序渲染。
 * @param titleEn 英文组件名，非空时以「中文（English）」拼接。**仅用于模板示例展示 API 英文名**；
 *   实际功能页应省略该参数，保持单语言小标题。
 * @param isRelatedJump 关联跳转分区标记：分区内的箭头入口显示关联图标而非普通 Chevron，
 *   由声明方显式指定，与分区标题文案无关。
 */
data class HookSection(
    val titleRes: Int = 0,
    val specs: List<OptionSpec>,
    val titleEn: String = "",
    val isRelatedJump: Boolean = false,
)

/**
 * 子页面搜索入口：把子页面内的配置项并入父页面搜索（支持多级嵌套）。
 *
 * 子页面自身不必再放搜索栏，其功能统一由最上层页面的搜索栏检索；命中后调用对应层级的
 * [onOpen] 直接打开目标页面，并通过 [AppSearchJump] 把命中的配置键交接给目标页面定位。
 * 嵌套时搜索结果摘要以「父 / 子」路径展示。
 *
 * @param titleRes 子页面标题，作为搜索结果摘要（多级路径）的一部分。
 * @param specs 该层子页面直接包含的配置项（通常已在 App 启动时注册到 [OptionRegistry]，此处用于建立搜索映射）。
 * @param onOpen 点击搜索结果时打开该子页面。
 * @param subPages 更深一层的子页面，递归并入搜索。
 */
data class HookSubPage(
    val titleRes: Int,
    val specs: List<OptionSpec>,
    val onOpen: () -> Unit,
    val subPages: List<HookSubPage> = emptyList(),
)

/**
 * 分区标题：`titleRes` 为 `0` 时返回空串（该分区不显示小标题）；
 * `titleEn` 非空时拼接为 `中文（English）`（仅示例 / API 展示用）。
 */
@Composable
fun hookSectionTitle(section: HookSection): String = when {
    section.titleRes != 0 -> buildString {
        append(stringResource(section.titleRes))
        if (section.titleEn.isNotBlank()) {
            append("（").append(section.titleEn).append("）")
        }
    }
    else -> section.titleEn
}

/**
 * 通用组件页面：顶栏 + 分区列表。
 *
 * - 自动注册分区内全部 [OptionSpec] 到 [OptionRegistry]，标题 / 摘要接入全局搜索
 *   （搜索界面见 [cn.ianzb.hyperrefine.ui.component.search.AppSearchOverlay]，
 *   入口在底部玻璃底栏与各主页面顶栏，写法与 miuix 示例 GlassPage 一致）。
 * - 页面不内联搜索栏：全局搜索命中本页的配置项后，通过 [externalSearchKey] 定位到对应
 *   配置项卡片（单卡片灰色双脉冲高亮），子页面内的功能则直接打开对应子页面并交接定位键。
 * - 通过 [subPages] 可把子页面内的功能并入搜索（支持多级 [HookSubPage.subPages] 递归）。
 * - 背景模糊等模块配置由 [isBlurEnabled] 控制。
 *
 * @param title 页面标题。
 * @param sections 组件分区列表。
 * @param subPages 子页面入口：把子页面（及其嵌套子页面）内的配置项并入搜索（不渲染在本页）。
 * @param isBlurEnabled 是否启用背景模糊。
 * @param extraBottomPadding 额外底部内边距（用于底部导航栏遮挡）。
 * @param topContent 页面顶部提示区（显示在列表上方）；为空则不显示。
 * @param onArrowClick 箭头卡片点击回调，参数为被点击的 [OptionSpec]。
 * @param onBack 非空时在顶栏左侧显示返回按钮；根页面（如功能页）保持为空。
 * @param userScrollEnabled 是否允许外层列表滚动；拖拽排序等自定义手势可临时关闭。
 * @param showSearch 是否显示页面搜索栏；状态栏图标等自定义拖拽页面可关闭。
 * @param customActionPackages 额外注入重启应用的包名（供二次开发直接暴露自定义应用）。
 * @param topBarActions 顶栏右侧扩展槽（显示在自动生成的「重启应用」按钮之前），为空则不显示。
 * @param externalSearchKey 由全局搜索（底栏 / 顶栏搜索入口）命中的配置键：本页据此定位到对应
 *   配置项卡片或直接打开对应子页面；为 null 表示没有待处理项。
 * @param onExternalSearchHandled [externalSearchKey] 处理完毕后的回调（父级据此清空状态）。
 * @param registerSearchLabels 是否用本页分区覆盖写入全局搜索摘要；由统一目录登记时传 `false`。
 */
@Composable
fun HookOptionsPage(
    title: String,
    sections: List<HookSection>,
    subPages: List<HookSubPage> = emptyList(),
    isBlurEnabled: Boolean = true,
    extraBottomPadding: Dp = 0.dp,
    topContent: (@Composable () -> Unit)? = null,
    onArrowClick: (OptionSpec) -> Unit = {},
    onBack: (() -> Unit)? = null,
    userScrollEnabled: Boolean = true,
    showSearch: Boolean = true,
    customActionPackages: List<String> = emptyList(),
    topBarActions: (@Composable () -> Unit)? = null,
    externalSearchKey: String? = null,
    onExternalSearchHandled: () -> Unit = {},
    onSearchEntryClick: ((OptionSpec) -> Unit)? = null,
    registerSearchLabels: Boolean = true,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()
    var showQuickActions by remember { mutableStateOf(false) }
    val searchJumpState = remember { SearchJumpState() }
    val saturatePx = rememberSearchJumpSaturatePx()

    // 递归展开子页面（记录标题路径），供搜索 / 包名汇总 / 注册使用。
    val flatSubPages = remember(subPages) { flattenSubPages(subPages) }

    // 汇总「包名列表」选项中的包名，并叠加二次开发注入的自定义包名。
    val allSpecs = sections.flatMap { it.specs } + flatSubPages.flatMap { it.first.specs }
    val configActionPackages = allSpecs
        .filter { it.type == OptionType.PACKAGE_LIST }
        .flatMap { parsePackageList(ConfigState.string(it.key, it.defaultString)) }
    val quickActionPackages = remember(configActionPackages, customActionPackages) {
        (configActionPackages + customActionPackages).distinct()
    }

    // 配置键 → 搜索目标（本页分区内卡片 / 子页面路径），直接命中优先、masterKey 别名次之。
    val searchTargets = remember(sections, flatSubPages) {
        buildSearchTargets(sections, flatSubPages)
    }

    LaunchedEffect(sections, flatSubPages) {
        OptionRegistry.registerAll(allSpecs)
    }

    // 搜索结果摘要：把「配置键 → 分区小标题 / 子页面路径」登记给全局搜索界面。
    LaunchedEffect(searchTargets, showSearch, registerSearchLabels) {
        if (!showSearch || !registerSearchLabels) return@LaunchedEffect
        val labels = buildMap<String, List<Int>> {
            searchTargets.forEach { (key, target) ->
                put(
                    key,
                    when (target) {
                        is SearchTarget.Section ->
                            listOfNotNull(target.section.titleRes.takeIf { it != 0 })
                        is SearchTarget.SubPage -> target.path
                    },
                )
            }
        }
        val subPageKeys = searchTargets.filterValues { it is SearchTarget.SubPage }.keys
        AppSearchIndex.putAll(labels, subPageKeys)
    }

    // 全局搜索命中后：本页分区目标转为页内定位请求，子页面目标交接配置键后直接打开子页面。
    LaunchedEffect(externalSearchKey) {
        val key = externalSearchKey ?: return@LaunchedEffect
        onExternalSearchHandled()
        AppSearchJump.clear()
        when (val target = searchTargets[key]) {
            is SearchTarget.Section -> {
                val entry = target.section.specs.firstOrNull { it.key == target.specKey }
                if (onSearchEntryClick != null && target.section.titleRes == 0 && entry?.type == OptionType.ARROW) {
                    onSearchEntryClick(entry)
                    return@LaunchedEffect
                }
                searchJumpState.start(target)
            }
            is SearchTarget.SubPage -> {
                AppSearchJump.request(target.specKey)
                target.subPage.onOpen()
            }
            null -> Unit
        }
    }

    LaunchedEffect(searchJumpState.request) {
        val target = searchJumpState.request?.target ?: return@LaunchedEffect
        searchJumpState.executeJump(
            target = target,
            sections = sections,
            listState = listState,
            scrollBehavior = scrollBehavior,
            leadingItemCount = if (topContent != null) 1 else 0,
            saturatePx = saturatePx,
            // 等搜索浮层收起后再滚动定位，避免浮层淡出与页面滚动、高亮脉冲同时播放。
            waitMs = APP_SEARCH_OVERLAY_TRANSITION_MS,
        )
    }

    AppLazyPage(
        title = title,
        isBlurEnabled = isBlurEnabled,
        extraBottomPadding = extraBottomPadding,
        listState = listState,
        scrollBehavior = scrollBehavior,
        // 本页是唯一可搜索的页面：顶栏搜索入口只在这里出现（底栏入口同样只在功能页）。
        topBarSearchAction = showSearch,
        onBack = onBack,
        userScrollEnabled = userScrollEnabled,
        topBarActions = {
            topBarActions?.invoke()
            if (quickActionPackages.isNotEmpty()) {
                AppTopAppBarIconAction(onClick = { showQuickActions = true }) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Refresh.toImageVector(),
                        modifier = Modifier.size(28.dp),
                        contentDescription = stringResource(R.string.quick_action_title),
                        tint = MiuixTheme.colorScheme.onSurface,
                    )
                }
                if (showQuickActions) {
                    QuickActionDialog(
                        packages = quickActionPackages,
                        onDismiss = { showQuickActions = false },
                    )
                }
            }
        },
    ) {
        // 页面搜索入口统一放在容器层（底栏 / 顶栏，见 AppSearchOverlay），列表不内联搜索栏，
        // 内容始终完整渲染，命中结果时由上面的请求驱动定位与高亮。
        if (topContent != null) {
            item(key = "top_content") { topContent() }
        }

        sections.forEach { section ->
            item(key = if (section.titleRes != 0) section.titleRes else section.specs.firstOrNull()?.key) {
                HookSectionCard(
                    section = section,
                    modifier = searchJumpState.sectionModifier(section),
                ) {
                    section.specs.forEach { spec ->
                        HookOptionView(
                            spec = spec,
                            modifier = searchJumpState.cardModifier(
                                section = section,
                                specKey = spec.key,
                                highlightColor = MiuixTheme.colorScheme.onSurface,
                            ),
                            onArrowClick = { onArrowClick(spec) },
                            backdrop = LocalPreferenceBackdrop.current,
                            isRelatedJump = section.isRelatedJump,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 组件分区卡片：`SmallTitle`（`中文（English）`）+ 卡片容器。
 *
 * 卡片容器只负责分区外观；搜索定位高亮由 [SearchJumpState.cardModifier] 挂在命中的配置项
 * 卡片上（只高亮单张卡片，不整组闪烁）。
 */
@Composable
fun HookSectionCard(
    section: HookSection,
    modifier: Modifier = Modifier,
    topSpace: Dp = 0.dp,
    content: @Composable () -> Unit,
) {
    AppSectionCard(
        title = hookSectionTitle(section),
        modifier = modifier,
        topSpace = topSpace,
    ) {
        content()
    }
}
