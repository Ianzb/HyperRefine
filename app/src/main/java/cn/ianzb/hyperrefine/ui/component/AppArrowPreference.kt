package cn.ianzb.hyperrefine.ui.component

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AppArrowPreference(
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    startAction: @Composable (() -> Unit)? = null,
    bottomAction: (@Composable () -> Unit)? = null,
    isRelatedJump: Boolean = false,
) {
    val colors = MiuixTheme.colorScheme
    BasicComponent(
        title = title,
        modifier = modifier,
        summary = summary,
        onClick = onClick,
        enabled = enabled,
        startAction = startAction,
        bottomAction = bottomAction,
        endActions = {
            Icon(
                imageVector = if (isRelatedJump) {
                    MiuixIcons.Symbol.Link.toImageVector()
                } else {
                    MiuixIcons.Symbol.ChevronForward.toImageVector()
                },
                contentDescription = null,
                modifier = Modifier.size(if (isRelatedJump) 18.dp else 16.dp),
                tint = if (enabled) colors.onSurfaceVariantActions else colors.disabledOnSecondaryVariant,
            )
        },
    )
}
