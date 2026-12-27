package cn.ianzb.hyperrefine.ui.component.pref

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.prefs.ConfigState
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.ui.component.AppArrowPreference
import cn.ianzb.hyperrefine.ui.component.AppDialog
import cn.ianzb.hyperrefine.ui.component.AppDialogButton
import cn.ianzb.hyperrefine.ui.component.AppDialogButtonRow
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.preference.CheckboxLocation
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 多选组合卡片：保留子项独立配置键，摘要展示已选数量与名称。 */
@Composable
fun HookMultiSelectCard(
    spec: OptionSpec,
    modifier: Modifier = Modifier,
) {
    val enabled = rememberOptionEnabled(spec)
    val dependency = rememberCrossPageDependency(spec)
    var showDialog by remember { mutableStateOf(false) }
    val selected = spec.groupSpecs.filter { child ->
        ConfigState.bool(child.key, child.defaultBoolean)
    }
    val summary = multiSelectSummary(selected)

    AppArrowPreference(
        title = stringResource(spec.titleRes),
        summary = rememberOptionSummaryText(summary),
        onClick = { if (enabled) showDialog = true },
        enabled = enabled,
        modifier = modifier,
        bottomAction = dependency?.let { { HookDependencyHint(it) } },
    )
    if (showDialog) {
        MultiSelectDialog(spec = spec, onDismiss = { showDialog = false })
    }
}

@Composable
private fun multiSelectSummary(selected: List<OptionSpec>): String {
    if (selected.isEmpty()) return stringResource(R.string.hook_multi_select_none)
    val names = selected.take(SUMMARY_NAME_LIMIT).map { stringResource(it.titleRes) }.joinToString("、")
    val suffix = if (selected.size > SUMMARY_NAME_LIMIT) stringResource(R.string.hook_multi_select_etc) else ""
    return stringResource(R.string.hook_multi_select_summary, selected.size, names + suffix)
}

@Composable
private fun MultiSelectDialog(
    spec: OptionSpec,
    onDismiss: () -> Unit,
) {
    val initial = remember(spec) {
        spec.groupSpecs.filter { ConfigState.bool(it.key, it.defaultBoolean) }.map { it.key }.toSet()
    }
    var selected by remember(spec) { mutableStateOf(initial) }
    val limitReached = selected.size >= spec.maxSelected

    AppDialog(
        show = true,
        title = stringResource(spec.titleRes),
        summary = spec.summaryRes.takeIf { it != 0 }?.let { stringResource(it) },
        onDismissRequest = onDismiss,
    ) {
        Column(modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
            GlassCard(modifier = Modifier.fillMaxWidth().weight(1f, fill = false)) {
                Column(
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                ) {
                    spec.groupSpecs.forEach { child ->
                        val dependencyEnabled =
                            rememberDependencyEnabled(child) && rememberDeviceScopeEnabled(child)
                        val checked = child.key in selected
                        CheckboxPreference(
                            title = stringResource(child.titleRes),
                            summary = child.summaryRes.takeIf { it != 0 }?.let { stringResource(it) },
                            checked = checked,
                            onCheckedChange = { hide ->
                                selected = if (hide) selected + child.key else selected - child.key
                            },
                            enabled = dependencyEnabled && (!limitReached || checked),
                            checkboxLocation = CheckboxLocation.End,
                        )
                    }
                }
            }
            if (limitReached) {
                MiuixText(
                    text = stringResource(R.string.hook_multi_select_limit_reached),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote2,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            AppDialogButtonRow {
                AppDialogButton(
                    text = stringResource(R.string.action_cancel),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                AppDialogButton(
                    text = stringResource(R.string.action_confirm),
                    onClick = {
                        var changed = false
                        spec.groupSpecs.forEach { child ->
                            val next = child.key in selected
                            if (ConfigState.bool(child.key, child.defaultBoolean) != next) {
                                ConfigState.set(child.key, next)
                                changed = true
                            }
                            if (next) ensureScopeFor(child)
                        }
                        if (changed) ensureScopeFor(spec)
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                    primary = true,
                )
            }
        }
    }
}

private const val SUMMARY_NAME_LIMIT = 3
