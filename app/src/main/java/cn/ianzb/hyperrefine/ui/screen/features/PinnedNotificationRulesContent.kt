package cn.ianzb.hyperrefine.ui.screen.features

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
import cn.ianzb.hyperrefine.hook.systemui.notification.NotificationExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.notification.PinnedNotificationRuleCodec
import cn.ianzb.hyperrefine.hook.systemui.notification.PinnedNotificationRuleCodec.SelectionError
import cn.ianzb.hyperrefine.prefs.ConfigState
import cn.ianzb.hyperrefine.ui.component.AppArrowPreference
import cn.ianzb.hyperrefine.ui.component.AppDialog
import cn.ianzb.hyperrefine.ui.component.AppDialogButton
import cn.ianzb.hyperrefine.ui.component.AppDialogButtonRow
import cn.ianzb.hyperrefine.ui.component.AppSectionCard
import cn.ianzb.hyperrefine.ui.component.pref.AppPickerContract
import cn.ianzb.hyperrefine.ui.component.pref.AppPickerRequest
import cn.ianzb.hyperrefine.ui.component.pref.HookOptionView
import cn.ianzb.hyperrefine.ui.component.pref.HookSection
import cn.ianzb.hyperrefine.ui.component.pref.HookSectionCard
import cn.ianzb.hyperrefine.ui.component.pref.SearchLandingLazyColumn
import cn.ianzb.hyperrefine.ui.component.pref.rememberOptionEnabled
import cn.ianzb.hyperrefine.ui.util.LocalSubPageScrollBehavior
import cn.ianzb.hyperrefine.ui.util.pageScrollModifiers
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.Text as MiuixText

private data class PinnedRuleDialogState(
    val packageName: String,
    val originalPackage: String?,
    val initialPriority: Int,
)

private data class PinnedAppDisplay(
    val installed: Boolean,
    val label: String,
    val icon: ImageBitmap?,
)

