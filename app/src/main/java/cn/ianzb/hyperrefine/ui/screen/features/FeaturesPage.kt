package cn.ianzb.hyperrefine.ui.screen.features

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.ui.component.AppLazyPage
import cn.ianzb.hyperrefine.ui.component.AppTopAppBarIconAction
import cn.ianzb.hyperrefine.ui.component.pref.HookSection
import cn.ianzb.hyperrefine.ui.component.pref.HookSectionCard
import cn.ianzb.hyperrefine.xposed.XposedServiceManager
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Filter
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 功能页：按 [FeatureCatalog.homeGroups] 直接平铺 6 个分组（组名仅作分组标题），
 * 各入口以真实应用图标与副标题/状态行展示。
 */
@Composable
fun FeaturesPageView(
    isBlurEnabled: Boolean = true,
    extraBottomPadding: Dp = 0.dp,
    hideUninstalledFeatures: Boolean = false,
    onHideUninstalledFeaturesChange: (Boolean) -> Unit = {},
) {
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()
    val groups = remember { FeatureCatalog.homeGroups }

    SystemAppInstallRefresh(remember { FeatureCatalog.appTrackingPackages })
    LaunchedEffect(Unit) {
        if (XposedServiceManager.isActivated) XposedServiceManager.refreshScope()
    }

    AppLazyPage(
        title = stringResource(R.string.tab_features),
        isBlurEnabled = isBlurEnabled,
        extraBottomPadding = extraBottomPadding,
        listState = listState,
        scrollBehavior = scrollBehavior,
        topBarSearchAction = true,
        topBarActions = {
            AppTopAppBarIconAction(onClick = { onHideUninstalledFeaturesChange(!hideUninstalledFeatures) }) {
                Icon(
                    imageVector = MiuixIcons.Symbol.Filter.toImageVector(),
                    modifier = Modifier.size(28.dp),
                    contentDescription = stringResource(
                        if (hideUninstalledFeatures) R.string.catalog_show_uninstalled
                        else R.string.catalog_hide_uninstalled,
                    ),
                    tint = if (hideUninstalledFeatures) {
                        MiuixTheme.colorScheme.primary
                    } else {
                        MiuixTheme.colorScheme.onSurface
                    },
                )
            }
        },
    ) {
        groups.forEach { group ->
            item(key = group.titleRes) {
                HomeGroupCard(group = group, hideUninstalled = hideUninstalledFeatures)
            }
        }
    }
}

private data class VisibleHomeEntry(
    val row: CatalogAppRow,
    val entry: CatalogAppSearchEntry?,
    val state: SystemAppState,
    val entryEnabled: Boolean,
)

@Composable
private fun HomeGroupCard(group: CatalogHomeGroup, hideUninstalled: Boolean) {
    val visibleRows = mutableListOf<VisibleHomeEntry>()
    group.rows.forEach { row ->
        key(row.pageId) {
            val entry = remember(row.pageId) { FeatureCatalog.appSearchEntry(row.pageId) }
            val state = rememberAppInstallState(
                packages = remember(entry) { entry?.availabilityPackages.orEmpty() },
                preferredIconPackage = row.iconPackage,
            )
            val entryInstall = rememberEntryInstall(
                gatePackages = entry?.gateAvailabilityPackages.orEmpty(),
                availabilityPackages = entry?.availabilityPackages.orEmpty(),
                availabilityState = state,
            )
            if (shouldShowHomeEntry(
                    entryAvailable = entryInstall.entryAvailable,
                    loading = state.loading || entryInstall.loading,
                    hideUninstalled = hideUninstalled,
                )
            ) {
                visibleRows.add(VisibleHomeEntry(row, entry, state, entryInstall.entryAvailable))
            }
        }
    }
    if (visibleRows.isNotEmpty()) {
        HookSectionCard(HookSection(titleRes = group.titleRes, specs = emptyList())) {
            visibleRows.forEach { item ->
                key(item.row.pageId) {
                    SystemAppRowContent(item.row, item.entry, item.state, item.entryEnabled)
                }
            }
        }
    }
}
