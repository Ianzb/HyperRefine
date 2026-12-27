package cn.ianzb.hyperrefine.ui.screen.features

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.intentresolver.IntentResolverKeys
import cn.ianzb.hyperrefine.hook.intentresolver.ShareTargetRuleCodec
import cn.ianzb.hyperrefine.hook.intentresolver.ShareTargetRuleCodec.SelectionError
import cn.ianzb.hyperrefine.prefs.ConfigState
import cn.ianzb.hyperrefine.ui.component.AppArrowPreference
import cn.ianzb.hyperrefine.ui.component.AppDialog
import cn.ianzb.hyperrefine.ui.component.AppDialogButton
import cn.ianzb.hyperrefine.ui.component.AppDialogButtonRow
import cn.ianzb.hyperrefine.ui.component.AppSectionCard
import cn.ianzb.hyperrefine.ui.component.pref.AppPickerContract
import cn.ianzb.hyperrefine.ui.component.pref.AppPickerRequest
import cn.ianzb.hyperrefine.ui.component.pref.HookSection
import cn.ianzb.hyperrefine.ui.component.pref.HookSectionCard
import cn.ianzb.hyperrefine.ui.component.pref.SearchLandingLazyColumn
import cn.ianzb.hyperrefine.ui.util.LocalSubPageScrollBehavior
import cn.ianzb.hyperrefine.ui.util.pageScrollModifiers
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.Text as MiuixText

private data class ShareRuleDialogState(
    val packageName: String,
    val originalPackage: String?,
    val initialIndex: Int,
)

private data class ShareAppDisplay(
    val installed: Boolean,
    val label: String,
    val icon: ImageBitmap?,
)

