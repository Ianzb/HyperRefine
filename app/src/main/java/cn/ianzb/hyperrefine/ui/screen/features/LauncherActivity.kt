package cn.ianzb.hyperrefine.ui.screen.features

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.home.HomeKeys
import cn.ianzb.hyperrefine.ui.component.QuickActionsAction
import cn.ianzb.hyperrefine.ui.component.pref.HookOptionView
import cn.ianzb.hyperrefine.ui.component.pref.HookSection
import cn.ianzb.hyperrefine.ui.component.pref.HookSectionCard
import cn.ianzb.hyperrefine.ui.component.pref.SearchLandingLazyColumn
import cn.ianzb.hyperrefine.ui.component.pref.searchSectionItem
import cn.ianzb.hyperrefine.ui.screen.subpage.BaseSubPageActivity
import cn.ianzb.hyperrefine.ui.util.LocalSubPageScrollBehavior
import cn.ianzb.hyperrefine.ui.util.pageScrollModifiers

/**
 * 「桌面」（`com.miui.home`）二级页。
 *
 * - 最近任务：隐藏侧边菜单的妙享中心按钮
 */
class LauncherActivity : BaseSubPageActivity() {

    override val titleRes: Int = R.string.feature_launcher

    override val topBarActions: @Composable () -> Unit = LauncherActions

    @Composable
    override fun SubPageContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
        LauncherContent(isBlurEnabled, contentPadding)
    }
}

internal val LauncherActions: @Composable () -> Unit = { QuickActionsAction(listOf(HomeKeys.TARGET_PACKAGE)) }

@Composable
internal fun LauncherContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
    val scrollBehavior = LocalSubPageScrollBehavior.current
    val recentsSection = HookSection(
        titleRes = R.string.section_launcher_recents,
        specs = listOf(
            featureSpec(HomeKeys.HIDE_RECENTS_WORLD_CIRCULATE),
        ),
    )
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
        searchSectionItem(recentsSection) {
            HookSectionCard(recentsSection) {
                recentsSection.specs.forEach { HookOptionView(it) }
            }
        }
    }
}
