package cn.ianzb.hyperrefine.ui.screen.features

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.ianzb.hyperrefine.AppSettings
import cn.ianzb.hyperrefine.LocaleHelper
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.camera.CameraKeys
import cn.ianzb.hyperrefine.hook.connect.ConnectKeys
import cn.ianzb.hyperrefine.hook.keyboard.KeyboardKeys
import cn.ianzb.hyperrefine.hook.mediaeditor.MediaEditorKeys
import cn.ianzb.hyperrefine.hook.status.HookStatusTargets
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.ui.component.AppArrowPreference
import cn.ianzb.hyperrefine.ui.component.AppSectionCard
import cn.ianzb.hyperrefine.ui.component.AppTopAppBarIconAction
import cn.ianzb.hyperrefine.ui.component.QuickActionsAction
import cn.ianzb.hyperrefine.ui.component.SubPageScaffold
import cn.ianzb.hyperrefine.ui.component.pref.HookPackageListCard
import cn.ianzb.hyperrefine.ui.component.pref.HookOptionView
import cn.ianzb.hyperrefine.ui.component.pref.KeyboardImePickerRow
import cn.ianzb.hyperrefine.ui.component.pref.KeyboardRecommendedAppsRow
import cn.ianzb.hyperrefine.ui.component.pref.HookSection
import cn.ianzb.hyperrefine.ui.component.pref.HookSectionCard
import cn.ianzb.hyperrefine.ui.component.pref.LocalOptionAvailability
import cn.ianzb.hyperrefine.ui.component.pref.LocalOptionUnavailableReason
import cn.ianzb.hyperrefine.ui.component.pref.LocalSearchTarget
import cn.ianzb.hyperrefine.ui.component.pref.SEARCH_TARGET_EXTRA
import cn.ianzb.hyperrefine.ui.component.pref.normalizeSearchTarget
import cn.ianzb.hyperrefine.ui.component.pref.rememberOptionEnabled
import cn.ianzb.hyperrefine.ui.component.pref.SearchLandingLazyColumn
import cn.ianzb.hyperrefine.ui.icons.SettingsOutlineIcon
import cn.ianzb.hyperrefine.ui.screen.subpage.AppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.LocalOpenAppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.openAppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.openCatalogDestination
import cn.ianzb.hyperrefine.xposed.XposedServiceManager
import cn.ianzb.hyperrefine.ui.theme.AppTheme
import cn.ianzb.hyperrefine.ui.util.LocalSubPageScrollBehavior
import cn.ianzb.hyperrefine.ui.util.MiuixExpandSpec
import cn.ianzb.hyperrefine.ui.util.applyWindowBackground
import cn.ianzb.hyperrefine.ui.util.pageScrollModifiers
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 目录驱动的二级页面宿主（独立启动时使用）。 */
class CatalogPageActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(
            LocaleHelper.wrapContext(newBase, LocaleHelper.getSavedLanguage(newBase)),
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val settings = AppSettings.load(this)
        val themeMode = runCatching { ColorSchemeMode.valueOf(settings.themeMode) }
            .getOrDefault(ColorSchemeMode.System)
        applyWindowBackground(settings.themeMode)

        val pageId = intent.getStringExtra(EXTRA_PAGE_ID).orEmpty()
        val argument = intent.getStringExtra(EXTRA_ARGUMENT)
        val searchTarget = normalizeSearchTarget(intent.getStringExtra(SEARCH_TARGET_EXTRA))

        setContent {
            AppTheme(themeMode = themeMode, monetColor = settings.monetColor) {
                val page = remember(pageId) { FeatureCatalog[pageId] }
                if (page == null) {
                    LaunchedEffect(pageId) { finish() }
                } else {
                    CatalogPageScreen(
                        page = page,
                        argument = argument,
                        isBlurEnabled = settings.isBlurEnabled,
                        onBack = { finish() },
                        searchTarget = searchTarget,
                    )
                }
            }
        }
    }

    companion object {
        const val EXTRA_PAGE_ID = "catalog_page_id"
        const val EXTRA_ARGUMENT = "catalog_argument"
    }
}