@Composable
internal fun ShareTargetRulesContent(contentPadding: PaddingValues) {
    val scrollBehavior = LocalSubPageScrollBehavior.current
    val listState = rememberLazyListState()
    val raw = ConfigState.string(IntentResolverKeys.RERANK_MAP, "")
    val rules = remember(raw) { ShareTargetRuleCodec.parse(raw) }
    var dialogState by remember { mutableStateOf<ShareRuleDialogState?>(null) }
    var deleteTarget by remember { mutableStateOf<String?>(null) }

    fun persist(newRules: List<ShareTargetRuleCodec.Rule>) {
        ConfigState.set(IntentResolverKeys.RERANK_MAP, ShareTargetRuleCodec.encode(newRules))
    }

    val picker = rememberLauncherForActivityResult(remember { AppPickerContract() }) { packages ->
        val packageName = packages?.firstOrNull() ?: return@rememberLauncherForActivityResult
        val current = ShareTargetRuleCodec.parse(ConfigState.string(IntentResolverKeys.RERANK_MAP, ""))
        if (current.size >= ShareTargetRuleCodec.MAX_RULES) return@rememberLauncherForActivityResult
        if (current.any { it.packageName == packageName }) return@rememberLauncherForActivityResult
        val used = current.mapTo(HashSet()) { it.index }
        val defaultIndex = (0..ShareTargetRuleCodec.MAX_INDEX).firstOrNull { it !in used } ?: 0
        dialogState = ShareRuleDialogState(packageName, null, defaultIndex)
    }

    val rulesFull = rules.size >= ShareTargetRuleCodec.MAX_RULES

    val rulesSpec = remember { featureSpec(IntentResolverKeys.RERANK_MAP) }
    val section = remember(rulesSpec) {
        HookSection(
            titleRes = R.string.share_rule_apps,
            specs = listOf(rulesSpec),
        )
    }
    val sections = remember(section) { listOf(section) }

    SearchLandingLazyColumn(
        sections = sections,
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
        catalogPageHeaderItems(KEY_SHARE_TARGET_RULES)
        searchSectionItem(section) { scope ->
            HookSectionCard(section, modifier = scope.sectionModifier, topSpace = 12.dp) {
                AppArrowPreference(
                    title = stringResource(R.string.share_rule_add),
                    summary = when {
                        rules.isEmpty() -> stringResource(R.string.share_rule_empty)
                        rulesFull -> stringResource(R.string.share_rule_full)
                        else -> null
                    },
                    onClick = {
                        if (rules.size >= ShareTargetRuleCodec.MAX_RULES) return@AppArrowPreference
                        picker.launch(
                            AppPickerRequest(
                                multiple = false,
                                launcherOnly = false,
                                excluded = rules.mapTo(HashSet()) { it.packageName },
                                allowEmpty = false,
                                requireQualifiedName = true,
                            ),
                        )
                    },
                    enabled = !rulesFull,
                    modifier = scope.cardModifier(rulesSpec),
                )
            }
        }
        rules.forEach { rule ->
            searchSectionItem(section) { _ ->
                key(rule.packageName) {
                    ShareRuleRowCard(
                        rule = rule,
                        onEdit = {
                            dialogState = ShareRuleDialogState(
                                rule.packageName,
                                rule.packageName,
                                rule.index,
                            )
                        },
                        onDelete = { deleteTarget = rule.packageName },
                    )
                }
            }
        }
    }

    dialogState?.let { state ->
        key(state) {
            ShareRuleDialog(
                state = state,
                rules = rules,
                onDismiss = { dialogState = null },
                onConfirm = { newRule ->
                    val current = ShareTargetRuleCodec.parse(
                        ConfigState.string(IntentResolverKeys.RERANK_MAP, ""),
                    )
                    val updated = if (state.originalPackage == null) {
                        current + newRule
                    } else {
                        current.map { if (it.packageName == state.originalPackage) newRule else it }
                    }
                    persist(updated)
                    dialogState = null
                },
            )
        }
    }

    deleteTarget?.let { packageName ->
        val display = rememberShareAppDisplay(packageName)
        val appLabel = shareAppTitle(display, packageName)
        AppDialog(
            show = true,
            title = stringResource(R.string.share_rule_delete_title),
            summary = stringResource(R.string.share_rule_delete_message, appLabel),
            onDismissRequest = { deleteTarget = null },
        ) {
            AppDialogButtonRow {
                AppDialogButton(
                    text = stringResource(R.string.action_cancel),
                    onClick = { deleteTarget = null },
                    modifier = Modifier.weight(1f),
                )
                AppDialogButton(
                    text = stringResource(R.string.share_rule_delete_action),
                    onClick = {
                        val current = ShareTargetRuleCodec.parse(
                            ConfigState.string(IntentResolverKeys.RERANK_MAP, ""),
                        )
                        persist(current.filterNot { it.packageName == packageName })
                        deleteTarget = null
                    },
                    modifier = Modifier.weight(1f),
                    destructive = true,
                )
            }
        }
    }
}

@Composable
private fun ShareRuleRowCard(
    rule: ShareTargetRuleCodec.Rule,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val display = rememberShareAppDisplay(rule.packageName)
    val title = shareAppTitle(display, rule.packageName)
    val summary = if (rule.index == ShareTargetRuleCodec.HIDDEN_INDEX) {
        stringResource(R.string.share_rule_hidden)
    } else {
        stringResource(R.string.share_rule_position_value, rule.index)
    }
    AppSectionCard {
        BasicComponent(
            title = title,
            summary = summary,
            onClick = onEdit,
            startAction = display.icon?.let { bitmap ->
                {
                    Icon(
                        bitmap = bitmap,
                        contentDescription = null,
                        tint = Color.Unspecified,
                        modifier = Modifier.size(40.dp),
                    )
                }
            },
            endActions = {
                TextButton(
                    text = stringResource(R.string.share_rule_delete_action),
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(textColor = Color(0xFFDC3545)),
                    minWidth = 0.dp,
                )
            },
        )
    }
}