@Composable
internal fun PinnedNotificationRulesContent(contentPadding: PaddingValues) {
    val scrollBehavior = LocalSubPageScrollBehavior.current
    val listState = rememberLazyListState()
    val raw = ConfigState.string(NotificationExtraKeys.PINNED_APPS_RULES, "")
    val rules = remember(raw) { PinnedNotificationRuleCodec.parse(raw) }
    val enabledSpec = remember { featureSpec(NotificationExtraKeys.PINNED_APPS_ENABLED) }
    val rulesSpec = remember { featureSpec(NotificationExtraKeys.PINNED_APPS_RULES) }
    val rulesEnabled = rememberOptionEnabled(rulesSpec)
    val switchSection = remember(enabledSpec) { HookSection(specs = listOf(enabledSpec)) }
    val listSection = remember(rulesSpec) {
        HookSection(
            titleRes = R.string.ntf_ext_pinned_list,
            specs = listOf(rulesSpec),
        )
    }
    val sections = remember(switchSection, listSection) { listOf(switchSection, listSection) }
    var dialogState by remember { mutableStateOf<PinnedRuleDialogState?>(null) }
    var deleteTarget by remember { mutableStateOf<String?>(null) }

    fun persist(newRules: List<PinnedNotificationRuleCodec.Rule>) {
        ConfigState.set(
            NotificationExtraKeys.PINNED_APPS_RULES,
            PinnedNotificationRuleCodec.encode(newRules),
        )
    }

    val picker = rememberLauncherForActivityResult(remember { AppPickerContract() }) { packages ->
        val packageName = packages?.firstOrNull() ?: return@rememberLauncherForActivityResult
        val current = PinnedNotificationRuleCodec.parse(
            ConfigState.string(NotificationExtraKeys.PINNED_APPS_RULES, ""),
        )
        if (current.size >= PinnedNotificationRuleCodec.MAX_RULES) return@rememberLauncherForActivityResult
        if (current.any { it.packageName == packageName }) return@rememberLauncherForActivityResult
        val defaultPriority = current.maxOfOrNull { it.priority }?.let {
            if (it == Int.MAX_VALUE) it else it + 1
        } ?: 0
        dialogState = PinnedRuleDialogState(packageName, null, defaultPriority)
    }

    val rulesFull = rules.size >= PinnedNotificationRuleCodec.MAX_RULES
    val addEnabled = rulesEnabled && !rulesFull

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
        catalogPageHeaderItems(KEY_PINNED_NOTIFICATION_RULES)
        searchSectionItem(switchSection) { scope ->
            HookSectionCard(switchSection, modifier = scope.sectionModifier, topSpace = 12.dp) {
                CatalogOptionAvailabilityScope(enabledSpec) {
                    HookOptionView(enabledSpec, modifier = scope.cardModifier(enabledSpec))
                }
            }
        }
        searchSectionItem(listSection) { scope ->
            HookSectionCard(listSection, modifier = scope.sectionModifier) {
                AppArrowPreference(
                    title = stringResource(R.string.ntf_ext_pinned_add),
                    summary = when {
                        rules.isEmpty() -> stringResource(R.string.ntf_ext_pinned_empty)
                        rulesFull -> stringResource(R.string.ntf_ext_pinned_full)
                        else -> null
                    },
                    onClick = {
                        if (!addEnabled) return@AppArrowPreference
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
                    enabled = addEnabled,
                    modifier = scope.cardModifier(rulesSpec),
                )
            }
        }
        rules.forEach { rule ->
            searchSectionItem(listSection) { _ ->
                key(rule.packageName) {
                    PinnedRuleRowCard(
                        rule = rule,
                        enabled = rulesEnabled,
                        onEdit = {
                            dialogState = PinnedRuleDialogState(
                                rule.packageName,
                                rule.packageName,
                                rule.priority,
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
            PinnedRuleDialog(
                state = state,
                rules = rules,
                onDismiss = { dialogState = null },
                onConfirm = { newRule ->
                    val current = PinnedNotificationRuleCodec.parse(
                        ConfigState.string(NotificationExtraKeys.PINNED_APPS_RULES, ""),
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
        val display = rememberPinnedAppDisplay(packageName)
        val appLabel = pinnedAppTitle(display, packageName)
        AppDialog(
            show = true,
            title = stringResource(R.string.ntf_ext_pinned_delete_title),
            summary = stringResource(R.string.ntf_ext_pinned_delete_message, appLabel),
            onDismissRequest = { deleteTarget = null },
        ) {
            AppDialogButtonRow {
                AppDialogButton(
                    text = stringResource(R.string.action_cancel),
                    onClick = { deleteTarget = null },
                    modifier = Modifier.weight(1f),
                )
                AppDialogButton(
                    text = stringResource(R.string.ntf_ext_pinned_delete_action),
                    onClick = {
                        val current = PinnedNotificationRuleCodec.parse(
                            ConfigState.string(NotificationExtraKeys.PINNED_APPS_RULES, ""),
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
private fun PinnedRuleRowCard(
    rule: PinnedNotificationRuleCodec.Rule,
    enabled: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val display = rememberPinnedAppDisplay(rule.packageName)
    AppSectionCard {
        BasicComponent(
            title = pinnedAppTitle(display, rule.packageName),
            summary = stringResource(R.string.ntf_ext_pinned_priority_value, rule.priority),
            onClick = onEdit,
            enabled = enabled,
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
                    text = stringResource(R.string.ntf_ext_pinned_delete_action),
                    onClick = onDelete,
                    enabled = enabled,
                    colors = ButtonDefaults.textButtonColors(textColor = Color(0xFFDC3545)),
                    minWidth = 0.dp,
                )
            },
        )
    }
}

@Composable
private fun PinnedRuleDialog(
    state: PinnedRuleDialogState,
    rules: List<PinnedNotificationRuleCodec.Rule>,
    onDismiss: () -> Unit,
    onConfirm: (PinnedNotificationRuleCodec.Rule) -> Unit,
) {
    val priorityState = rememberTextFieldState(state.initialPriority.toString())
    val priorityText = priorityState.text.toString()
    val error = PinnedNotificationRuleCodec.validate(
        rules = rules,
        packageName = state.packageName,
        priorityText = priorityText,
        originalPackage = state.originalPackage,
    )
    val display = rememberPinnedAppDisplay(state.packageName)

    AppDialog(
        show = true,
        title = stringResource(R.string.ntf_ext_pinned_dialog_title),
        summary = pinnedAppTitle(display, state.packageName),
        onDismissRequest = onDismiss,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            GlassTextField(
                state = priorityState,
                label = stringResource(R.string.ntf_ext_pinned_priority),
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth(),
            )
            MiuixText(
                text = stringResource(R.string.ntf_ext_pinned_priority_hint),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.footnote2,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, start = 4.dp, end = 4.dp),
            )
            if (error != null) {
                MiuixText(
                    text = pinnedRuleErrorMessage(error),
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
                        val priority = priorityText.trim().toIntOrNull()
                        if (priority != null && error == null) {
                            onConfirm(PinnedNotificationRuleCodec.Rule(state.packageName, priority))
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
private fun pinnedRuleErrorMessage(error: SelectionError): String = when (error) {
    SelectionError.EmptyPackage -> stringResource(R.string.ntf_ext_pinned_error_empty_pkg)
    SelectionError.InvalidPackage -> stringResource(R.string.ntf_ext_pinned_error_invalid_pkg)
    SelectionError.InvalidPriority -> stringResource(R.string.ntf_ext_pinned_error_invalid_priority)
    is SelectionError.PackageExists -> stringResource(R.string.ntf_ext_pinned_error_exists)
    SelectionError.TooMany -> stringResource(R.string.ntf_ext_pinned_error_too_many)
}

@Composable
private fun pinnedAppTitle(display: PinnedAppDisplay, packageName: String): String =
    if (display.installed) {
        display.label
    } else {
        stringResource(R.string.ntf_ext_pinned_not_installed, packageName)
    }

@Composable
private fun rememberPinnedAppDisplay(packageName: String): PinnedAppDisplay {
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
        PinnedAppDisplay(info != null, label, icon)
    }
}
