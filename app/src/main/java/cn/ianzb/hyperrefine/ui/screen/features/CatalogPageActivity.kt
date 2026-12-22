package cn.ianzb.hyperrefine.ui.screen.features

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import cn.ianzb.hyperrefine.AppSettings
import cn.ianzb.hyperrefine.LocaleHelper
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.connect.ConnectKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarKeys
import cn.ianzb.hyperrefine.ui.component.AppArrowPreference
import cn.ianzb.hyperrefine.ui.component.AppTopAppBarIconAction
import cn.ianzb.hyperrefine.ui.component.QuickActionsAction
import cn.ianzb.hyperrefine.ui.component.SubPageScaffold
import cn.ianzb.hyperrefine.ui.component.pref.HookOptionView
import cn.ianzb.hyperrefine.ui.component.pref.HookSection
import cn.ianzb.hyperrefine.ui.component.pref.HookSectionCard
import cn.ianzb.hyperrefine.ui.component.pref.LocalSearchTarget
import cn.ianzb.hyperrefine.ui.component.pref.SEARCH_TARGET_EXTRA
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
        val searchTarget = intent.getStringExtra(SEARCH_TARGET_EXTRA)

        setContent {
            AppTheme(themeMode = themeMode, monetColor = settings.monetColor) {
                val page = remember(pageId) { FeatureCatalog[pageId] }
                if (page == null) {
                    finish()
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
        CompositionLocalProvider(LocalSearchTarget provides searchTarget) {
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
        page.sections.map { CatalogSection ->
            HookSection(titleRes = CatalogSection.titleRes, specs = CatalogSection.specs)
        }
    }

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
        sections.forEach { section ->
            searchSectionItem(section) {
                HookSectionCard(section) {
                    section.specs.forEach { spec ->
                        HookOptionView(
                            spec = spec,
                            onArrowClick = {
                                FeatureCatalog.destinationFor(spec.key)?.let { destination ->
                                    openCatalogDestination(context, openInHost, destination)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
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
    val packageName = row.iconPackage
    val app = remember(context, packageName) { loadApp(context, packageName) }
    val installed = app.installed
    val summary = if (installed) {
        packageName
    } else {
        "$packageName · ${stringResource(R.string.catalog_app_not_installed)}"
    }
    val disabledTint = MiuixTheme.colorScheme.disabledOnSecondaryVariant

    AppArrowPreference(
        title = stringResource(row.titleRes),
        summary = summary,
        enabled = installed,
        startAction = {
            if (app.icon != null) {
                Icon(
                    bitmap = app.icon,
                    contentDescription = null,
                    tint = Color.Unspecified,
                    modifier = Modifier.size(40.dp),
                )
            } else {
                Box(modifier = Modifier.size(40.dp).alpha(if (installed) 1f else 0.45f)) {
                    Icon(
                        painter = painterResource(android.R.drawable.sym_def_app_icon),
                        contentDescription = null,
                        tint = if (installed) MiuixTheme.colorScheme.onSurface else disabledTint,
                        modifier = Modifier.size(40.dp),
                    )
                }
            }
        },
        onClick = {
            openCatalogDestination(
                context = context,
                openInHost = openInHost,
                destination = CatalogDestination(row.pageId, FeatureCatalog.FIRST_SECTION),
            )
        },
    )
}

private data class LoadedApp(val installed: Boolean, val icon: ImageBitmap?)

private fun loadApp(context: Context, packageName: String): LoadedApp {
    val packageManager = context.packageManager
    val info = runCatching { packageManager.getApplicationInfo(packageName, 0) }.getOrNull()
        ?: return LoadedApp(installed = false, icon = null)
    val icon = runCatching {
        val sizePx = with(context.resources.displayMetrics) { (40f * density).toInt() }.coerceAtLeast(40)
        packageManager.getApplicationIcon(info)
            .toBitmap(sizePx, sizePx)
            .asImageBitmap()
    }.getOrNull()
    return LoadedApp(installed = true, icon = icon)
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