@Composable
private fun ShareRuleDialog(
    state: ShareRuleDialogState,
    rules: List<ShareTargetRuleCodec.Rule>,
    onDismiss: () -> Unit,
    onConfirm: (ShareTargetRuleCodec.Rule) -> Unit,
) {
    val context = LocalContext.current
    val indexState = rememberTextFieldState(state.initialIndex.toString())
    val indexText = indexState.text.toString()
    val error = ShareTargetRuleCodec.validate(
        rules = rules,
        packageName = state.packageName,
        indexText = indexText,
        originalPackage = state.originalPackage,
    )
    val display = rememberShareAppDisplay(state.packageName)
    val appTitle = shareAppTitle(display, state.packageName)

    AppDialog(
        show = true,
        title = stringResource(R.string.share_rule_dialog_title),
        summary = appTitle,
        onDismissRequest = onDismiss,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            GlassTextField(
                state = indexState,
                label = stringResource(R.string.share_rule_index),
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth(),
            )
            MiuixText(
                text = stringResource(R.string.share_rule_index_hint),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.footnote2,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, start = 4.dp, end = 4.dp),
            )
            if (error != null) {
                MiuixText(
                    text = shareRuleErrorMessage(error, context),
                    color = MiuixTheme.colorScheme.error,
                    style = MiuixTheme.textStyles.footnote2,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp, start = 4.dp, end = 4.dp),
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
                        val index = indexText.trim().toIntOrNull()
                        if (index != null && error == null) {
                            onConfirm(ShareTargetRuleCodec.Rule(state.packageName, index))
                        }
                    },
                    enabled = error == null,
                    modifier = Modifier.weight(1f),
                    primary = true,
                )
            }
        }
    }
}

@Composable
private fun shareRuleErrorMessage(error: SelectionError, context: Context): String = when (error) {
    SelectionError.EmptyPackage -> stringResource(R.string.share_rule_error_empty_pkg)
    SelectionError.InvalidPackage -> stringResource(R.string.share_rule_error_invalid_pkg)
    SelectionError.InvalidIndex -> stringResource(R.string.share_rule_error_invalid_index)
    is SelectionError.PackageExists -> stringResource(R.string.share_rule_error_package_exists)
    is SelectionError.IndexOccupied -> stringResource(
        R.string.share_rule_error_index_occupied,
        error.index,
        sharePackageLabel(context, error.packageName),
    )
    SelectionError.TooMany -> stringResource(R.string.share_rule_error_too_many)
}

private fun sharePackageLabel(context: Context, packageName: String): String {
    val packageManager = context.packageManager
    val info = runCatching { packageManager.getApplicationInfo(packageName, 0) }.getOrNull()
        ?: return context.getString(R.string.share_rule_not_installed, packageName)
    return runCatching { packageManager.getApplicationLabel(info).toString() }.getOrNull()
        ?.takeIf { it.isNotBlank() } ?: packageName
}

@Composable
private fun shareAppTitle(display: ShareAppDisplay, packageName: String): String =
    if (display.installed) {
        display.label
    } else {
        stringResource(R.string.share_rule_not_installed, packageName)
    }

@Composable
private fun rememberShareAppDisplay(packageName: String): ShareAppDisplay {
    val context = LocalContext.current
    val iconSizePx = with(LocalDensity.current) { 40.dp.roundToPx() }
    return remember(context, packageName, iconSizePx) {
        val packageManager = context.packageManager
        val info = runCatching { packageManager.getApplicationInfo(packageName, 0) }.getOrNull()
        val label = info?.let {
            runCatching { packageManager.getApplicationLabel(it).toString() }.getOrNull()
        }?.takeIf { it.isNotBlank() } ?: packageName
        val drawable = info?.let {
            runCatching { packageManager.getApplicationIcon(it) }.getOrNull()
        } ?: runCatching { packageManager.defaultActivityIcon }.getOrNull()
        val icon = drawable?.let {
            runCatching { it.toBitmap(iconSizePx, iconSizePx).asImageBitmap() }.getOrNull()
        }
        ShareAppDisplay(info != null, label, icon)
    }
}
