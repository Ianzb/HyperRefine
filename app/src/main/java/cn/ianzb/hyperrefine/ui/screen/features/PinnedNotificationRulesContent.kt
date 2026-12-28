package cn.ianzb.hyperrefine.ui.screen.features

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.systemui.notification.NotificationExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.notification.PinnedNotificationRuleCodec
import cn.ianzb.hyperrefine.hook.systemui.notification.PinnedNotificationRuleCodec.SelectionError
import cn.ianzb.hyperrefine.prefs.ConfigState
import cn.ianzb.hyperrefine.ui.component.AppArrowPreference
import cn.ianzb.hyperrefine.ui.component.pref.AppPickerContract
import cn.ianzb.hyperrefine.ui.component.pref.HookOptionView
import cn.ianzb.hyperrefine.ui.component.pref.HookSection
import cn.ianzb.hyperrefine.ui.component.pref.HookSectionCard
import cn.ianzb.hyperrefine.ui.component.pref.SearchLandingLazyColumn
import cn.ianzb.hyperrefine.ui.component.pref.rememberOptionEnabled
import cn.ianzb.hyperrefine.ui.util.LocalSubPageScrollBehavior
import cn.ianzb.hyperrefine.ui.util.pageScrollModifiers

@Composable
internal fun PinnedNotificationRulesContent(contentPadding: PaddingValues) {
    val appContext = LocalContext.current.applicationContext
    val scrollBehavior = LocalSubPageScrollBehavior.current
    val listState = rememberLazyListState()
    val raw = ConfigState.string(NotificationExtraKeys.PINNED_APPS_RULES, "")
    val rules = remember(raw) { PinnedNotificationRuleCodec.parse(raw) }
    val rulePackages = remember(rules) { rules.map { it.packageName } }
    SystemAppInstallRefresh(rulePackages)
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
    var dialogState by remember { mutableStateOf<RuleDialogState?>(null) }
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
        // 新选中的应用可能未加载或缓存已过期（卸载 / 更新后重新选择），进入对话框前刷新一次应用信息。
        SystemAppPackages.refresh(appContext, packageName)
        dialogState = RuleDialogState(packageName, null, defaultPriority)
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
                            ruleAppPickerRequest(
                                excluded = rules.mapTo(HashSet()) { it.packageName },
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
                            dialogState = RuleDialogState(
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
        val appState = rememberSystemAppState(packageName)
        RuleDeleteDialog(
            appLabel = ruleAppLabel(
                appState,
                packageName,
                R.string.ntf_ext_pinned_not_installed,
            ),
            titleRes = R.string.ntf_ext_pinned_delete_title,
            messageRes = R.string.ntf_ext_pinned_delete_message,
            deleteActionRes = R.string.ntf_ext_pinned_delete_action,
            onDismiss = { deleteTarget = null },
            onConfirm = {
                val current = PinnedNotificationRuleCodec.parse(
                    ConfigState.string(NotificationExtraKeys.PINNED_APPS_RULES, ""),
                )
                persist(current.filterNot { it.packageName == packageName })
                deleteTarget = null
            },
        )
    }
}

@Composable
private fun PinnedRuleRowCard(
    rule: PinnedNotificationRuleCodec.Rule,
    enabled: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val appState = rememberSystemAppState(rule.packageName)
    RuleAppRowCard(
        state = appState,
        title = ruleAppLabel(
            appState,
            rule.packageName,
            R.string.ntf_ext_pinned_not_installed,
        ),
        summary = stringResource(R.string.ntf_ext_pinned_priority_value, rule.priority),
        deleteText = stringResource(R.string.ntf_ext_pinned_delete_action),
        onEdit = onEdit,
        onDelete = onDelete,
        enabled = enabled,
    )
}

@Composable
private fun PinnedRuleDialog(
    state: RuleDialogState,
    rules: List<PinnedNotificationRuleCodec.Rule>,
    onDismiss: () -> Unit,
    onConfirm: (PinnedNotificationRuleCodec.Rule) -> Unit,
) {
    val priorityState = rememberTextFieldState(state.initialValue.toString())
    val priorityText = priorityState.text.toString()
    val error = PinnedNotificationRuleCodec.validate(
        rules = rules,
        packageName = state.packageName,
        priorityText = priorityText,
        originalPackage = state.originalPackage,
    )
    val errorText = if (error != null) pinnedRuleErrorMessage(error) else null
    val appState = rememberSystemAppState(state.packageName)

    RuleInputDialog(
        title = stringResource(R.string.ntf_ext_pinned_dialog_title),
        summary = ruleAppLabel(
            appState,
            state.packageName,
            R.string.ntf_ext_pinned_not_installed,
        ),
        fieldLabel = stringResource(R.string.ntf_ext_pinned_priority),
        fieldHint = stringResource(R.string.ntf_ext_pinned_priority_hint),
        fieldState = priorityState,
        errorText = errorText,
        confirmEnabled = error == null,
        onDismiss = onDismiss,
        onConfirm = {
            val priority = priorityText.trim().toIntOrNull()
            if (priority != null && error == null) {
                onConfirm(PinnedNotificationRuleCodec.Rule(state.packageName, priority))
            }
        },
    )
}

@Composable
private fun pinnedRuleErrorMessage(error: SelectionError): String = when (error) {
    SelectionError.EmptyPackage -> stringResource(R.string.ntf_ext_pinned_error_empty_pkg)
    SelectionError.InvalidPackage -> stringResource(R.string.ntf_ext_pinned_error_invalid_pkg)
    SelectionError.InvalidPriority -> stringResource(R.string.ntf_ext_pinned_error_invalid_priority)
    is SelectionError.PackageExists -> stringResource(R.string.ntf_ext_pinned_error_exists)
    SelectionError.TooMany -> stringResource(R.string.ntf_ext_pinned_error_too_many)
}
