package cn.ianzb.hyperrefine.ui.component.pref

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.prefs.DependencyRequirement
import cn.ianzb.hyperrefine.prefs.OptionRegistry
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.ui.screen.features.CatalogDestination
import cn.ianzb.hyperrefine.ui.screen.features.FeatureCatalog
import cn.ianzb.hyperrefine.ui.screen.subpage.LocalOpenAppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.openCatalogDestination
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal data class CrossPageDependency(
    @StringRes val titleRes: Int,
    val requirement: DependencyRequirement,
    val destination: CatalogDestination,
)

/**
 * 前置条件位于其他页面时返回可跳转提示；同页依赖仍由灰显表达，不重复展示。
 */
@Composable
internal fun rememberCrossPageDependency(spec: OptionSpec): CrossPageDependency? {
    val issue = rememberDependencyIssue(spec) ?: return null
    val owner = FeatureCatalog.ownerOf(spec.key) ?: return null
    val dependencyOwner = FeatureCatalog.ownerOf(issue.dependencyKey) ?: return null
    if (owner.id == dependencyOwner.id) return null
    val dependencySpec = OptionRegistry.find(issue.dependencyKey) ?: return null
    val destination = FeatureCatalog.destinationFor(issue.dependencyKey) ?: return null
    return CrossPageDependency(
        titleRes = dependencySpec.titleRes,
        requirement = issue,
        destination = destination,
    )
}

@Composable
internal fun HookDependencyHint(
    dependency: CrossPageDependency?,
    modifier: Modifier = Modifier,
) {
    if (dependency == null) return
    val context = LocalContext.current
    val openInHost = LocalOpenAppSubPage.current
    val title = stringResource(dependency.titleRes)
    val text = when {
        dependency.requirement.dependsOnValues.isNotEmpty() ->
            stringResource(R.string.option_dependency_set_first, title)
        !dependency.requirement.dependsOnValue ->
            stringResource(R.string.option_dependency_disable_first, title)
        else -> stringResource(R.string.option_dependency_enable_first, title)
    }
    val colors = MiuixTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable { openCatalogDestination(context, openInHost, dependency.destination) }
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MiuixText(
            text = text,
            style = MiuixTheme.textStyles.footnote2,
            color = colors.primary,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.width(2.dp))
        Icon(
            imageVector = MiuixIcons.Symbol.ChevronForward.toImageVector(),
            contentDescription = null,
            modifier = Modifier.size(12.dp),
            tint = colors.primary,
        )
    }
}
