package cn.ianzb.hyperrefine.ui.screen.features

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.ui.component.AppDialog
import cn.ianzb.hyperrefine.ui.component.AppDialogButton
import cn.ianzb.hyperrefine.ui.component.AppDialogButtonRow
import cn.ianzb.hyperrefine.ui.component.AppSectionCard
import cn.ianzb.hyperrefine.ui.component.pref.AppPickerRequest
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.Text as MiuixText

/** 规则页面（分享目标排序 / 置顶应用通知）共用的对话框状态，初始值含义由各业务 codec 解释。 */
internal data class RuleDialogState(
    val packageName: String,
    val originalPackage: String?,
    val initialValue: Int,
)

/**
 * 规则条目的应用名称：应用信息异步加载中先显示包名，避免误显示未安装；
 * 加载完成且未安装时显示「未安装的应用 · 包名」，已安装但名称为空时回退包名。
 */
@Composable
internal fun ruleAppLabel(state: SystemAppState, packageName: String, notInstalledRes: Int): String = when {
    state.loading -> packageName
    !state.installed -> stringResource(notInstalledRes, packageName)
    state.label.isNotBlank() -> state.label
    else -> packageName
}

/** 规则列表行卡片：40dp 应用图标 + 名称 / 摘要 + 删除按钮，点击行进入编辑。 */
@Composable
internal fun RuleAppRowCard(
    state: SystemAppState,
    title: String,
    summary: String,
    deleteText: String,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    enabled: Boolean = true,
) {
    AppSectionCard {
        BasicComponent(
            title = title,
            summary = summary,
            onClick = onEdit,
            enabled = enabled,
            startAction = { SystemAppIcon(state = state, size = 40.dp) },
            endActions = {
                TextButton(
                    text = deleteText,
                    onClick = onDelete,
                    enabled = enabled,
                    colors = ButtonDefaults.textButtonColors(textColor = Color(0xFFDC3545)),
                    minWidth = 0.dp,
                )
            },
        )
    }
}

/** 规则删除二次确认对话框。 */
@Composable
internal fun RuleDeleteDialog(
    appLabel: String,
    titleRes: Int,
    messageRes: Int,
    deleteActionRes: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AppDialog(
        show = true,
        title = stringResource(titleRes),
        summary = stringResource(messageRes, appLabel),
        onDismissRequest = onDismiss,
    ) {
        AppDialogButtonRow {
            AppDialogButton(
                text = stringResource(R.string.action_cancel),
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
            AppDialogButton(
                text = stringResource(deleteActionRes),
                onClick = onConfirm,
                modifier = Modifier.weight(1f),
                destructive = true,
            )
        }
    }
}

/** 规则输入对话框：单行输入 + 提示 + 校验错误 + 取消 / 确定。 */
@Composable
internal fun RuleInputDialog(
    title: String,
    summary: String,
    fieldLabel: String,
    fieldHint: String,
    fieldState: TextFieldState,
    errorText: String?,
    confirmEnabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AppDialog(
        show = true,
        title = title,
        summary = summary,
        onDismissRequest = onDismiss,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            GlassTextField(
                state = fieldState,
                label = fieldLabel,
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth(),
            )
            MiuixText(
                text = fieldHint,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.footnote2,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, start = 4.dp, end = 4.dp),
            )
            if (errorText != null) {
                MiuixText(
                    text = errorText,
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
                    onClick = onConfirm,
                    enabled = confirmEnabled,
                    modifier = Modifier.weight(1f),
                    primary = true,
                )
            }
        }
    }
}

/** 规则页「添加应用」的选择器参数：单选、排除已添加应用、要求合格包名。 */
internal fun ruleAppPickerRequest(excluded: Set<String>): AppPickerRequest = AppPickerRequest(
    multiple = false,
    launcherOnly = false,
    excluded = excluded,
    allowEmpty = false,
    requireQualifiedName = true,
)
