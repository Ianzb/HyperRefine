package cn.ianzb.hyperrefine.ui.screen.features

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.ianzb.hyperrefine.ui.component.pref.HookOptionsPage
import cn.ianzb.hyperrefine.ui.component.pref.HookSection
import cn.ianzb.hyperrefine.ui.screen.subpage.LocalOpenAppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.openCatalogDestination

/**
 * 功能页：按 [FeatureCatalog] 渲染系统界面 / 系统功能 / 应用 / 实验性功能四个一级分组。
 */
@Composable
fun FeaturesPageView(
    isBlurEnabled: Boolean = true,
    extraBottomPadding: Dp = 0.dp,
    pendingSearchKey: String? = null,
    onSearchKeyHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    val openInHost = LocalOpenAppSubPage.current
    val sections = remember {
        FeatureCatalog.rootGroups.map { group ->
            HookSection(
                titleRes = group.titleRes,
                specs = group.entryKeys.map(::featureSpec),
            )
        }
    }

    LaunchedEffect(pendingSearchKey) {
        val key = pendingSearchKey ?: return@LaunchedEffect
        val destination = CatalogRuntimeDestinations.find(key) ?: FeatureCatalog.destinationFor(key)
        if (destination != null) openCatalogDestination(context, openInHost, destination)
        onSearchKeyHandled()
    }

    HookOptionsPage(
        title = stringResource(cn.ianzb.hyperrefine.R.string.tab_features),
        sections = sections,
        isBlurEnabled = isBlurEnabled,
        extraBottomPadding = extraBottomPadding,
        showSearch = true,
        registerSearchLabels = false,
        onArrowClick = { spec ->
            FeatureCatalog.destinationFor(spec.key)?.let { destination ->
                openCatalogDestination(context, openInHost, destination)
            }
        },
    )
}
