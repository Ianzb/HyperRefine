package cn.ianzb.hyperrefine.ui.component.statusbar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconComponent
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconComponentConfig
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconSide
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal data class StatusBarPreviewItem(
    val component: StatusBarIconComponent,
    val config: StatusBarIconComponentConfig,
)

private val PreviewBarShape = RoundedCornerShape(22.dp)
private val PreviewContentColor = Color(0xFF1A1C1E)
private val PreviewHighlight = Color(0x261A1C1E)
private val PreviewBackground = Brush.linearGradient(
    colors = listOf(
        Color(0xFFDCE8F7),
        Color(0xFFF3E9DD),
        Color(0xFFE5E8F8),
    ),
)

/**
 * 状态栏样式实时预览条：左侧固定宿主区、右侧图标区，右侧可横向滚动并默认靠右。
 * 背景固定为浅色壁纸渐变，与状态栏预览图标资源的底色协调。
 */
@Composable
internal fun StatusBarPreviewBar(
    leftItems: List<StatusBarPreviewItem>,
    rightItems: List<StatusBarPreviewItem>,
    modifier: Modifier = Modifier,
    dimmed: Boolean = false,
    focusId: String? = null,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .graphicsLayer { alpha = if (dimmed) 0.55f else 1f }
            .clip(PreviewBarShape)
            .background(PreviewBackground)
            .border(1.dp, Color(0x14000000), PreviewBarShape),
    ) {
        if (leftItems.isEmpty() && rightItems.isEmpty()) {
            BasicText(
                text = stringResource(R.string.sb_icon_preview_empty),
                style = MiuixTheme.textStyles.footnote2.copy(
                    color = PreviewContentColor.copy(alpha = 0.7f),
                ),
                modifier = Modifier.align(Alignment.Center),
            )
            return@Box
        }
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
        ) {
            val leftLimit = maxWidth * 0.58f
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (leftItems.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .widthIn(max = leftLimit)
                            .clipToBounds(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        leftItems.forEach { item ->
                            PreviewBarItem(item, focusId, leftItems)
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                }
                RightPreviewGroup(
                    items = rightItems,
                    focusId = focusId,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }
        }
    }
}

@Composable
private fun RightPreviewGroup(
    items: List<StatusBarPreviewItem>,
    focusId: String?,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) {
        Box(modifier = modifier)
        return
    }
    val scroll = rememberScrollState()
    LaunchedEffect(scroll.maxValue) {
        if (scroll.maxValue > 0) scroll.scrollTo(scroll.maxValue)
    }
    BoxWithConstraints(
        modifier = modifier.clipToBounds(),
        contentAlignment = Alignment.CenterStart,
    ) {
        val viewportWidth = maxWidth
        Row(
            modifier = Modifier
                .horizontalScroll(scroll)
                .widthIn(min = viewportWidth),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { item ->
                PreviewBarItem(item, focusId, items)
            }
        }
    }
}

@Composable
private fun PreviewBarItem(
    item: StatusBarPreviewItem,
    focusId: String?,
    focusItems: List<StatusBarPreviewItem>,
) {
    val highlighted = focusId != null && item.component.id == focusId
    val requester = remember { BringIntoViewRequester() }
    if (highlighted) {
        LaunchedEffect(focusItems) {
            requester.bringIntoView()
        }
    }
    val config = item.config
    val gapStart = config.gapStart.coerceIn(-16f, 32f)
    val gapEnd = config.gapEnd.coerceIn(-16f, 32f)
    val extraStart = maxOf(0f, gapStart).dp
    val extraEnd = maxOf(0f, gapEnd).dp
    val shiftX = (gapStart - gapEnd) / 2f
    Box(
        modifier = Modifier
            .bringIntoViewRequester(requester)
            .padding(start = extraStart, end = extraEnd)
            .graphicsLayer { translationX = shiftX.dp.toPx() }
            .then(
                if (highlighted) {
                    Modifier.background(PreviewHighlight, RoundedCornerShape(10.dp))
                } else {
                    Modifier
                },
            )
            .padding(
                horizontal = if (highlighted) 3.dp else 0.dp,
                vertical = 2.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        StatusBarIconPreview(
            component = item.component,
            config = config,
            contentColor = PreviewContentColor,
            applyConfig = true,
            baseSize = 22.dp,
        )
    }
}

/** 详情页预览条：目标组件位于所属侧，另一侧提供少量上下文图标。 */
@Composable
internal fun StatusBarIconDetailPreviewBar(
    component: StatusBarIconComponent,
    config: StatusBarIconComponentConfig,
    modifier: Modifier = Modifier,
) {
    val leftItems = if (component.side == StatusBarIconSide.LEFT) {
        listOf(StatusBarPreviewItem(component, config))
    } else {
        listOf(StatusBarIconRegistry.CLOCK, StatusBarIconRegistry.NOTIFICATIONS).mapNotNull { id ->
            StatusBarIconRegistry.byId(id)?.let { StatusBarPreviewItem(it, currentComponentConfig(id)) }
        }
    }
    val rightIds = when {
        component.side == StatusBarIconSide.LEFT -> listOf(
            StatusBarIconRegistry.BATTERY,
            StatusBarIconRegistry.PRIVACY,
        )
        component.id == StatusBarIconRegistry.BATTERY ||
            component.id == StatusBarIconRegistry.PRIVACY -> listOf(
            StatusBarIconRegistry.BATTERY,
            StatusBarIconRegistry.PRIVACY,
        )
        else -> listOf(
            component.id,
            StatusBarIconRegistry.BATTERY,
            StatusBarIconRegistry.PRIVACY,
        )
    }
    val rightItems = rightIds.mapNotNull { id ->
        if (id == component.id) {
            StatusBarPreviewItem(component, config)
        } else {
            StatusBarIconRegistry.byId(id)?.let { StatusBarPreviewItem(it, currentComponentConfig(id)) }
        }
    }
    StatusBarPreviewBar(
        leftItems = leftItems,
        rightItems = rightItems,
        modifier = modifier,
        focusId = component.id,
    )
}