@Composable
internal fun CatalogPageScreen(
    page: CatalogPage,
    isBlurEnabled: Boolean,
    onBack: () -> Unit,
    argument: String? = null,
    searchTarget: String? = null,
) {
    SubPageScaffold(
        title = stringResource(page.titleRes),
        isBlurEnabled = isBlurEnabled,
        onBack = onBack,
        topBarActions = { CatalogPageActions(page, argument) },
    ) { padding ->
        CompositionLocalProvider(LocalSearchTarget provides normalizeSearchTarget(searchTarget)) {
            CatalogPageContent(page, argument, padding)
        }
    }
}

@Composable
internal fun CatalogPageActions(page: CatalogPage, argument: String? = null) {
    if (page.crossDeviceSettingsAction) OpenCrossDeviceSettingsAction()
    when (page.kind) {
        CatalogPageKind.ICON_SETTINGS -> {
            IconSettingsActions(catalogIconId(argument))
            QuickActionsAction(listOf(StatusBarKeys.TARGET))
        }
        else -> {
            val packages = remember(page.id) { FeatureCatalog.restartPackages(page.id) }
            QuickActionsAction(packages)
        }
    }
}

@Composable
internal fun CatalogPageContent(
    page: CatalogPage,
    argument: String?,
    contentPadding: PaddingValues,
) {
    when (page.kind) {
        CatalogPageKind.GENERIC -> CatalogGenericPageContent(page, contentPadding)
        CatalogPageKind.NETWORK_ICONS -> NetworkIconsCatalogContent(contentPadding)
        CatalogPageKind.ICON_SETTINGS -> IconSettingsContent(catalogIconId(argument), contentPadding)
        CatalogPageKind.CAPSULE -> CapsuleContent(contentPadding)
        CatalogPageKind.APP_FONT -> AppFontContent(contentPadding)
        CatalogPageKind.IME -> ImeContent(contentPadding)
        CatalogPageKind.PERCENT_CC_VOLUME -> PercentStyleContent(PercentLocation.CC_VOLUME, contentPadding)
        CatalogPageKind.PERCENT_CC_BRIGHTNESS -> PercentStyleContent(PercentLocation.CC_BRIGHTNESS, contentPadding)
        CatalogPageKind.PERCENT_SIDE_VOLUME -> PercentStyleContent(PercentLocation.SIDE_VOLUME, contentPadding)
        CatalogPageKind.SHARE_TARGET_RULES -> ShareTargetRulesContent(contentPadding)
        CatalogPageKind.PINNED_NOTIFICATION_RULES -> PinnedNotificationRulesContent(contentPadding)
    }
}

private fun catalogIconId(argument: String?): String =
    argument?.takeIf { StatusBarIconRegistry.byId(it) != null } ?: StatusBarIconRegistry.CLOCK

