package cn.ianzb.hyperrefine.ui.screen.features

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import cn.ianzb.hyperrefine.hook.connect.ConnectKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.ui.component.AppArrowPreference
import cn.ianzb.hyperrefine.ui.component.AppSectionCard
import cn.ianzb.hyperrefine.ui.component.AppTopAppBarIconAction
import cn.ianzb.hyperrefine.ui.component.QuickActionsAction
import cn.ianzb.hyperrefine.ui.component.SubPageScaffold
import cn.ianzb.hyperrefine.ui.component.pref.HookOptionView
import cn.ianzb.hyperrefine.ui.component.pref.HookSection
import cn.ianzb.hyperrefine.ui.component.pref.HookSectionCard
import cn.ianzb.hyperrefine.ui.component.pref.LocalOptionAvailability
import cn.ianzb.hyperrefine.ui.component.pref.LocalOptionUnavailableReason
import cn.ianzb.hyperrefine.ui.component.pref.LocalSearchTarget
import cn.ianzb.hyperrefine.ui.component.pref.SEARCH_TARGET_EXTRA
import cn.ianzb.hyperrefine.ui.component.pref.normalizeSearchTarget
import cn.ianzb.hyperrefine.ui.component.pref.SearchLandingLazyColumn
import cn.ianzb.hyperrefine.ui.component.pref.searchSectionItem
import cn.ianzb.hyperrefine.ui.icons.SettingsOutlineIcon
import cn.ianzb.hyperrefine.ui.screen.subpage.LocalOpenAppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.openCatalogDestination
import cn.ianzb.hyperrefine.ui.theme.AppTheme
import cn.ianzb.hyperrefine.ui.util.LocalSubPageScrollBehavior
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
        CatalogPageKind.SYSTEM_APPS -> SystemAppsPageContent(contentPadding)
        CatalogPageKind.NETWORK_ICONS -> NetworkIconsCatalogContent(contentPadding)
        CatalogPageKind.ICON_SETTINGS -> IconSettingsContent(catalogIconId(argument), contentPadding)
        CatalogPageKind.CAPSULE -> CapsuleContent(contentPadding)
        CatalogPageKind.APP_FONT -> AppFontContent(contentPadding)
        CatalogPageKind.IME -> ImeContent(contentPadding)
        CatalogPageKind.PERCENT_CC_VOLUME -> PercentStyleContent(PercentLocation.CC_VOLUME, contentPadding)
        CatalogPageKind.PERCENT_CC_BRIGHTNESS -> PercentStyleContent(PercentLocation.CC_BRIGHTNESS, contentPadding)
        CatalogPageKind.PERCENT_SIDE_VOLUME -> PercentStyleContent(PercentLocation.SIDE_VOLUME, contentPadding)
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
    val appEntry = remember(page.id) {
        FeatureCatalog.appSearchEntry(page.id)
    }
    val trackedPackages = remember(page.id) {
        FeatureCatalog.pageTrackingPackages(page.id)
    }
    val componentPackages = remember(page.id) {
        page.sections.mapNotNull { it.componentPackage }.distinct()
    }
    val componentTitleResByPackage = remember(page.id) {
        buildMap {
            page.sections.forEach { section ->
                val packageName = section.componentPackage?.takeIf { it.isNotBlank() } ?: return@forEach
                if (section.titleRes != 0 && packageName !in this) {
                    put(packageName, section.titleRes)
                }
            }
        }
    }
    SystemAppInstallRefresh(trackedPackages)

    SearchLandingLazyColumn(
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
        if (appEntry != null) {
            item(key = "app_detail") {
                SystemAppDetailCard(appEntry, componentPackages, componentTitleResByPackage)
            }
        }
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
            searchSectionItem(section) {
                CatalogSectionCard(
                    section = section,
                    onArrowClick = { spec ->
                        FeatureCatalog.destinationFor(spec.key)?.let { destination ->
                            openCatalogDestination(context, openInHost, destination)
                        }
                    },
                )
            }
        }
    }
}

@Composable
internal fun CatalogSectionCard(
    section: HookSection,
    onArrowClick: (OptionSpec) -> Unit,
) {
    HookSectionCard(section) {
        section.specs.forEach { spec ->
            CatalogOptionAvailabilityScope(spec) {
                HookOptionView(
                    spec = spec,
                    onArrowClick = { onArrowClick(spec) },
                    isRelatedJump = section.isRelatedJump,
                )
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

@Composable
private fun SystemAppDetailCard(
    entry: CatalogAppSearchEntry,
    componentPackages: List<String>,
    componentTitleResByPackage: Map<String, Int>,
) {
    val appState = rememberAppInstallState(
        packages = entry.availabilityPackages,
        preferredIconPackage = entry.iconPackage,
    )
    val statusPackages = remember(entry, componentPackages) {
        realTargetPackages(componentPackages + entry.packageNames + entry.availabilityPackages)
    }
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
    val statusAndCount = catalogAppStatusSummary(
        loading = appState.loading,
        installed = appState.installed,
        gatePackages = entry.gateAvailabilityPackages,
        featureCount = entry.featureCount,
    )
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
private fun catalogAppStatusSummary(
    loading: Boolean,
    installed: Boolean,
    gatePackages: List<String>,
    featureCount: Int,
): String {
    val hostInstalled = !loading && installed
    val entryAvailable = pageEntryInstallEnabled(gatePackages, hostInstalled)
    val status = stringResource(catalogAppStatusTextRes(loading, hostInstalled, entryAvailable))
    return listOf(status, stringResource(R.string.catalog_app_feature_count, featureCount)).joinToString(" · ")
}

@Composable
private fun SystemAppsPageContent(contentPadding: PaddingValues) {
    val page = FeatureCatalog[KEY_SYSTEM_APPS] ?: return
    val scrollBehavior = LocalSubPageScrollBehavior.current
    val listState = rememberLazyListState()
    val groups = remember(page.id) {
        page.appGroups.map { group ->
            group to HookSection(titleRes = group.titleRes, specs = emptyList())
        }
    }
    val packages = remember(page.id) {
        FeatureCatalog.appTrackingPackages
    }
    SystemAppInstallRefresh(packages)

    SearchLandingLazyColumn(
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
        groups.forEach { (group, section) ->
            searchSectionItem(section) {
                HookSectionCard(section) {
                    group.rows.forEach { row -> SystemAppRow(row) }
                }
            }
        }
    }
}

@Composable
private fun SystemAppRow(row: CatalogAppRow) {
    val context = LocalContext.current
    val openInHost = LocalOpenAppSubPage.current
    val entry = remember(row.pageId) { FeatureCatalog.appSearchEntry(row.pageId) }
    val state = rememberAppInstallState(
        packages = remember(row.pageId) { entry?.availabilityPackages.orEmpty() },
        preferredIconPackage = row.iconPackage,
    )
    val hostInstalled = !state.loading && state.installed
    val entryEnabled = pageEntryInstallEnabled(entry?.gateAvailabilityPackages.orEmpty(), hostInstalled)
    val featureCount = remember(row.pageId) { FeatureCatalog.featureCountByPage[row.pageId] ?: 0 }
    val summary = catalogAppStatusSummary(
        loading = state.loading,
        installed = state.installed,
        gatePackages = entry?.gateAvailabilityPackages.orEmpty(),
        featureCount = featureCount,
    )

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
