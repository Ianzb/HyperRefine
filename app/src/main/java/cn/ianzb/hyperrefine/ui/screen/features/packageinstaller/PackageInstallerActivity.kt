package cn.ianzb.hyperrefine.ui.screen.features.packageinstaller

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.packageinstaller.PackageInstallerKeys
import cn.ianzb.hyperrefine.ui.component.QuickActionsAction
import cn.ianzb.hyperrefine.ui.component.pref.HookOptionView
import cn.ianzb.hyperrefine.ui.component.pref.HookSection
import cn.ianzb.hyperrefine.ui.component.pref.HookSectionCard
import cn.ianzb.hyperrefine.ui.component.pref.SearchLandingLazyColumn
import cn.ianzb.hyperrefine.ui.component.pref.searchSectionItem
import cn.ianzb.hyperrefine.ui.screen.features.featureSpec
import cn.ianzb.hyperrefine.ui.screen.subpage.BaseSubPageActivity
import cn.ianzb.hyperrefine.ui.util.LocalSubPageScrollBehavior
import cn.ianzb.hyperrefine.ui.util.pageScrollModifiers
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.Text as MiuixText

class PackageInstallerActivity : BaseSubPageActivity() {

    override val titleRes: Int = R.string.package_installer_title

    override val topBarActions: @Composable () -> Unit = PackageInstallerActions

    @Composable
    override fun SubPageContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
        PackageInstallerContent(contentPadding)
    }
}

internal val PackageInstallerActions: @Composable () -> Unit = { QuickActionsAction(listOf(PackageInstallerKeys.PACKAGE_NAME)) }

@Composable
internal fun PackageInstallerContent(contentPadding: PaddingValues) {
    val scrollBehavior = LocalSubPageScrollBehavior.current
    val sections = listOf(
        HookSection(
            titleRes = R.string.installer_section_prompts,
            specs = listOf(
                featureSpec(PackageInstallerKeys.DISABLE_ADS),
                featureSpec(PackageInstallerKeys.DISABLE_GUARD),
            ),
        ),
        HookSection(
            titleRes = R.string.installer_section_checks,
            specs = listOf(
                featureSpec(PackageInstallerKeys.DISABLE_RISK),
                featureSpec(PackageInstallerKeys.DISABLE_FREQUENT_CHECK),
            ),
        ),
        HookSection(
            titleRes = R.string.installer_section_network,
            specs = listOf(
                featureSpec(PackageInstallerKeys.BLOCK_CLOUD),
                featureSpec(PackageInstallerKeys.BLOCK_UPLOAD),
            ),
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
        sections.forEach { section ->
            searchSectionItem(section) {
                HookSectionCard(section) {
                    section.specs.forEach { HookOptionView(it) }
                }
            }
        }
        item(key = "installer_status") { InstallerDiagnosticCard() }
        item(key = "installer_footer_hint") {
            MiuixText(
                text = stringResource(R.string.installer_footer_hint),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.footnote2,
                modifier = Modifier.padding(horizontal = 28.dp).padding(bottom = 16.dp),
            )
        }
    }
}