@Composable
private fun CatalogGenericPageContent(page: CatalogPage, contentPadding: PaddingValues) {
    val context = LocalContext.current
    val openInHost = LocalOpenAppSubPage.current
    val scrollBehavior = LocalSubPageScrollBehavior.current
    val listState = rememberLazyListState()
    val sections = remember(page.id) {
        page.sections.map { section ->
            HookSection(
                titleRes = section.titleRes,
                specs = section.specs,
                isRelatedJump = section.isRelatedJump,
            )
        }
    }
    val trackedPackages = remember(page.id) {
        FeatureCatalog.pageTrackingPackages(page.id)
    }
    SystemAppInstallRefresh(trackedPackages)

    SearchLandingLazyColumn(
        sections = sections,
        state = listState,
        scrollBehavior = scrollBehavior,
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (scrollBehavior != null) {
                    Modifier.pageScrollModifiers(
                        showTopAppBar = true,
                        topAppBarScrollBehavior = scrollBehavior,
                        contentState = listState,
                    )
                } else {
                    Modifier
                }
            ),
        contentPadding = contentPadding,
    ) {
        catalogPageHeaderItems(page.id)
        if (page.headerNoteRes != 0) {
            item(key = "page_header_note") {
                AppSectionCard(topSpace = 12.dp) {
                    MiuixText(
                        text = stringResource(page.headerNoteRes),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.footnote2,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
        }
        sections.forEach { section ->
            searchSectionItem(section) { scope ->
                CatalogSectionCard(
                    section = section,
                    onArrowClick = { spec ->
                        FeatureCatalog.destinationFor(spec.key)?.let { destination ->
                            openCatalogDestination(context, openInHost, destination)
                        }
                    },
                    sectionModifier = scope.sectionModifier,
                    optionModifier = { spec -> scope.cardModifier(spec) },
                )
            }
        }
    }
}

@Composable
internal fun CatalogSectionCard(
    section: HookSection,
    onArrowClick: (OptionSpec) -> Unit,
    sectionModifier: Modifier = Modifier,
    optionModifier: (OptionSpec) -> Modifier = { Modifier },
) {
    HookSectionCard(section, modifier = sectionModifier) {
        section.specs.forEach { spec ->
            CatalogOptionAvailabilityScope(spec) {
                when (spec.key) {
                    CameraKeys.M10R_DOWNLOAD, CameraKeys.M10R_UNINSTALL -> {
                        M10rModelPackRow(spec, rememberOptionEnabled(spec), optionModifier(spec))
                    }
                    MediaEditorKeys.MONOPAN_TEST, MediaEditorKeys.MONOPAN_RENDER -> {
                        M3ActionRow(spec, rememberOptionEnabled(spec), optionModifier(spec))
                    }
                    KeyboardKeys.APPS -> {
                        HookPackageListCard(spec, optionModifier(spec))
                        KeyboardRecommendedAppsRow(spec)
                    }
                    KeyboardKeys.IME -> {
                        KeyboardImePickerRow(spec, optionModifier(spec))
                    }
                    else -> HookOptionView(
                        spec = spec,
                        modifier = optionModifier(spec),
                        onArrowClick = { onArrowClick(spec) },
                        isRelatedJump = section.isRelatedJump,
                    )
                }
            }
        }
    }
}

/** 详情页、输入法页与亮度/音量条详情页共用的可用性作用域：与搜索结果同一计算入口。 */
@Composable
internal fun CatalogOptionAvailabilityScope(
    spec: OptionSpec,
    content: @Composable () -> Unit,
) {
    val packages = remember(spec.key) { FeatureCatalog.availabilityPackages(spec.key) }
    val availability = rememberCatalogOptionAvailability(packages, deviceScope = spec.deviceScope)
    CompositionLocalProvider(
        LocalOptionAvailability provides availability.available,
        LocalOptionUnavailableReason provides availability.reason,
    ) {
        content()
    }
}

/**
 * 目录页统一头部：有入口行的页面显示详情状态卡；必要作用域在模块已激活且未全部勾选时才插入紧凑申请卡，
 * 授权完整时占位高度为 0，不常驻非功能卡片。
 */
internal fun LazyListScope.catalogPageHeaderItems(pageId: String) {
    val appEntry = FeatureCatalog.appSearchEntry(pageId)
    if (appEntry != null) {
        item(key = "app_detail") {
            SystemAppDetailCard(appEntry)
        }
    }
    val requiredScopes = FeatureCatalog.requiredScopePackages(pageId)
    if (requiredScopes.isNotEmpty()) {
        item(key = "page_scope_prompt") {
            CatalogScopePrompt(requiredScopes)
        }
    }
}

@Composable
private fun SystemAppDetailCard(entry: CatalogAppSearchEntry) {
    val page = remember(entry.destination.pageId) { FeatureCatalog[entry.destination.pageId] }
    val componentTitleResByPackage = remember(page) {
        buildMap {
            page?.sections.orEmpty().forEach { section ->
                val packageName = section.componentPackage?.takeIf { it.isNotBlank() } ?: return@forEach
                if (section.titleRes != 0 && packageName !in this) {
                    put(packageName, section.titleRes)
                }
            }
        }
    }
    val statusPackages = remember(page) {
        realTargetPackages(page?.sections.orEmpty().mapNotNull { it.componentPackage })
    }
    val appState = rememberAppInstallState(
        packages = entry.availabilityPackages,
        preferredIconPackage = entry.iconPackage,
    )
    val entryInstall = rememberEntryInstall(
        gatePackages = entry.gateAvailabilityPackages,
        availabilityPackages = entry.availabilityPackages,
        availabilityState = appState,
    )
    val componentStates = statusPackages.map { packageName ->
        packageName to rememberSystemAppState(packageName)
    }
    val missingPackages = partialMissingPackages(
        componentStates.map { (packageName, state) ->
            packageName to AppInstallStatus(state.loading, state.installed)
        },
    )
    val missingComponentNames = if (missingPackages.isEmpty()) {
        emptyList()
    } else {
        val shortNames = buildMap<String, String> {
            missingPackages.forEach { packageName ->
                shortPackageNameRes(packageName)?.let { put(packageName, stringResource(it)) }
            }
        }
        missingComponentDisplayNames(
            missingPackages = missingPackages,
            shortNameByPackage = shortNames,
            sectionTitleByPackage = missingPackages.mapNotNull { packageName ->
                componentTitleResByPackage[packageName]?.let { titleRes ->
                    packageName to stringResource(titleRes)
                }
            }.toMap(),
        )
    }
    val statusAndCount = rememberCatalogEntrySummary(entry, appState, entryInstall.entryAvailable)
    val colors = MiuixTheme.colorScheme
    AppSectionCard(topSpace = 4.dp) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SystemAppIcon(state = appState, size = 48.dp)
            Column(modifier = Modifier.weight(1f).padding(start = 14.dp)) {
                MiuixText(
                    text = stringResource(entry.titleRes),
                    style = MiuixTheme.textStyles.main,
                    color = colors.onSurface,
                )
                MiuixText(
                    text = statusAndCount,
                    style = MiuixTheme.textStyles.body2,
                    color = colors.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 2.dp),
                )
                if (missingPackages.isNotEmpty()) {
                    MiuixText(
                        text = if (missingComponentNames.isEmpty()) {
                            stringResource(R.string.catalog_app_partial_missing_short)
                        } else {
                            stringResource(
                                R.string.catalog_app_partial_missing,
                                missingComponentNames.joinToString("、"),
                            )
                        },
                        style = MiuixTheme.textStyles.body2,
                        color = colors.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun rememberCatalogEntrySummary(
    entry: CatalogAppSearchEntry?,
    state: SystemAppState,
    entryAvailable: Boolean,
): String {
    val scope = XposedServiceManager.scope
    val activated = XposedServiceManager.isActivated
    val requiredScopes = entry?.scopePackages.orEmpty()
    val scopeMissing = activated && requiredScopes.isNotEmpty() &&
        !HookStatusTargets.isScopeGranted(requiredScopes, scope)
    val hostInstalled = !state.loading && state.installed
    val featureCount = entry?.featureCount ?: 0
    val summaryText = entry?.summaryRes?.takeIf { it != 0 }?.let { stringResource(it) }
    return resolveHomeEntrySummary(
        loading = state.loading,
        hostInstalled = hostInstalled,
        entryAvailable = entryAvailable,
        scopeMissing = scopeMissing,
        featureCount = featureCount,
        summaryText = summaryText,
        checkingText = stringResource(R.string.catalog_app_status_checking),
        installedText = stringResource(R.string.catalog_app_status_installed),
        partialText = stringResource(R.string.catalog_app_partial_available),
        notInstalledText = stringResource(R.string.catalog_app_not_installed),
        scopeMissingText = stringResource(R.string.catalog_scope_not_granted),
        featureCountText = stringResource(R.string.catalog_app_feature_count, featureCount),
    )
}

@Composable
internal fun SystemAppRowContent(
    row: CatalogAppRow,
    entry: CatalogAppSearchEntry?,
    state: SystemAppState,
    entryEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val openInHost = LocalOpenAppSubPage.current
    val summary = rememberCatalogEntrySummary(entry, state, entryEnabled)

    AppArrowPreference(
        title = stringResource(row.titleRes),
        summary = summary,
        enabled = entryEnabled,
        startAction = { SystemAppIcon(state = state, size = 40.dp) },
        onClick = {
            if (entryEnabled) {
                openCatalogDestination(
                    context = context,
                    openInHost = openInHost,
                    destination = CatalogDestination(row.pageId),
                )
            }
        },
    )
}

@Composable
private fun rememberScopeShortName(packageName: String): String {
    if (packageName == "system" || packageName == "android") {
        return stringResource(R.string.scope_system_framework_name)
    }
    shortPackageNameRes(packageName)?.let { return stringResource(it) }
    val state = rememberSystemAppState(packageName)
    return state.label.ifBlank { stringResource(R.string.catalog_app_status_checking) }
}

/** 仅在模块已激活且必要作用域缺失时展开：申请按钮只请求当前缺失的必要作用域。 */
@Composable
private fun CatalogScopePrompt(packages: List<String>) {
    val context = LocalContext.current
    val openInHost = LocalOpenAppSubPage.current
    val scope = XposedServiceManager.scope
    val activated = XposedServiceManager.isActivated
    LaunchedEffect(Unit) {
        if (XposedServiceManager.isActivated) XposedServiceManager.refreshScope()
    }
    val missingPackages = remember(scope, activated, packages) {
        if (!activated) emptyList() else HookStatusTargets.missingScopePackages(packages, scope)
    }
    val missingNames = missingPackages.map { pkg -> rememberScopeShortName(pkg) }.joinToString("、")

    AnimatedVisibility(
        visible = activated && missingPackages.isNotEmpty(),
        enter = expandVertically(animationSpec = MiuixExpandSpec),
        exit = shrinkVertically(animationSpec = MiuixExpandSpec),
    ) {
        AppSectionCard(topSpace = 12.dp) {
            AppArrowPreference(
                title = stringResource(R.string.catalog_scope_not_granted),
                summary = missingNames.ifBlank { null },
                enabled = activated && missingPackages.isNotEmpty(),
                onClick = {
                    if (!activated || missingPackages.isEmpty()) return@AppArrowPreference
                    XposedServiceManager.ensureScope(missingPackages) { result ->
                        Toast.makeText(context, scopeRequestToastText(context, result), Toast.LENGTH_SHORT).show()
                    }
                },
            )
            AppArrowPreference(
                title = stringResource(R.string.catalog_scope_open_list),
                onClick = {
                    openAppSubPage(context, openInHost, AppSubPage.Scope)
                },
            )
        }
    }
}

@Composable
private fun OpenCrossDeviceSettingsAction() {
    val context = LocalContext.current
    AppTopAppBarIconAction(
        onClick = {
            val intent = Intent().apply {
                setClassName(CROSS_DEVICE_SETTINGS_PACKAGE, CROSS_DEVICE_SETTINGS_PROXY_ACTIVITY)
                putExtra(ConnectKeys.EXTRA_OPEN_NOTIFICATION_SETTINGS, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(intent)
            } catch (_: RuntimeException) {
            }
        },
    ) {
        Icon(
            imageVector = SettingsOutlineIcon,
            contentDescription = stringResource(R.string.device_connect_open_settings),
            tint = MiuixTheme.colorScheme.onSurface,
        )
    }
}

private const val CROSS_DEVICE_SETTINGS_PACKAGE = "com.milink.service"
private const val CROSS_DEVICE_SETTINGS_PROXY_ACTIVITY = "com.milink.ui.setting.SettingActivity"
