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
import cn.ianzb.hyperrefine.hook.intentresolver.IntentResolverKeys
import cn.ianzb.hyperrefine.hook.intentresolver.ShareTargetRuleCodec
import cn.ianzb.hyperrefine.hook.intentresolver.ShareTargetRuleCodec.SelectionError
import cn.ianzb.hyperrefine.prefs.ConfigState
import cn.ianzb.hyperrefine.ui.component.AppArrowPreference
import cn.ianzb.hyperrefine.ui.component.pref.AppPickerContract
import cn.ianzb.hyperrefine.ui.component.pref.HookSection
import cn.ianzb.hyperrefine.ui.component.pref.HookSectionCard
import cn.ianzb.hyperrefine.ui.component.pref.SearchLandingLazyColumn
import cn.ianzb.hyperrefine.ui.util.LocalSubPageScrollBehavior
import cn.ianzb.hyperrefine.ui.util.pageScrollModifiers

@Composable
internal fun ShareTargetRulesContent(contentPadding: PaddingValues) {
    val appContext = LocalContext.current.applicationContext
    val scrollBehavior = LocalSubPageScrollBehavior.current
    val listState = rememberLazyListState()
    val raw = ConfigState.string(IntentResolverKeys.RERANK_MAP, "")
    val rules = remember(raw) { ShareTargetRuleCodec.parse(raw) }
    val rulePackages = remember(rules) { rules.map { it.packageName } }
    SystemAppInstallRefresh(rulePackages)
    var dialogState by remember { mutableStateOf<RuleDialogState?>(null) }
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
        // 新选中的应用可能未加载或缓存已过期（卸载 / 更新后重新选择），进入对话框前刷新一次应用信息。
        SystemAppPackages.refresh(appContext, packageName)
        dialogState = RuleDialogState(packageName, null, defaultIndex)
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
                        if (rulesFull) return@AppArrowPreference
                        picker.launch(
                            ruleAppPickerRequest(
                                excluded = rules.mapTo(HashSet()) { it.packageName },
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
                            dialogState = RuleDialogState(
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
        val appState = rememberSystemAppState(packageName)
        RuleDeleteDialog(
            appLabel = ruleAppLabel(
                appState,
                packageName,
                R.string.share_rule_not_installed,
            ),
            titleRes = R.string.share_rule_delete_title,
            messageRes = R.string.share_rule_delete_message,
            deleteActionRes = R.string.share_rule_delete_action,
            onDismiss = { deleteTarget = null },
            onConfirm = {
                val current = ShareTargetRuleCodec.parse(
                    ConfigState.string(IntentResolverKeys.RERANK_MAP, ""),
                )
                persist(current.filterNot { it.packageName == packageName })
                deleteTarget = null
            },
        )
    }
}

@Composable
private fun ShareRuleRowCard(
    rule: ShareTargetRuleCodec.Rule,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val appState = rememberSystemAppState(rule.packageName)
    val summary = if (rule.index == ShareTargetRuleCodec.HIDDEN_INDEX) {
        stringResource(R.string.share_rule_hidden)
    } else {
        stringResource(R.string.share_rule_position_value, rule.index)
    }
    RuleAppRowCard(
        state = appState,
        title = ruleAppLabel(
            appState,
            rule.packageName,
            R.string.share_rule_not_installed,
        ),
        summary = summary,
        deleteText = stringResource(R.string.share_rule_delete_action),
        onEdit = onEdit,
        onDelete = onDelete,
    )
}

@Composable
private fun ShareRuleDialog(
    state: RuleDialogState,
    rules: List<ShareTargetRuleCodec.Rule>,
    onDismiss: () -> Unit,
    onConfirm: (ShareTargetRuleCodec.Rule) -> Unit,
) {
    val indexState = rememberTextFieldState(state.initialValue.toString())
    val indexText = indexState.text.toString()
    val error = ShareTargetRuleCodec.validate(
        rules = rules,
        packageName = state.packageName,
        indexText = indexText,
        originalPackage = state.originalPackage,
    )
    val errorText = if (error != null) shareRuleErrorMessage(error) else null
    val appState = rememberSystemAppState(state.packageName)

    RuleInputDialog(
        title = stringResource(R.string.share_rule_dialog_title),
        summary = ruleAppLabel(
            appState,
            state.packageName,
            R.string.share_rule_not_installed,
        ),
        fieldLabel = stringResource(R.string.share_rule_index),
        fieldHint = stringResource(R.string.share_rule_index_hint),
        fieldState = indexState,
        errorText = errorText,
        confirmEnabled = error == null,
        onDismiss = onDismiss,
        onConfirm = {
            val index = indexText.trim().toIntOrNull()
            if (index != null && error == null) {
                onConfirm(ShareTargetRuleCodec.Rule(state.packageName, index))
            }
        },
    )
}

@Composable
private fun shareRuleErrorMessage(error: SelectionError): String = when (error) {
    SelectionError.EmptyPackage -> stringResource(R.string.share_rule_error_empty_pkg)
    SelectionError.InvalidPackage -> stringResource(R.string.share_rule_error_invalid_pkg)
    SelectionError.InvalidIndex -> stringResource(R.string.share_rule_error_invalid_index)
    is SelectionError.PackageExists -> stringResource(R.string.share_rule_error_package_exists)
    is SelectionError.IndexOccupied -> {
        val occupiedState = rememberSystemAppState(error.packageName)
        stringResource(
            R.string.share_rule_error_index_occupied,
            error.index,
            ruleAppLabel(occupiedState, error.packageName, R.string.share_rule_not_installed),
        )
    }
    SelectionError.TooMany -> stringResource(R.string.share_rule_error_too_many)
}
