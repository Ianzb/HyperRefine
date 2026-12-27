package cn.ianzb.hyperrefine.ui.screen.features

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import cn.ianzb.hyperrefine.ui.component.pref.HookSection
import cn.ianzb.hyperrefine.ui.component.pref.SearchLandingLazyColumn
import cn.ianzb.hyperrefine.ui.screen.subpage.LocalOpenAppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.openCatalogDestination
import cn.ianzb.hyperrefine.ui.util.LocalSubPageScrollBehavior
import cn.ianzb.hyperrefine.ui.util.pageScrollModifiers

@Composable
internal fun PercentStyleContent(location: String, contentPadding: PaddingValues) {
    val context = LocalContext.current
    val openInHost = LocalOpenAppSubPage.current
    val pageId = PercentLocation.entryKey(location)
    val scrollBehavior = LocalSubPageScrollBehavior.current

    val sections = remember(pageId) {
        FeatureCatalog[pageId]?.sections.orEmpty().map { section ->
            HookSection(
                titleRes = section.titleRes,
                specs = section.specs,
                isRelatedJump = section.isRelatedJump,
            )
        }
    }
    val trackingPackages = remember(pageId) { FeatureCatalog.pageTrackingPackages(pageId) }
    SystemAppInstallRefresh(trackingPackages)

    val listState = rememberLazyListState()
    SearchLandingLazyColumn(
        sections = sections,
        scrollBehavior = scrollBehavior,
        state = listState,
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
        catalogPageHeaderItems(pageId)
        // 规范：依赖百分比总开关的样式项始终显示，未开启时禁用灰显（不隐藏）。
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
