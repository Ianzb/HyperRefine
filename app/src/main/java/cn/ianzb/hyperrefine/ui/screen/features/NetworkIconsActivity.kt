package cn.ianzb.hyperrefine.ui.screen.features

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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
import cn.ianzb.hyperrefine.ui.component.statusbar.StatusBarIconRow
import cn.ianzb.hyperrefine.ui.component.statusbar.StatusBarPreviewBar
import cn.ianzb.hyperrefine.ui.component.statusbar.StatusBarPreviewControls
import cn.ianzb.hyperrefine.ui.component.statusbar.StatusBarPreviewEnvironment
import cn.ianzb.hyperrefine.ui.component.statusbar.StatusBarPreviewItem
import cn.ianzb.hyperrefine.ui.component.statusbar.StatusBarPreviewUiState
import cn.ianzb.hyperrefine.ui.component.statusbar.currentComponentConfig
import cn.ianzb.hyperrefine.ui.component.statusbar.encodeStatusBarOrder
import cn.ianzb.hyperrefine.ui.component.statusbar.isStatusBarPreviewVisible
import cn.ianzb.hyperrefine.ui.component.statusbar.loadStatusBarOrder
import cn.ianzb.hyperrefine.ui.component.statusbar.moveStatusBarOrder
import cn.ianzb.hyperrefine.ui.component.statusbar.rememberStatusBarPreviewUiState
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
    val previewState = rememberStatusBarPreviewUiState()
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
        ConfigState.set(StatusBarIconKeys.ORDER, encodeStatusBarOrder(order, defaultOrder))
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
    val sections = remember(masterSection, previewSection, leftSection, rightSection) {
        listOf(masterSection, previewSection, leftSection, rightSection)
    }
    val scroll = LocalSubPageScrollBehavior.current
    val listState = rememberLazyListState()
    val listBounds = remember { arrayOfNulls<Rect>(1) }

    SearchLandingLazyColumn(
        sections = sections,
        state = listState,
        scrollBehavior = scroll,
        userScrollEnabled = !dragging,
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { listBounds[0] = it.boundsInRoot() }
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
        searchSectionItem(masterSection) { scope ->
            HookSectionCard(masterSection, modifier = scope.sectionModifier) {
                HookSwitchCard(masterSpec, modifier = scope.cardModifier(masterSpec))
            }
        }
        searchSectionItem(previewSection) { scope ->
            HookSectionCard(previewSection, modifier = scope.sectionModifier) {
                StatusBarIconsPreview(
                    enabled = enabled,
                    leftComponents = leftComponents,
                    order = order,
                    movableById = movableById,
                    pinnedBefore = pinnedBefore,
                    pinnedAfter = pinnedAfter,
                    draggingId = dragId,
                    deviceType = deviceType,
                    previewState = previewState,
                )
            }
        }
        searchSectionItem(leftSection) { scope ->
            HookSectionCard(leftSection, modifier = scope.sectionModifier) {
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
        searchSectionItem(rightSection) { scope ->
            HookSectionCard(rightSection, modifier = scope.sectionModifier) {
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
                        val handleCoordinates = remember(component.id) { arrayOfNulls<LayoutCoordinates>(1) }
                        val dragHandle = if (!enabled) {
                            null
                        } else {
                            Modifier
                                .onGloballyPositioned { handleCoordinates[0] = it }
                                .pointerInput(component.id, enabled) {
                                    coroutineScope {
                                    val dragActive = kotlinx.coroutines.flow.MutableStateFlow(false)
                                    var pointerY = 0f
                                    fun settle() {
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
                                    fun rootY(position: androidx.compose.ui.geometry.Offset): Float =
                                        handleCoordinates[0]?.localToRoot(position)?.y ?: position.y
                                    val edgePx = 56.dp.toPx()
                                    val maxSpeedPx = 320.dp.toPx()
                                    val autoScroll = launch {
                                        dragActive.collectLatest { active ->
                                            if (!active) return@collectLatest
                                            var lastFrame = 0L
                                            while (isActive) {
                                                val frame = withFrameNanos { it }
                                                val bounds = listBounds[0] ?: run {
                                                    lastFrame = 0L
                                                    continue
                                                }
                                                val direction = when {
                                                    pointerY < bounds.top + edgePx -> -1f
                                                    pointerY > bounds.bottom - edgePx -> 1f
                                                    else -> 0f
                                                }
                                                if (direction == 0f) {
                                                    lastFrame = 0L
                                                    continue
                                                }
                                                val depth = if (direction < 0f) {
                                                    ((edgePx - (pointerY - bounds.top)) / edgePx).coerceIn(0f, 1f)
                                                } else {
                                                    ((edgePx - (bounds.bottom - pointerY)) / edgePx).coerceIn(0f, 1f)
                                                }
                                                val dt = if (lastFrame == 0L) 0f else {
                                                    ((frame - lastFrame) / 1_000_000_000f).coerceIn(0f, 0.05f)
                                                }
                                                lastFrame = frame
                                                if (dt <= 0f) continue
                                                val speed = maxSpeedPx * depth * depth
                                                val consumed = listState.scrollBy(direction * speed * dt)
                                                if (consumed != 0f) {
                                                    dragOffset += consumed
                                                    settle()
                                                }
                                            }
                                        }
                                    }
                                    try {
                                        awaitEachGesture {
                                            val down = awaitFirstDown(requireUnconsumed = false)
                                            down.consume()
                                            dragId = component.id
                                            dragOffset = 0f
                                            dragging = true
                                            dragActive.value = true
                                            var moved = false
                                            pointerY = rootY(down.position)
                                            var lastRootY = pointerY
                                            try {
                                                drag(down.id) { change ->
                                                    change.consume()
                                                    moved = true
                                                    val currentRootY = rootY(change.position)
                                                    pointerY = currentRootY
                                                    dragOffset += currentRootY - lastRootY
                                                    lastRootY = currentRootY
                                                    settle()
                                                }
                                            } finally {
                                                dragActive.value = false
                                                dragId = null
                                                dragOffset = 0f
                                                dragging = false
                                                if (moved) persistOrder()
                                            }
                                        }
                                    } finally {
                                        dragActive.value = false
                                        autoScroll.cancel()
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
    deviceType: DeviceType,
    previewState: StatusBarPreviewUiState,
) {
    val conditions = previewState.conditions
    val environment = StatusBarPreviewEnvironment(deviceType, previewState.networkSpeedEnabled)
    val leftItems = leftComponents.mapNotNull { component ->
        val config = currentComponentConfig(component.id)
        if (isStatusBarPreviewVisible(component, config, conditions, environment)) {
            StatusBarPreviewItem(component, config)
        } else {
            null
        }
    }
    val rightItems = buildList {
        fun addComponent(component: StatusBarIconComponent) {
            val config = currentComponentConfig(component.id)
            if (isStatusBarPreviewVisible(component, config, conditions, environment)) {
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
            darkBackground = previewState.darkBackground,
            conditions = conditions,
            deviceType = deviceType,
        )
        StatusBarPreviewControls(state = previewState)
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
