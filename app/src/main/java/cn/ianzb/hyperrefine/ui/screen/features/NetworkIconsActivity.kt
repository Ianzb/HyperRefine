package cn.ianzb.hyperrefine.ui.screen.features

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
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
 * 左侧固定区与右侧系统图标区按本机 SystemUI 实际布局展示；只有可重排的右侧图标可拖动排序。
 */
@Composable
internal fun NetworkIconsCatalogContent(contentPadding: PaddingValues) {
    val context = LocalContext.current
    val openInHost = LocalOpenAppSubPage.current
    var dragging by remember { mutableStateOf(false) }
    val enabled = ConfigState.bool(StatusBarIconKeys.ENABLED, false)
    val deviceType = rememberEffectiveDeviceType()
    val supportsPadClock = deviceType == DeviceType.PAD || deviceType == DeviceType.FOLD
    val leftComponents = remember(supportsPadClock) {
        StatusBarIconRegistry.left.filter {
            it.id != StatusBarIconRegistry.PAD_CLOCK || supportsPadClock
        }
    }
    val masterSpec = remember { featureSpec(StatusBarIconKeys.ENABLED) }
    val masterSection = remember(masterSpec) { HookSection(specs = listOf(masterSpec)) }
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
        searchSectionItem(masterSection) {
            HookSectionCard(masterSection) {
                HookSwitchCard(masterSpec)
            }
        }
        searchSectionItem(leftSection) {
            HookSectionCard(leftSection) {
                Column {
                    leftComponents.forEach { component ->
                        StatusBarIconRow(
                            component = component,
                            enabled = enabled,
                            onOpen = {
                                if (enabled) openDetail(context, openInHost, component.id)
                                else toast(context, R.string.sb_icon_disabled)
                            },
                        )
                    }
                }
            }
        }
        searchSectionItem(rightSection) {
            HookSectionCard(rightSection) {
                RightIconGroup(
                    enabled = enabled,
                    onDragStateChange = { dragging = it },
                    onOpen = { id ->
                        if (enabled) openDetail(context, openInHost, id)
                        else toast(context, R.string.sb_icon_disabled)
                    },
                )
            }
        }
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

@Composable
private fun RightIconGroup(
    enabled: Boolean,
    onDragStateChange: (Boolean) -> Unit,
    onOpen: (String) -> Unit,
) {
    val right = StatusBarIconRegistry.right
    val movable = remember(right) { right.filter { it.reorderable } }
    val firstMovable = right.indexOfFirst { it.reorderable }
    val lastMovable = right.indexOfLast { it.reorderable }
    val pinnedBefore = remember(right) {
        if (firstMovable > 0) right.take(firstMovable).filter { !it.reorderable } else emptyList()
    }
    val pinnedAfter = remember(right) {
        if (lastMovable >= 0) right.drop(lastMovable + 1).filter { !it.reorderable } else emptyList()
    }
    val defaultOrder = remember(movable) { movable.map { it.id } }
    val saved = ConfigState.string(StatusBarIconKeys.ORDER, "")
    var order by remember { mutableStateOf(loadOrder(saved, movable)) }
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var rowHeight by remember { mutableFloatStateOf(56f) }
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(saved) {
        if (dragId == null) order = loadOrder(saved, movable)
    }

    fun persistOrder() {
        val value = if (order == defaultOrder) "" else order.joinToString(",")
        ConfigState.set(StatusBarIconKeys.ORDER, value)
    }

    @Composable
    fun row(
        component: StatusBarIconComponent,
        dragHandle: Modifier? = null,
    ) {
        val dragging = dragId == component.id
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
                        rowHeight = it.size.height.toFloat().coerceAtLeast(1f)
                    },
                dragHandleModifier = dragHandle,
                onOpen = { onOpen(component.id) },
            )
        }
    }

    Column {
        pinnedBefore.forEach { component -> row(component) }

        order.forEach { id ->
            val component = movable.firstOrNull { it.id == id } ?: return@forEach
            val handle = if (!enabled) {
                null
            } else {
                Modifier.pointerInput(component.id, enabled) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        dragId = component.id
                        dragOffset = 0f
                        onDragStateChange(true)
                        var moved = false
                        try {
                            drag(down.id) { change ->
                                change.consume()
                                moved = true
                                dragOffset += change.position.y - change.previousPosition.y
                                val threshold = rowHeight * 0.55f
                                while (dragOffset > threshold) {
                                    val next = move(order, component.id, 1)
                                    if (next == order) {
                                        dragOffset = threshold
                                        break
                                    }
                                    order = next
                                    dragOffset -= rowHeight
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                while (dragOffset < -threshold) {
                                    val next = move(order, component.id, -1)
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
                            onDragStateChange(false)
                            if (moved) persistOrder()
                        }
                    }
                }
            }
            row(component, handle)
        }

        pinnedAfter.forEach { component -> row(component) }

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

private fun loadOrder(saved: String, movable: List<StatusBarIconComponent>): List<String> {
    val available = movable.map { it.id }
    val parsed = saved.split(',').map(String::trim).filter { it in available }
    return (parsed + available.filter { it !in parsed }).distinct()
}

private fun move(order: List<String>, id: String, delta: Int): List<String> {
    val current = order.indexOf(id)
    if (current < 0) return order
    val target = (current + delta).coerceIn(0, order.lastIndex)
    if (target == current) return order
    return order.toMutableList().apply {
        removeAt(current)
        add(target, id)
    }
}
