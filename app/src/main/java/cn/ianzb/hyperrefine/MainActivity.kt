package cn.ianzb.hyperrefine

import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import cn.ianzb.hyperrefine.ui.component.AppPageContentWindowInsets
import cn.ianzb.hyperrefine.ui.component.LocalAppTopBarCompact
import cn.ianzb.hyperrefine.ui.component.LocalAppTopBarCenterObstructionStart
import cn.ianzb.hyperrefine.ui.component.LocalAppTopBarTitleAlpha
import cn.ianzb.hyperrefine.ui.component.UpdateDialog
import cn.ianzb.hyperrefine.ui.component.appPageHorizontalInsets
import cn.ianzb.hyperrefine.ui.component.liquid.IosLiquidGlassNavigationBar
import cn.ianzb.hyperrefine.ui.component.pref.normalizeSearchTarget
import cn.ianzb.hyperrefine.ui.component.search.AppSearchOverlay
import cn.ianzb.hyperrefine.ui.component.search.AppSearchResults
import cn.ianzb.hyperrefine.ui.component.search.LocalAppSearchState
import cn.ianzb.hyperrefine.ui.component.search.rememberAppSearchState
import cn.ianzb.hyperrefine.ui.screen.about.AboutPageContent
import cn.ianzb.hyperrefine.ui.screen.features.FeaturesPageView
import cn.ianzb.hyperrefine.ui.screen.home.HomePageView
import cn.ianzb.hyperrefine.ui.screen.settings.SettingsPageView
import cn.ianzb.hyperrefine.ui.screen.subpage.AppPageRoute
import cn.ianzb.hyperrefine.ui.screen.subpage.AppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.AppSubPageContent
import cn.ianzb.hyperrefine.ui.screen.subpage.LocalOpenAppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.OpenAppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.applyAppSubPagePop
import cn.ianzb.hyperrefine.ui.screen.subpage.applyAppSubPagePush
import cn.ianzb.hyperrefine.ui.screen.subpage.applyAppSubPages
import cn.ianzb.hyperrefine.ui.screen.subpage.entryKey
import cn.ianzb.hyperrefine.ui.screen.subpage.rememberAppPageBackStack
import cn.ianzb.hyperrefine.ui.screen.subpage.rememberOpenAppSubPage
import cn.ianzb.hyperrefine.ui.icons.HomeOutlineIcon
import cn.ianzb.hyperrefine.ui.icons.SettingsOutlineIcon
import cn.ianzb.hyperrefine.ui.theme.AppTheme
import cn.ianzb.hyperrefine.ui.util.AppExpandedRailWidth
import cn.ianzb.hyperrefine.ui.util.LocalAppPageStartInset
import cn.ianzb.hyperrefine.ui.util.LocalAppContainerSize
import cn.ianzb.hyperrefine.ui.util.LocalPreferenceBackdrop
import cn.ianzb.hyperrefine.ui.util.applyWindowBackground
import cn.ianzb.hyperrefine.ui.util.pagerSwipeOverride
import cn.ianzb.hyperrefine.ui.util.rememberTopBarBackdrop
import cn.ianzb.hyperrefine.ui.util.shouldShowSplitPane
import cn.ianzb.hyperrefine.ui.util.rememberBlurBackdrop
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.glass.GlassNavigationRail
import top.yukonga.miuix.kmp.glass.GlassNavigationRailDefaults
import top.yukonga.miuix.kmp.glass.rememberGlassNavigationRailState
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.ListView
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.NavDisplayEffects
import top.yukonga.miuix.kmp.nav.transition.NavTransitions
import top.yukonga.miuix.kmp.nav.transition.NavMotion
import top.yukonga.miuix.kmp.nav.transition.NavSettleSpec
import top.yukonga.miuix.kmp.nav.transition.navGraphicsTransition
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PagerGestureNestedScrollConnection
import top.yukonga.miuix.kmp.utils.springAnimateToPage

