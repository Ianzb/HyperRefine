package cn.ianzb.hyperrefine.ui.screen.features

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconGroup
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconSide
import cn.ianzb.hyperrefine.prefs.ConfigState
import cn.ianzb.hyperrefine.ui.component.pref.HookSection
import cn.ianzb.hyperrefine.ui.component.pref.HookSectionCard
import cn.ianzb.hyperrefine.ui.component.pref.HookSwitchCard
import cn.ianzb.hyperrefine.ui.component.pref.SearchLandingLazyColumn
import cn.ianzb.hyperrefine.ui.component.pref.rememberEffectiveDeviceType
import cn.ianzb.hyperrefine.ui.component.pref.searchSectionItem
import cn.ianzb.hyperrefine.ui.component.statusbar.StatusBarIconPreview
import cn.ianzb.hyperrefine.ui.component.statusbar.StatusBarIconRow
import cn.ianzb.hyperrefine.ui.component.statusbar.statusBarIconGroupTitleRes
import cn.ianzb.hyperrefine.ui.screen.subpage.AppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.LocalOpenAppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.OpenAppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.openAppSubPage
import cn.ianzb.hyperrefine.ui.util.LocalSubPageScrollBehavior
import cn.ianzb.hyperrefine.ui.util.pageScrollModifiers
import top.yukonga.miuix.kmp.basic.BasicComponent

/**
 * 状态栏图标主页面内容（由目录页面 [CatalogPageActivity] 承载）。
 *
 * 图标按用途稳定分组；只有可重排的右侧图标可拖动排序，左侧与特殊宿主保持原位。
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
    val movableIdsByGroup = remember(movable) {
        movable.groupBy { it.group }.mapValues { (_, components) -> components.map { it.id }.toSet() }
    }
    val defaultOrder = remember(movable) { movable.map { it.id } }
    val saved = ConfigState.string(StatusBarIconKeys.ORDER, "")
    var order by remember { mutableStateOf(loadOrder(saved, movable)) }
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(saved) {
        if (dragId == null) order = loadOrder(saved, movable)
    }

    fun persistOrder() {
        val value = if (order == defaultOrder) "" else order.joinToString(",")
        ConfigState.set(StatusBarIconKeys.ORDER, value)
    }

    val masterSpec = remember { featureSpec(StatusBarIconKeys.ENABLED) }
    val masterSection = remember(masterSpec) { HookSection(specs = listOf(masterSpec)) }
    val previewSection = remember { HookSection(titleRes = R.string.sb_icon_preview, specs = emptyList()) }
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
        searchSectionItem(masterSection) {
            HookSectionCard(masterSection) {
                HookSwitchCard(masterSpec)
            }
        }
        searchSectionItem(previewSection) {
            HookSectionCard(previewSection) {
                StatusBarIconsPreview(enabled = enabled, supportsPadClock = supportsPadClock)
            }
        }
        for (group in StatusBarIconGroup.entries) {
            val groupSection = HookSection(
                titleRes = statusBarIconGroupTitleRes(group),
                specs = emptyList(),
            )
            val groupMovableIds = movableIdsByGroup[group].orEmpty()
            searchSectionItem(groupSection) {
                HookSectionCard(groupSection) {
                    Column {
                        leftComponents.filter { it.group == group }.forEach { component ->
                            IconRow(
                                component = component,
                                enabled = enabled,
                                dragging = false,
                                dragOffset = 0f,
                                onHeight = {},
                                dragHandle = null,
                                onOpen = {
                                    if (enabled) openDetail(context, openInHost, component.id)
                                    else toast(context, R.string.sb_icon_disabled)
                                },
                            )
                        }
                        order.mapNotNull { movableById[it] }
                            .filter { it.group == group }
                            .forEach { component ->
                                val dragHandle = if (!enabled) {
                                    null
                                } else {
                                    Modifier.pointerInput(component.id, enabled, groupMovableIds) {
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
                                                        val next = moveWithinGroup(
                                                            order,
                                                            component.id,
                                                            1,
                                                            groupMovableIds,
                                                        )
                                                        if (next == order) {
                                                            dragOffset = threshold
                                                            break
                                                        }
                                                        order = next
                                                        dragOffset -= rowHeight
                                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                    while (dragOffset < -threshold) {
                                                        val next = moveWithinGroup(
                                                            order,
                                                            component.id,
                                                            -1,
                                                            groupMovableIds,
                                                        )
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
                                    onOpen = {
                                        if (enabled) openDetail(context, openInHost, component.id)
                                        else toast(context, R.string.sb_icon_disabled)
                                    },
                                )
                            }
                        rightComponents
                            .filter { it.group == group && !it.reorderable && it.side == StatusBarIconSide.RIGHT }
                            .forEach { component ->
                                IconRow(
                                    component = component,
                                    enabled = enabled,
                                    dragging = false,
                                    dragOffset = 0f,
                                    onHeight = {},
                                    dragHandle = null,
                                    onOpen = {
                                        if (enabled) openDetail(context, openInHost, component.id)
                                        else toast(context, R.string.sb_icon_disabled)
                                    },
                                )
                            }
                    }
                }
            }
        }
        if (enabled) {
            val resetSection = HookSection(specs = emptyList())
            searchSectionItem(resetSection) {
                HookSectionCard(resetSection) {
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

@Composable
private fun StatusBarIconsPreview(enabled: Boolean, supportsPadClock: Boolean) {
    val previewComponents = buildList {
        add(StatusBarIconRegistry.byId(StatusBarIconRegistry.OPERATOR))
        add(StatusBarIconRegistry.byId(StatusBarIconRegistry.CLOCK))
        if (supportsPadClock) add(StatusBarIconRegistry.byId(StatusBarIconRegistry.PAD_CLOCK))
        add(StatusBarIconRegistry.byId(StatusBarIconRegistry.NOTIFICATIONS))
        add(StatusBarIconRegistry.byId(StatusBarIconRegistry.WIFI))
        add(StatusBarIconRegistry.byId(StatusBarIconRegistry.MOBILE))
        add(StatusBarIconRegistry.byId(StatusBarIconRegistry.BATTERY))
        add(StatusBarIconRegistry.byId(StatusBarIconRegistry.PRIVACY))
    }.filterNotNull()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .alpha(if (enabled) 1f else 0.45f),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            previewComponents.filter { it.side == StatusBarIconSide.LEFT }.forEach { component ->
                StatusBarIconPreview(component)
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            previewComponents.filter { it.side == StatusBarIconSide.RIGHT }.forEach { component ->
                StatusBarIconPreview(component)
            }
        }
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

private fun loadOrder(saved: String, movable: List<StatusBarIconComponent>): List<String> {
    val available = movable.map { it.id }
    val parsed = saved.split(',').map(String::trim).filter { it in available }
    return (parsed + available.filter { it !in parsed }).distinct()
}

private fun moveWithinGroup(
    order: List<String>,
    id: String,
    delta: Int,
    groupIds: Set<String>,
): List<String> {
    val current = order.indexOf(id)
    if (current < 0) return order
    var target = current + delta
    while (target in order.indices && order[target] !in groupIds) {
        target += delta
    }
    if (target !in order.indices) return order
    val other = order[target]
    val result = order.toMutableList()
    result[current] = other
    result[target] = id
    return result
}
