package cn.ianzb.hyperrefine.ui.screen.features

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.misound.AppVolumeKeys
import cn.ianzb.hyperrefine.ui.component.pref.HookOptionView
import cn.ianzb.hyperrefine.ui.component.pref.HookSection
import cn.ianzb.hyperrefine.ui.component.pref.HookSectionCard
import cn.ianzb.hyperrefine.ui.component.pref.SearchLandingLazyColumn
import cn.ianzb.hyperrefine.ui.component.pref.searchSectionItem
import cn.ianzb.hyperrefine.ui.util.LocalSubPageScrollBehavior
import cn.ianzb.hyperrefine.ui.util.pageScrollModifiers

@Composable
internal fun PercentStyleContent(location: String, contentPadding: PaddingValues) {
    val masterKey = PercentLocation.masterKey(location)
    val scrollBehavior = LocalSubPageScrollBehavior.current

    val sections = buildList {
        if (location == PercentLocation.SIDE_VOLUME) {
            add(
                HookSection(
                    titleRes = R.string.percent_display_section,
                    specs = listOf(
                        featureSpec(masterKey),
                        featureSpec(SIDE_INSIDE_KEY),
                        featureSpec(SIDE_LONGPRESS_KEY),
                    ),
                ),
            )
            add(
                HookSection(
                    titleRes = R.string.percent_style_section,
                    specs = listOf(
                        featureSpec("${location}_font_size"),
                        featureSpec("${location}_font_weight"),
                        featureSpec("${location}_follow_icon"),
                        featureSpec(PercentLocation.positionKey(location)),
                    ),
                ),
            )
            add(
                HookSection(
                    titleRes = R.string.side_volume_section_ringer,
                    specs = listOf(featureSpec(AppVolumeKeys.HIDE_RINGER)),
                ),
            )
            add(
                HookSection(
                    titleRes = R.string.side_volume_section_dnd,
                    specs = listOf(featureSpec(AppVolumeKeys.HIDE_DND)),
                ),
            )
        } else {
            add(
                HookSection(
                    titleRes = R.string.percent_display_section,
                    specs = listOf(
                        featureSpec(masterKey),
                        featureSpec("${location}_font_size"),
                        featureSpec("${location}_font_weight"),
                        featureSpec("${location}_follow_icon"),
                        featureSpec(PercentLocation.positionKey(location)),
                    ),
                ),
            )
        }
    }

    val listState = rememberLazyListState()
    SearchLandingLazyColumn(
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
        // 规范：依赖百分比总开关的样式项始终显示，未开启时禁用灰显（不隐藏）。
        sections.forEach { section ->
            searchSectionItem(section) {
                HookSectionCard(section) {
                    section.specs.forEach { HookOptionView(it) }
                }
            }
        }
    }
}