class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        val language = LocaleHelper.getSavedLanguage(newBase)
        super.attachBaseContext(LocaleHelper.wrapContext(newBase, language))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false

        val savedSettings = AppSettings.load(this)

        // 同步桌面图标可见状态，避免偏好与系统组件状态不一致。
        LauncherIconController.apply(this, savedSettings.hideLauncherIcon)

        // 覆盖 XML 主题的窗口背景，兼容「系统浅色但应用内手动强制深色」的情况，避免启动白屏闪烁。
        applyWindowBackground(savedSettings.themeMode)

        setContent {
            var themeMode by remember {
                mutableStateOf(
                    try { ColorSchemeMode.valueOf(savedSettings.themeMode) }
                    catch (_: Exception) { ColorSchemeMode.System }
                )
            }
            var bottomBarStyle by remember { mutableStateOf(savedSettings.bottomBarStyle) }
            var railStyle by remember { mutableStateOf(savedSettings.railStyle) }
            var isBlurEnabled by remember { mutableStateOf(savedSettings.isBlurEnabled) }
            var checkUpdateOnLaunch by remember { mutableStateOf(savedSettings.checkUpdateOnLaunch) }
            var hideLauncherIcon by remember { mutableStateOf(savedSettings.hideLauncherIcon) }
            var hideUninstalledFeatures by remember { mutableStateOf(savedSettings.hideUninstalledFeatures) }

            var monetColor by remember { mutableStateOf(savedSettings.monetColor) }
            var updateInfo by remember { mutableStateOf<UpdateChecker.UpdateInfo?>(null) }
            var isCheckingUpdate by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()

            LaunchedEffect(Unit) {
                if (checkUpdateOnLaunch) {
                    UpdateChecker.checkForUpdate(this@MainActivity)
                        .onSuccess { info -> if (info.hasUpdate) updateInfo = info }
                }
            }

            fun checkUpdate() {
                if (isCheckingUpdate) return
                isCheckingUpdate = true
                scope.launch {
                    val result = UpdateChecker.checkForUpdate(this@MainActivity)
                    isCheckingUpdate = false
                    result.fold(
                        onSuccess = { info ->
                            if (info.hasUpdate) {
                                updateInfo = info
                            } else {
                                Toast.makeText(
                                    this@MainActivity,
                                    getString(R.string.update_latest),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        onFailure = {
                            Toast.makeText(
                                this@MainActivity,
                                getString(R.string.update_check_failed),
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                    )
                }
            }

            fun persistState() {
                AppSettings.save(
                    this@MainActivity,
                    AppSettings(
                        themeMode = themeMode.name,
                        monetColor = monetColor,
                        bottomBarStyle = bottomBarStyle,
                        railStyle = railStyle,
                        isBlurEnabled = isBlurEnabled,
                        checkUpdateOnLaunch = checkUpdateOnLaunch,
                        hideLauncherIcon = hideLauncherIcon,
                        hideUninstalledFeatures = hideUninstalledFeatures,
                        language = LocaleHelper.getSavedLanguage(this@MainActivity).code,
                    )
                )
            }

            AppTheme(themeMode = themeMode, monetColor = monetColor) {
                // 与 miuix 示例的 AppContent 一致：全应用只在这里放一个「只负责弹层」的外层
                // Scaffold（无顶栏/底栏、不消费 insets），它同时包住 pager、悬浮底栏与宽屏侧栏，
                // 因此它的 popupHost 在绘制顺序上位于这些导航 chrome 之上。
                // 弹层统一用 renderInRootScaffold = true 注册到这里，就天然「永远盖在底栏/侧栏
                // 上面」，既不会被底栏遮挡，也不需要任何额外的避让垫高。
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = Color.Transparent,
                    contentWindowInsets = WindowInsets(0),
                ) {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val size = IntSize(constraints.maxWidth, constraints.maxHeight)
                        CompositionLocalProvider(LocalAppContainerSize provides size) {
                            MainScreen(
                                themeMode = themeMode,
                                monetColor = monetColor,
                                bottomBarStyle = bottomBarStyle,
                                railStyle = railStyle,
                                isBlurEnabled = isBlurEnabled,
                                checkUpdateOnLaunch = checkUpdateOnLaunch,
                                hideLauncherIcon = hideLauncherIcon,
                                hideUninstalledFeatures = hideUninstalledFeatures,
                                isCheckingUpdate = isCheckingUpdate,
                                onThemeModeChange = { themeMode = it; persistState() },
                                onMonetColorChange = { monetColor = it; persistState() },
                                onBottomBarStyleChange = { bottomBarStyle = it; persistState() },
                                onRailStyleChange = { railStyle = it; persistState() },
                                onBlurEnabledChange = { isBlurEnabled = it; persistState() },
                                onCheckUpdateOnLaunchChange = { checkUpdateOnLaunch = it; persistState() },
                                onHideLauncherIconChange = {
                                    hideLauncherIcon = it
                                    LauncherIconController.apply(this@MainActivity, it)
                                    persistState()
                                },
                                onHideUninstalledFeaturesChange = { hideUninstalledFeatures = it; persistState() },
                                onCheckUpdate = { checkUpdate() },
                            ) {
                                updateInfo?.let { info ->
                                    UpdateDialog(
                                        info = info,
                                        onDismissRequest = { updateInfo = null },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MainScreen(
    themeMode: ColorSchemeMode,
    monetColor: Int?,
    bottomBarStyle: BottomBarStyle,
    railStyle: RailStyle,
    isBlurEnabled: Boolean,
    checkUpdateOnLaunch: Boolean,
    hideLauncherIcon: Boolean,
    hideUninstalledFeatures: Boolean,
    isCheckingUpdate: Boolean,
    onThemeModeChange: (ColorSchemeMode) -> Unit,
    onMonetColorChange: (Int?) -> Unit,
    onBottomBarStyleChange: (BottomBarStyle) -> Unit,
    onRailStyleChange: (RailStyle) -> Unit,
    onBlurEnabledChange: (Boolean) -> Unit,
    onCheckUpdateOnLaunchChange: (Boolean) -> Unit,
    onHideLauncherIconChange: (Boolean) -> Unit,
    onHideUninstalledFeaturesChange: (Boolean) -> Unit,
    onCheckUpdate: () -> Unit,
    modalContent: @Composable () -> Unit,
) {
    val pagerState = rememberPagerState(pageCount = { 4 })
    var selectedIndex by rememberSaveable { mutableIntStateOf(pagerState.currentPage) }
    val backStack = rememberAppPageBackStack()
    val isSubPage = backStack.size > 1
    val closeSubPage: () -> Unit = remember(backStack) {
        { applyAppSubPagePop(backStack) }
    }
    val openSubPage: OpenAppSubPage = remember(backStack) {
        { route -> applyAppSubPagePush(backStack, route) }
    }
    var isNavigating by remember { mutableStateOf(false) }
    var navJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var homeRefreshKey by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val items = listOf(
        stringResource(R.string.tab_home),
        stringResource(R.string.tab_features),
        stringResource(R.string.tab_settings),
        stringResource(R.string.tab_about)
    )
    val icons = listOf(
        HomeOutlineIcon,
        MiuixIcons.Symbol.ListView.toImageVector(),
        SettingsOutlineIcon,
        MiuixIcons.Symbol.Info.toImageVector()
    )

    LaunchedEffect(pagerState.currentPage) {
        if (!isNavigating && selectedIndex != pagerState.currentPage) {
            selectedIndex = pagerState.currentPage
            homeRefreshKey++
        }
    }

    val surfaceColor = MiuixTheme.colorScheme.surface
    // 全局搜索：状态挂在导航容器上，底栏搜索按钮与各主页面顶栏搜索按钮共用同一份状态。
    // 搜索浮层常驻在 Main 路由条目内：从搜索结果进入子页面时作为下层页面跟随标准页面转场，
    // 返回后原样恢复关键词与结果位置。
    val searchState = rememberAppSearchState()
    val hostBackDispatcherOwner = LocalNavigationEventDispatcherOwner.current
    val searchListState = rememberLazyListState()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val backdrop = if (isBlurEnabled) rememberBlurBackdrop() else null
    val blurActive = backdrop != null

    val isWideScreen = shouldShowSplitPane()
    // 宽屏且用户未关闭侧边导航栏时才走官方 GlassNavigationRail；
    // 关闭侧栏（或窄屏）时退回底部悬浮栏，保持完整的四页导航。
    val useRail = isWideScreen && railStyle.isEnabled
    // 侧栏形态由设置决定：「左面」进入即展开成左侧面板，「上面」进入停在顶部折叠胶囊。
    val expandSidebar = railStyle == RailStyle.Left
    val sidebarState = rememberGlassNavigationRailState(initialExpanded = expandSidebar)
    LaunchedEffect(expandSidebar) {
        sidebarState.expanded = expandSidebar
    }
    val railProgress: () -> Float = remember(useRail, sidebarState) {
        { if (useRail) sidebarState.progress else 1f }
    }
    // 进度由页面的测量和绘制阶段读取，避免形变时逐帧重新组合整个导航宿主。
    val sidebarInset: () -> Dp = remember(useRail, sidebarState) {
        { if (useRail) AppExpandedRailWidth * sidebarState.progress else 0.dp }
    }
    val searchTopPadding: () -> Dp = remember(useRail, sidebarState) {
        {
            if (useRail) {
                (GlassNavigationRailDefaults.CollapsedTop + GlassNavigationRailDefaults.CollapsedHeight + 4.dp) *
                    (1f - sidebarState.progress)
            } else {
                0.dp
            }
        }
    }
    val railItems = items.mapIndexed { index, label ->
        GlassNavigationItem(icon = icons[index], label = label)
    }

    var skipRouteTransition by remember { mutableStateOf(false) }
    LaunchedEffect(skipRouteTransition) {
        if (skipRouteTransition) {
            delay(100)
            skipRouteTransition = false
        }
    }
    val onItemSelected: (Int) -> Unit = select@{ index ->
        searchState.close()
        if (useRail && isSubPage) skipRouteTransition = true
        applyAppSubPages(backStack, emptyList())
        if (index == selectedIndex) return@select
        homeRefreshKey++
        navJob?.cancel()
        selectedIndex = index
        isNavigating = true
        navJob = scope.launch {
            val myJob = coroutineContext.job
            try {
                pagerState.springAnimateToPage(index)
            } finally {
                if (navJob == myJob) {
                    isNavigating = false
                    if (pagerState.currentPage != index) {
                        selectedIndex = pagerState.currentPage
                    }
                }
            }
        }
    }

    val pagerContent: @Composable (Dp) -> Unit = { navBarHeight ->
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier
                .fillMaxSize()
                // Cross-Axis 拦截 + 子组件（滑条）手势放行：见 PagerSwipeOverride.kt
                .pagerSwipeOverride(pagerState = pagerState),
            userScrollEnabled = false,
            pageNestedScrollConnection = PagerGestureNestedScrollConnection,
        ) { page ->
            val pageVisible = remember(backStack, pagerState, page) {
                {
                    backStack.size == 1 &&
                        abs(page - pagerState.currentPage - pagerState.currentPageOffsetFraction) < 1f
                }
            }
            val pageProgress = rememberVisibleRailProgress(railProgress, pageVisible)
            val pageInset: () -> Dp = remember(useRail, pageProgress) {
                { if (useRail) AppExpandedRailWidth * pageProgress() else 0.dp }
            }
            CompositionLocalProvider(
                LocalAppPageStartInset provides pageInset,
                LocalAppTopBarTitleAlpha provides pageProgress,
            ) {
                when (page) {
                    0 -> HomePageView(
                        isBlurEnabled = isBlurEnabled,
                        refreshKey = homeRefreshKey,
                        extraBottomPadding = navBarHeight,
                        onOpenFeatures = { onItemSelected(1) },
                    )
                    1 -> FeaturesPageView(
                        isBlurEnabled = isBlurEnabled,
                        extraBottomPadding = navBarHeight,
                        hideUninstalledFeatures = hideUninstalledFeatures,
                        onHideUninstalledFeaturesChange = onHideUninstalledFeaturesChange,
                    )
                    2 -> SettingsPageView(
                        currentMode = themeMode,
                        monetColor = monetColor,
                        onModeChange = onThemeModeChange,
                        onMonetColorChange = onMonetColorChange,
                        bottomBarStyle = bottomBarStyle,
                        onBottomBarStyleChange = onBottomBarStyleChange,
                        railStyle = railStyle,
                        onRailStyleChange = onRailStyleChange,
                        isBlurEnabled = isBlurEnabled,
                        onBlurEnabledChange = onBlurEnabledChange,
                        checkUpdateOnLaunch = checkUpdateOnLaunch,
                        onCheckUpdateOnLaunchChange = onCheckUpdateOnLaunchChange,
                        hideLauncherIcon = hideLauncherIcon,
                        onHideLauncherIconChange = onHideLauncherIconChange,
                        onCheckUpdate = onCheckUpdate,
                        isCheckingUpdate = isCheckingUpdate,
                        extraBottomPadding = navBarHeight,
                    )
                    3 -> AboutPageContent(
                        openLicensePage = rememberOpenAppSubPage(AppSubPage.Licenses),
                        isBlurEnabled = isBlurEnabled,
                        extraBottomPadding = navBarHeight,
                    )
                }
            }
        }
    }

    val railTitleObstruction: () -> Dp = remember(useRail, sidebarState) {
        {
            if (useRail && !sidebarState.expanded && sidebarState.collapsedWidth > 0.dp) {
                sidebarState.collapsedStart
            } else {
                Dp.Unspecified
            }
        }
    }
    CompositionLocalProvider(
        LocalAppSearchState provides searchState,
        LocalOpenAppSubPage provides openSubPage,
        LocalAppPageStartInset provides sidebarInset,
        LocalAppTopBarCompact provides useRail,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // 宽屏把搜索一起录入侧栏 backdrop，侧栏本身仍在采样层外。
            Box(
                modifier = Modifier.fillMaxSize()
                    .then(if (useRail && backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (!useRail && backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
                        .background(surfaceColor),
                ) {
                    NavDisplay(
                        backStack = backStack,
                        onBack = closeSubPage,
                        transition = if (skipRouteTransition) InstantNavTransition else NavTransitions.MiuixDefault,
                        effects = if (useRail) NavDisplayEffects(cornerClipRadius = 0.dp) else NavDisplayEffects(),
                    ) {
                        entry<AppPageRoute.Main> {
                            // The bottom bar belongs to the main route and follows its predictive transition.
                            val barBackdrop = if (!useRail && blurActive) rememberBlurBackdrop() else null
                            Box(modifier = Modifier.fillMaxSize()) {
                                Scaffold(
                                    modifier = Modifier.fillMaxSize(),
                                    containerColor = Color.Transparent,
                                    bottomBar = {
                                        if (!useRail) {
                                            BottomNavigationBar(
                                                style = bottomBarStyle,
                                                items = items,
                                                icons = icons,
                                                selectedIndex = selectedIndex,
                                                backdrop = barBackdrop,
                                                blurActive = blurActive,
                                                onItemSelected = onItemSelected,
                                                onSearchClick = if (selectedIndex == 1) searchState::open else null,
                                            )
                                        }
                                    },
                                ) { globalPadding ->
                                    val navigationBarHeight = if (useRail) 0.dp else globalPadding.calculateBottomPadding()
                                    Box(
                                        modifier = Modifier.fillMaxSize()
                                            .then(if (barBackdrop != null) Modifier.layerBackdrop(barBackdrop) else Modifier)
                                            .background(surfaceColor),
                                    ) {
                                        pagerContent(navigationBarHeight)
                                    }
                                }
                                // 搜索浮层位于 Main 条目内，随条目一起参与 NavDisplay 转场：
                                // 进入二级页时与主页一样平移并叠加暗幕，返回时原样露出搜索页。
                                SearchBackScope(
                                    parentOwner = hostBackDispatcherOwner,
                                    enabled = searchState.expanded && !isSubPage,
                                ) {
                                    AppSearchOverlay(
                                        expanded = searchState.expanded,
                                        onDismissRequest = { searchState.close() },
                                        label = stringResource(R.string.search_hint),
                                        blurEnabled = blurActive,
                                        searchTopPadding = searchTopPadding,
                                        scrollOffset = { searchListState.firstVisibleItemScrollOffset.toFloat() },
                                    ) { query ->
                                        LaunchedEffect(query) { searchListState.scrollToItem(0) }
                                        AppSearchResults(
                                            query = query,
                                            listState = searchListState,
                                            searchTopPadding = searchTopPadding,
                                            onPick = { destination ->
                                                openSubPage(
                                                    AppPageRoute.SubPage(
                                                        page = AppSubPage(destination.pageId),
                                                        searchTarget = normalizeSearchTarget(destination.searchTarget),
                                                        argument = destination.argument,
                                                    ),
                                                )
                                                focusManager.clearFocus()
                                                keyboardController?.hide()
                                            },
                                            modifier = Modifier.appPageHorizontalInsets(),
                                        )
                                    }
                                }
                            }
                        }
                        entry<AppPageRoute.SubPage>(contentKey = { route -> route.entryKey() }) { route ->
                            val pageVisible = remember(backStack, route) {
                                { backStack.lastOrNull() == route }
                            }
                            val progress = rememberVisibleRailProgress(railProgress, pageVisible)
                            val inset: () -> Dp = remember(useRail, progress) {
                                { if (useRail) AppExpandedRailWidth * progress() else 0.dp }
                            }
                            CompositionLocalProvider(
                                LocalAppPageStartInset provides inset,
                                LocalAppTopBarCenterObstructionStart provides railTitleObstruction,
                            ) {
                                AppSubPageContent(route.page, isBlurEnabled, closeSubPage, route.searchTarget, route.argument)
                            }
                        }
                    }
                }
            }
            if (useRail) {
                GlassNavigationRail(
                    items = railItems,
                    selectedIndex = if (isSubPage) -1 else selectedIndex,
                    onSelect = onItemSelected,
                    backdrop = if (blurActive) backdrop else null,
                    state = sidebarState,
                )
            }
            CompositionLocalProvider(LocalPreferenceBackdrop provides backdrop, content = modalContent)
        }
    }
}

/**
 * 搜索浮层的返回事件作用域：搜索展开且没有二级页面在栈时启用子分发器，避免搜索内部返回回调
 * 在二级页面上方抢占 NavDisplay 的预测返回。二级页退场动画期间页面已出栈，返回事件交回搜索浮层，
 * 再次返回直接关闭搜索，而不是落到 Activity 默认返回退出应用。
 *
 * 父分发器使用 Activity 的宿主分发器（[parentOwner]），而不是 Main 条目的分发器：后者在二级页
 * 退场动画期间处于禁用状态，无法接管返回。
 */
@Composable
private fun SearchBackScope(
    parentOwner: NavigationEventDispatcherOwner?,
    enabled: Boolean,
    content: @Composable () -> Unit,
) {
    if (parentOwner == null) {
        content()
        return
    }
    val dispatcher = remember(parentOwner) {
        NavigationEventDispatcher(parent = parentOwner.navigationEventDispatcher).also { it.isEnabled = enabled }
    }
    SideEffect {
        try {
            dispatcher.isEnabled = enabled
        } catch (_: IllegalStateException) {
        }
    }
    DisposableEffect(dispatcher) {
        onDispose {
            try {
                dispatcher.dispose()
            } catch (_: IllegalStateException) {
            }
        }
    }
    val owner = remember(dispatcher) {
        object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher: NavigationEventDispatcher = dispatcher
        }
    }
    CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner, content = content)
}

@Composable
private fun rememberVisibleRailProgress(
    progress: () -> Float,
    isVisible: () -> Boolean,
): () -> Float = remember(progress, isVisible) {
    val visible = computedStateOf { isVisible() }
    var lastVisibleProgress: Float? = null
    val readProgress: () -> Float = {
        if (visible.value || lastVisibleProgress == null) {
            progress().also { lastVisibleProgress = it }
        } else {
            checkNotNull(lastVisibleProgress)
        }
    }
    readProgress
}

private val InstantNavTransition = navGraphicsTransition(
    motion = NavMotion(programmatic = NavSettleSpec.Tween(durationMillis = 0, easing = LinearEasing)),
) {}

/** 玻璃底栏收敛后的胶囊宽度（miuix 示例 4 个 tab 的实测值，本项目同为 4 个 tab）。 */
private val NavigationBarCapsuleMaxWidth = 344.dp

/** 胶囊可用宽度超过该值就收敛，否则铺满（示例阈值）。 */
private val NavigationBarCapsuleMaxAvailable = 400.dp

/** 每个 tab 在示例里额外计入可用宽度的间距。 */
private val NavigationBarItemSpacing = 10.dp

/** 示例里从 tab 间距中扣掉的固定量。 */
private val NavigationBarSpacingPadding = 6.dp

/**
 * 底部导航栏。
 *
 * @param onSearchClick 非空时在玻璃底栏右侧渲染独立的搜索按钮（全局搜索入口之一；另一个入口是
 *   各主页面的顶栏搜索按钮），点击唤起搜索界面。
 */
@Composable
private fun BottomNavigationBar(
    style: BottomBarStyle,
    items: List<String>,
    icons: List<ImageVector>,
    selectedIndex: Int,
    backdrop: LayerBackdrop?,
    blurActive: Boolean,
    onItemSelected: (Int) -> Unit,
    onSearchClick: (() -> Unit)? = null,
) {
    val barModifier = Modifier.windowInsetsPadding(AppPageContentWindowInsets).padding(horizontal = 24.dp)
    when (style) {
        // HyperOS 玻璃底栏：官方 miuix-glass 组件（与 miuix example 的 AppContent 一致）。
        // 高度、图标/文字尺寸、指示器内缩、边缘高光、模糊与折射全部由 GlassNavigationBar 负责，
        // 这里只保留 demo 的左右 24.dp 边距、宽度收敛逻辑、搜索按钮与「吞掉空白点按」的手势壳。
        BottomBarStyle.HyperOS -> {
            val glassItems = items.mapIndexed { index, label ->
                GlassNavigationItem(icon = icons[index], label = label)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    // 吞掉落在底栏空白处的点按（含两侧留白），避免穿透到底层 Pager。
                    .pointerInput(Unit) {
                        detectTapGestures { }
                    },
                contentAlignment = Alignment.Center,
            ) {
                GlassNavigationBar(
                    items = glassItems,
                    selectedIndex = selectedIndex,
                    onSelect = onItemSelected,
                    backdrop = if (blurActive) backdrop else null,
                    // 搜索按钮是胶囊之外独立的一颗玻璃圆钮（与 demo 的 trailingAction 一致）。
                    trailingAction = onSearchClick?.let { openSearch ->
                        {
                            GlassIconButton(
                                onClick = openSearch,
                                backdrop = if (blurActive) backdrop else null,
                                size = GlassNavigationBarDefaults.Height,
                                material = GlassNavigationBarDefaults.material(),
                            ) {
                                Icon(
                                    imageVector = MiuixIcons.Symbol.Search.toImageVector(),
                                    contentDescription = stringResource(R.string.search_hint),
                                    modifier = Modifier.size(28.dp),
                                    tint = MiuixTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    },
                    modifier = barModifier.glassNavigationBarWidth(items.size),
                )
            }
        }

        // iOS 液态玻璃底栏：移植自 miuix example 的 component/liquid（见 ui/component/liquid/）。
        BottomBarStyle.IOS -> {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                IosLiquidGlassNavigationBar(
                    items = items,
                    icons = icons,
                    selectedIndex = selectedIndex,
                    onItemClick = onItemSelected,
                    backdrop = if (blurActive) backdrop else null,
                    isBlurActive = blurActive,
                    modifier = barModifier.glassNavigationBarWidth(items.size, trailingActionWidth = 0.dp),
                )
            }
        }
    }
}

/**
 * 玻璃底栏宽度（复刻 miuix 示例 `GlassPage` 的底栏写法）。
 *
 * 手机上底栏本就该铺满（左右各 24.dp 留白）；但宽度变大后继续拉伸会让胶囊被拉得很长、
 * tab 间距变得松散。示例的做法是：按「胶囊 + 右侧搜索按钮」估算胶囊可用宽度，
 * 超过 400.dp 时把底栏收成 344.dp 胶囊加预留的动作按钮宽度，由父级 `Box` 居中，
 * 否则保持铺满。液态玻璃底栏没有独立动作按钮，因此无需预留宽度。
 */
private fun Modifier.glassNavigationBarWidth(
    itemCount: Int,
    trailingActionWidth: Dp = GlassNavigationBarDefaults.Height + GlassNavigationBarDefaults.ActionSpacing,
): Modifier = layout { measurable, constraints ->
    val actionWidth = trailingActionWidth.roundToPx()
    // 示例里 4 个 tab 时胶囊宽 344.dp、每个 tab 的额外间距 10.dp - 6.dp 归入可用宽度判断，
    // 阈值 400.dp；这里保持同一组数值，仅把 tab 数换成参数。
    val extraSpacing = (NavigationBarItemSpacing * (itemCount - 1) - NavigationBarSpacingPadding).roundToPx()
    val available = constraints.maxWidth - actionWidth + extraSpacing
    val width = if (constraints.hasBoundedWidth && available > NavigationBarCapsuleMaxAvailable.roundToPx()) {
        (NavigationBarCapsuleMaxWidth.roundToPx() + actionWidth).coerceIn(constraints.minWidth, constraints.maxWidth)
    } else {
        constraints.maxWidth
    }
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
}
