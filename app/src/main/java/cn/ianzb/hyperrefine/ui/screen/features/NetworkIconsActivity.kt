package cn.ianzb.hyperrefine.ui.screen.features

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.device.DeviceType
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconComponent
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry
import cn.ianzb.hyperrefine.prefs.ConfigState
import cn.ianzb.hyperrefine.ui.component.pref.HookSection
import cn.ianzb.hyperrefine.ui.component.pref.HookSectionCard
import cn.ianzb.hyperrefine.ui.component.pref.HookSwitchCard
import cn.ianzb.hyperrefine.ui.component.pref.SearchLandingLazyColumn
import cn.ianzb.hyperrefine.ui.component.pref.rememberEffectiveDeviceType
import cn.ianzb.hyperrefine.ui.component.pref.searchSectionItem
import cn.ianzb.hyperrefine.ui.component.statusbar.StatusBarIconRow
import cn.ianzb.hyperrefine.ui.component.statusbar.StatusBarPreviewBar
import cn.ianzb.hyperrefine.ui.component.statusbar.StatusBarPreviewItem
import cn.ianzb.hyperrefine.ui.component.statusbar.currentComponentConfig
import cn.ianzb.hyperrefine.ui.component.statusbar.isStatusBarPreviewVisible
import cn.ianzb.hyperrefine.ui.component.statusbar.loadStatusBarOrder
import cn.ianzb.hyperrefine.ui.component.statusbar.moveStatusBarOrder
import cn.ianzb.hyperrefine.ui.screen.subpage.AppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.LocalOpenAppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.OpenAppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.openAppSubPage
import cn.ianzb.hyperrefine.ui.util.LocalSubPageScrollBehavior
import cn.ianzb.hyperrefine.ui.util.pageScrollModifiers
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 状态栏图标主页面内容（由目录页面 [CatalogPageActivity] 承载）。
 *
 * 左侧固定区与右侧系统图标区按本机 SystemUI 实际布局展示；右侧所有可重排图标在
 * 同一列表中按全局顺序排列并可跨组拖动，系统固定位置项保持在列表首尾。
 */
@Composable
internal fun NetworkIconsCatalogContent(contentPadding: PaddingValues) {
    val context = LocalContext.current
    val openInHost = LocalOpenAppSubPage.current
    var dragging by remember { mutableStateOf(false) }
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var rowHeight by remember { mutableFloatStateOf(56f) }
    val enabled = ConfigState.bool(StatusBarIconKeys.ENABLED, false)
    val deviceType = rememberEffectiveDeviceType()
    val supportsPadClock = deviceType == DeviceType.PAD || deviceType == DeviceType.FOLD
    val leftComponents = remember(supportsPadClock) {
        StatusBarIconRegistry.left.filter {
            it.id != StatusBarIconRegistry.PAD_CLOCK || supportsPadClock
        }
    }
    val rightComponents = remember { StatusBarIconRegistry.right }
    val movable = remember(rightComponents) { rightComponents.filter { it.reorderable } }
    val movableById = remember(movable) { movable.associateBy { it.id } }
    val movableIds = remember(movable) { movable.map { it.id } }
    val defaultOrder = movableIds
    val firstMovable = remember(rightComponents) { rightComponents.indexOfFirst { it.reorderable } }
    val lastMovable = remember(rightComponents) { rightComponents.indexOfLast { it.reorderable } }
    val pinnedBefore = remember(rightComponents) {
        if (firstMovable > 0) {
            rightComponents.take(firstMovable).filter { !it.reorderable }
        } else {
            emptyList()
        }
    }
    val pinnedAfter = remember(rightComponents) {
        if (lastMovable >= 0) {
            rightComponents.drop(lastMovable + 1).filter { !it.reorderable }
        } else {
            emptyList()
        }
    }
    val saved = ConfigState.string(StatusBarIconKeys.ORDER, "")
    var order by remember { mutableStateOf(loadStatusBarOrder(saved, movableIds)) }
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(saved) {
        if (dragId == null) order = loadStatusBarOrder(saved, movableIds)
    }

    fun persistOrder() {
        val value = if (order == defaultOrder) "" else order.joinToString(",")
        ConfigState.set(StatusBarIconKeys.ORDER, value)
    }

    fun openComponent(component: StatusBarIconComponent) {
        if (enabled) {
            openDetail(context, openInHost, component.id)
        } else {
            toast(context, R.string.sb_icon_disabled)
        }
    }

    val masterSpec = remember { featureSpec(StatusBarIconKeys.ENABLED) }
    val masterSection = remember(masterSpec) { HookSection(specs = listOf(masterSpec)) }
    val previewSection = remember { HookSection(titleRes = R.string.sb_icon_preview, specs = emptyList()) }
    val leftSection = remember { HookSection(titleRes = R.string.sb_icon_left, specs = emptyList()) }
    val rightSection = remember { HookSection(titleRes = R.string.sb_icon_right, specs = emptyList()) }
    val scroll = LocalSubPageScrollBehavior.current
    val listState = rememberLazyListState()

    SearchLandingLazyColumn(
        state = listState,
        scrollBehavior = scroll,
        userScrollEnabled = !dragging,
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (scroll != null) {
                    Modifier.pageScrollModifiers(
                        showTopAppBar = true,
                        topAppBarScrollBehavior = scroll,
                        contentState = listState,
                    )
                } else {
                    Modifier
                }
            ),
        contentPadding = contentPadding,
    ) {
        catalogPageHeaderItems(KEY_STATUS_BAR)
        searchSectionItem(masterSection) {
            HookSectionCard(masterSection) {
                HookSwitchCard(masterSpec)
            }
        }
        searchSectionItem(previewSection) {
            HookSectionCard(previewSection) {
                StatusBarIconsPreview(
                    enabled = enabled,
                    leftComponents = leftComponents,
                    order = order,
                    movableById = movableById,
                    pinnedBefore = pinnedBefore,
                    pinnedAfter = pinnedAfter,
                    draggingId = dragId,
                )
            }
        }
        searchSectionItem(leftSection) {
            HookSectionCard(leftSection) {
                Column {
                    leftComponents.forEach { component ->
                        IconRow(
                            component = component,
                            enabled = enabled,
                            dragging = false,
                            dragOffset = 0f,
                            onHeight = {},
                            dragHandle = null,
                            onOpen = { openComponent(component) },
                        )
                    }
                }
            }
        }
        searchSectionItem(rightSection) {
            HookSectionCard(rightSection) {
                Column {
                    pinnedBefore.forEach { component ->
                        IconRow(
                            component = component,
                            enabled = enabled,
                            dragging = false,
                            dragOffset = 0f,
                            onHeight = {},
                            dragHandle = null,
                            onOpen = { openComponent(component) },
                        )
                    }
                    order.mapNotNull { movableById[it] }.forEach { component ->
                        val dragHandle = if (!enabled) {
                            null
                        } else {
                            Modifier.pointerInput(component.id, enabled) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    down.consume()
                                    dragId = component.id
                                    dragOffset = 0f
                                    dragging = true
                                    var moved = false
                                    try {
                                        drag(down.id) { change ->
                                            change.consume()
                                            moved = true
                                            dragOffset += change.position.y - change.previousPosition.y
                                            val threshold = rowHeight * 0.55f
                                            while (dragOffset > threshold) {
                                                val next = moveStatusBarOrder(order, component.id, 1)
                                                if (next == order) {
                                                    dragOffset = threshold
                                                    break
                                                }
                                                order = next
                                                dragOffset -= rowHeight
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                            while (dragOffset < -threshold) {
                                                val next = moveStatusBarOrder(order, component.id, -1)
                                                if (next == order) {
                                                    dragOffset = -threshold
                                                    break
                                                }
                                                order = next
                                                dragOffset += rowHeight
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        }
                                    } finally {
                                        dragId = null
                                        dragOffset = 0f
                                        dragging = false
                                        if (moved) persistOrder()
                                    }
                                }
                            }
                        }
                        val isDragging = dragId == component.id
                        IconRow(
                            component = component,
                            enabled = enabled,
                            dragging = isDragging,
                            dragOffset = if (isDragging) dragOffset else 0f,
                            onHeight = { rowHeight = it },
                            dragHandle = dragHandle,
                            onOpen = { openComponent(component) },
                        )
                    }
                    pinnedAfter.forEach { component ->
                        IconRow(
                            component = component,
                            enabled = enabled,
                            dragging = false,
                            dragOffset = 0f,
                            onHeight = {},
                            dragHandle = null,
                            onOpen = { openComponent(component) },
                        )
                    }
                    if (enabled) {
                        BasicComponent(
                            title = stringResource(R.string.sb_icon_reset_order),
                            summary = stringResource(R.string.sb_icon_reset_order_summary),
                            onClick = {
                                order = defaultOrder
                                ConfigState.set(StatusBarIconKeys.ORDER, "")
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBarIconsPreview(
    enabled: Boolean,
    leftComponents: List<StatusBarIconComponent>,
    order: List<String>,
    movableById: Map<String, StatusBarIconComponent>,
    pinnedBefore: List<StatusBarIconComponent>,
    pinnedAfter: List<StatusBarIconComponent>,
    draggingId: String?,
) {
    val leftItems = leftComponents.mapNotNull { component ->
        val config = currentComponentConfig(component.id)
        if (isStatusBarPreviewVisible(component, config)) {
            StatusBarPreviewItem(component, config)
        } else {
            null
        }
    }
    val rightItems = buildList {
        fun addComponent(component: StatusBarIconComponent) {
            val config = currentComponentConfig(component.id)
            if (isStatusBarPreviewVisible(component, config)) {
                add(StatusBarPreviewItem(component, config))
            }
        }
        pinnedBefore.forEach(::addComponent)
        order.forEach { id -> movableById[id]?.let(::addComponent) }
        pinnedAfter.forEach(::addComponent)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StatusBarPreviewBar(
            leftItems = leftItems,
            rightItems = rightItems,
            dimmed = !enabled,
            focusId = draggingId,
        )
        MiuixText(
            text = stringResource(R.string.sb_icon_preview_hint),
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

@Composable
private fun IconRow(
    component: StatusBarIconComponent,
    enabled: Boolean,
    dragging: Boolean,
    dragOffset: Float,
    onHeight: (Float) -> Unit,
    dragHandle: Modifier?,
    onOpen: () -> Unit,
) {
    key(component.id) {
        StatusBarIconRow(
            component = component,
            enabled = enabled,
            modifier = Modifier
                .zIndex(if (dragging) 1f else 0f)
                .graphicsLayer {
                    translationY = if (dragging) dragOffset else 0f
                }
                .onGloballyPositioned {
                    if (dragHandle != null) onHeight(it.size.height.toFloat().coerceAtLeast(1f))
                },
            dragHandleModifier = dragHandle,
            onOpen = onOpen,
        )
    }
}

internal fun openDetail(context: Context, openInHost: OpenAppSubPage?, id: String, searchTarget: String? = null) {
    openAppSubPage(
        context = context,
        openInHost = openInHost,
        page = AppSubPage(FeatureCatalog.SB_ICON_DETAIL_ID),
        searchTarget = searchTarget,
        argument = id,
    )
}

private fun toast(context: Context, res: Int) {
    Toast.makeText(context, context.getString(res), Toast.LENGTH_SHORT).show()
}
