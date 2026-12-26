package cn.ianzb.hyperrefine.ui.component.statusbar

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.device.DeviceType
import cn.ianzb.hyperrefine.hook.systemui.statusbar.MobileTypePolicy
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconComponent
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconComponentConfig
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconSide
import cn.ianzb.hyperrefine.ui.util.isInDarkTheme
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal data class StatusBarPreviewItem(
    val component: StatusBarIconComponent,
    val config: StatusBarIconComponentConfig,
)

private val PreviewBarShape = RoundedCornerShape(10.dp)

@Stable
internal class StatusBarPreviewUiState(
    initialDarkBackground: Boolean,
    initialNetworkSpeedEnabled: Boolean = false,
) {
    var darkBackground by mutableStateOf(initialDarkBackground)
    var customizedAppearance by mutableStateOf(false)
    var networkSpeedEnabled by mutableStateOf(initialNetworkSpeedEnabled)
    var conditions by mutableStateOf(StatusBarPreviewConditions())
}

private const val STATUS_BAR_SHOW_NETWORK_SPEED = "status_bar_show_network_speed"

/** 主页面与详情页共享同一份模拟预览状态，进入详情再返回不会重置条件与外观选择。 */
internal object StatusBarPreviewStateStore {
    private var sharedState: StatusBarPreviewUiState? = null

    fun shared(darkBackground: Boolean, networkSpeedEnabled: Boolean): StatusBarPreviewUiState =
        sharedState ?: StatusBarPreviewUiState(darkBackground, networkSpeedEnabled).also {
            sharedState = it
        }

    internal fun resetForTest() {
        sharedState = null
    }
}

private fun readNetworkSpeedEnabled(context: Context): Boolean = runCatching {
    Settings.System.getInt(context.contentResolver, STATUS_BAR_SHOW_NETWORK_SPEED, 0) != 0
}.getOrDefault(false)

@Composable
private fun rememberNetworkSpeedEnabled(): Boolean {
    val context = LocalContext.current
    var enabled by remember(context) { mutableStateOf(readNetworkSpeedEnabled(context)) }
    DisposableEffect(context) {
        val resolver = context.contentResolver
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                enabled = readNetworkSpeedEnabled(context)
            }
        }
        val registered = runCatching {
            resolver.registerContentObserver(
                Settings.System.getUriFor(STATUS_BAR_SHOW_NETWORK_SPEED),
                false,
                observer,
            )
        }.isSuccess
        enabled = readNetworkSpeedEnabled(context)
        onDispose {
            if (registered) {
                try {
                    resolver.unregisterContentObserver(observer)
                } catch (_: RuntimeException) {
                }
            }
        }
    }
    return enabled
}

@Composable
internal fun rememberStatusBarPreviewUiState(): StatusBarPreviewUiState {
    val themeDark = isInDarkTheme()
    val networkSpeedEnabled = rememberNetworkSpeedEnabled()
    val state = remember { StatusBarPreviewStateStore.shared(themeDark, networkSpeedEnabled) }
    LaunchedEffect(themeDark) {
        if (!state.customizedAppearance) state.darkBackground = themeDark
    }
    LaunchedEffect(networkSpeedEnabled) {
        state.networkSpeedEnabled = networkSpeedEnabled
    }
    return state
}

/**
 * 状态栏样式实时预览条：左侧固定宿主区、右侧图标区，按设备实际顶部挖孔位置与尺寸留位。
 * 背景、图标与高亮随浅色/深色预览切换，尺寸与间距按 HyperOS 4 原生状态栏资源档位计算。
 */
@Composable
internal fun StatusBarPreviewBar(
    leftItems: List<StatusBarPreviewItem>,
    rightItems: List<StatusBarPreviewItem>,
    modifier: Modifier = Modifier,
    dimmed: Boolean = false,
    focusId: String? = null,
    darkBackground: Boolean = false,
    conditions: StatusBarPreviewConditions = StatusBarPreviewConditions(),
    deviceType: DeviceType = DeviceType.PHONE,
) {
    val configuration = LocalConfiguration.current
    val view = LocalView.current
    val cutout = remember(view, configuration) { readStatusBarPreviewCutout(view) }
    val metrics = remember(configuration.smallestScreenWidthDp, deviceType, cutout?.model) {
        statusBarPreviewMetrics(configuration.smallestScreenWidthDp, deviceType, cutout?.model)
    }
    val palette = remember(darkBackground) { statusBarPreviewColors(darkBackground) }
    val background = remember(palette) {
        Brush.linearGradient(
            colors = listOf(
                palette.backgroundStart,
                palette.backgroundMiddle,
                palette.backgroundEnd,
            ),
        )
    }
    val direction = LocalLayoutDirection.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(metrics.barHeightDp.dp)
            .graphicsLayer { alpha = if (dimmed) 0.55f else 1f }
            .clip(PreviewBarShape)
            .background(background),
    ) {
        if (leftItems.isEmpty() && rightItems.isEmpty()) {
            BasicText(
                text = stringResource(R.string.sb_icon_preview_empty),
                style = MiuixTheme.textStyles.footnote2.copy(
                    color = palette.content.copy(alpha = 0.7f),
                ),
                modifier = Modifier.align(Alignment.Center),
            )
            return@Box
        }
        val iconSize = metrics.iconSizeDp.dp
        val spacing = metrics.groupSpacingDp.dp
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val fullWidth = maxWidth
            val cutoutModel = metrics.cutout
            if (cutoutModel != null) {
                val freeSpans = statusBarPreviewCutoutFreeSpans(cutoutModel)
                if (freeSpans.isEmpty()) {
                    // 挖孔覆盖整条状态栏，无可用图标区间。
                } else if (freeSpans.size == 1) {
                    val span = freeSpans.single()
                    Box(
                        modifier = Modifier
                            .offset(x = fullWidth * span.startFraction)
                            .width(fullWidth * span.widthFraction)
                            .fillMaxHeight(),
                    ) {
                        StandardPreviewBarContent(
                            leftItems = leftItems,
                            rightItems = rightItems,
                            focusId = focusId,
                            iconSize = iconSize,
                            spacing = spacing,
                            direction = direction,
                            palette = palette,
                            conditions = conditions,
                            horizontalPadding = metrics.horizontalPaddingDp.dp,
                            endPadding = metrics.endPaddingDp.dp,
                        )
                    }
                } else {
                    val lastSpan = freeSpans.last()
                    val leftSpans = if (rightItems.isEmpty()) freeSpans else freeSpans.dropLast(1)
                    if (leftItems.isNotEmpty() && leftSpans.isNotEmpty()) {
                        CutoutAwareLeftPreviewRow(
                            items = leftItems,
                            spans = leftSpans,
                            focusId = focusId,
                            iconSize = iconSize,
                            spacing = spacing,
                            palette = palette,
                            conditions = conditions,
                            startPadding = metrics.horizontalPaddingDp.dp,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    if (rightItems.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .offset(x = fullWidth * lastSpan.startFraction)
                                .width(fullWidth * lastSpan.widthFraction)
                                .fillMaxHeight(),
                        ) {
                            RightPreviewGroup(
                                items = rightItems,
                                focusId = focusId,
                                iconSize = iconSize,
                                spacing = spacing,
                                direction = direction,
                                palette = palette,
                                conditions = conditions,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(end = metrics.endPaddingDp.dp),
                            )
                        }
                    }
                }
                StatusBarPreviewCutoutOverlay(
                    cutout = cutout,
                    color = palette.cutout,
                )
            } else {
                StandardPreviewBarContent(
                    leftItems = leftItems,
                    rightItems = rightItems,
                    focusId = focusId,
                    iconSize = iconSize,
                    spacing = spacing,
                    direction = direction,
                    palette = palette,
                    conditions = conditions,
                    horizontalPadding = metrics.horizontalPaddingDp.dp,
                    endPadding = metrics.endPaddingDp.dp,
                )
            }
        }
    }
}

@Composable
private fun StandardPreviewBarContent(
    leftItems: List<StatusBarPreviewItem>,
    rightItems: List<StatusBarPreviewItem>,
    focusId: String?,
    iconSize: Dp,
    spacing: Dp,
    direction: androidx.compose.ui.unit.LayoutDirection,
    palette: StatusBarPreviewColors,
    conditions: StatusBarPreviewConditions,
    horizontalPadding: Dp,
    endPadding: Dp,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val fullWidth = maxWidth
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leftItems.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .widthIn(max = fullWidth * 0.58f)
                        .padding(start = horizontalPadding)
                        .clipToBounds(),
                    horizontalArrangement = Arrangement.spacedBy(spacing),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    leftItems.forEach { item ->
                        PreviewBarItem(
                            item = item,
                            focusId = focusId,
                            focusItems = leftItems,
                            iconSize = iconSize,
                            palette = palette,
                            conditions = conditions,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
            RightPreviewGroup(
                items = rightItems,
                focusId = focusId,
                iconSize = iconSize,
                spacing = spacing,
                direction = direction,
                palette = palette,
                conditions = conditions,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(end = endPadding),
            )
        }
    }
}

@Composable
private fun CutoutAwareLeftPreviewRow(
    items: List<StatusBarPreviewItem>,
    spans: List<StatusBarPreviewCutoutSpan>,
    focusId: String?,
    iconSize: Dp,
    spacing: Dp,
    palette: StatusBarPreviewColors,
    conditions: StatusBarPreviewConditions,
    startPadding: Dp,
    modifier: Modifier = Modifier,
) {
    Layout(
        content = {
            items.forEach { item ->
                PreviewBarItem(
                    item = item,
                    focusId = focusId,
                    focusItems = items,
                    iconSize = iconSize,
                    palette = palette,
                    conditions = conditions,
                )
            }
        },
        modifier = modifier.clipToBounds(),
    ) { measurables, constraints ->
        val placeables = measurables.map {
            it.measure(Constraints(maxWidth = constraints.maxWidth, maxHeight = constraints.maxHeight))
        }
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val positions = statusBarPreviewItemPositions(
            itemWidths = placeables.map { it.width.toFloat() },
            spans = spans,
            containerWidthPx = width.toFloat(),
            startPaddingPx = startPadding.toPx(),
            spacingPx = spacing.toPx(),
        )
        layout(width, height) {
            placeables.forEachIndexed { index, placeable ->
                val x = positions.getOrNull(index)?.roundToInt() ?: width
                placeable.place(x, ((height - placeable.height) / 2f).roundToInt())
            }
        }
    }
}

@Composable
private fun RightPreviewGroup(
    items: List<StatusBarPreviewItem>,
    focusId: String?,
    iconSize: Dp,
    spacing: Dp,
    direction: androidx.compose.ui.unit.LayoutDirection,
    palette: StatusBarPreviewColors,
    conditions: StatusBarPreviewConditions,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) {
        Box(modifier = modifier)
        return
    }
    val scroll = rememberScrollState()
    LaunchedEffect(scroll.maxValue, items.size, direction, focusId) {
        if (focusId == null && scroll.maxValue > 0) scroll.scrollTo(scroll.maxValue)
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
            horizontalArrangement = Arrangement.spacedBy(spacing, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { item ->
                PreviewBarItem(
                    item = item,
                    focusId = focusId,
                    focusItems = items,
                    iconSize = iconSize,
                    palette = palette,
                    conditions = conditions,
                )
            }
        }
    }
}

@Composable
private fun PreviewBarItem(
    item: StatusBarPreviewItem,
    focusId: String?,
    focusItems: List<StatusBarPreviewItem>,
    iconSize: Dp,
    palette: StatusBarPreviewColors,
    conditions: StatusBarPreviewConditions,
) {
    val highlighted = focusId != null && item.component.id == focusId
    val requester = remember { BringIntoViewRequester() }
    if (highlighted) {
        val focusIndex = focusItems.indexOfFirst { it.component.id == item.component.id }
        LaunchedEffect(focusIndex) {
            requester.bringIntoView()
        }
    }
    val config = item.config
    val gaOffset = if (item.component.id == StatusBarIconRegistry.MOBILE_TYPE) {
        MobileTypePolicy.effectiveGaRightMargin(config)
    } else {
        0f
    }
    val insets = statusBarPreviewInsets(config, gaOffset)
    Box(
        modifier = Modifier
            .bringIntoViewRequester(requester)
            .padding(start = insets.startDp.dp, end = insets.endDp.dp)
            .graphicsLayer { translationX = insets.shiftXDp.dp.toPx() }
            .then(
                if (highlighted) {
                    Modifier.background(palette.highlight, RoundedCornerShape(10.dp))
                } else {
                    Modifier
                },
            )
            .padding(vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        StatusBarIconPreview(
            component = item.component,
            config = config,
            contentColor = palette.content,
            applyConfig = true,
            baseSize = iconSize,
            conditions = conditions,
            recolorContent = true,
            darkBackground = palette.isDark,
        )
    }
}

/** 浅色/深色外观与条件模拟控件，供主页面和详情页预览条共用。 */
@Composable
internal fun StatusBarPreviewControls(
    state: StatusBarPreviewUiState,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val themeDark = isInDarkTheme()
        val colors = MiuixTheme.colorScheme
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(colors.surfaceContainer)
                .padding(3.dp)
                .selectableGroup(),
        ) {
            val labels = listOf(R.string.sb_icon_preview_auto, R.string.sb_icon_preview_light, R.string.sb_icon_preview_dark)
            labels.forEachIndexed { index, label ->
                val chosen = if (!state.customizedAppearance) index == 0 else index == if (state.darkBackground) 2 else 1
                Box(
                    modifier = Modifier.weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (chosen) colors.surface else androidx.compose.ui.graphics.Color.Transparent)
                        .selectable(chosen, role = Role.RadioButton) {
                            state.customizedAppearance = index != 0
                            state.darkBackground = if (index == 0) themeDark else index == 2
                        }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        stringResource(label),
                        style = MiuixTheme.textStyles.footnote1.copy(
                            color = if (chosen) colors.onSurface else colors.onSurfaceVariantSummary,
                        ),
                    )
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val conditions = state.conditions
            PreviewChip(
                text = stringResource(R.string.sb_icon_preview_connected),
                selected = conditions.connected,
                onClick = { state.conditions = conditions.copy(connected = !conditions.connected) },
            )
            PreviewChip(
                text = stringResource(R.string.sb_icon_preview_enabled),
                selected = conditions.enabled,
                onClick = { state.conditions = conditions.copy(enabled = !conditions.enabled) },
            )
            PreviewChip(
                text = stringResource(R.string.sb_icon_preview_data_on),
                selected = conditions.dataOn,
                onClick = { state.conditions = conditions.copy(dataOn = !conditions.dataOn) },
            )
            PreviewChip(
                text = stringResource(R.string.sb_icon_preview_charging),
                selected = conditions.charging,
                onClick = { state.conditions = conditions.copy(charging = !conditions.charging) },
            )
            PreviewChip(
                text = stringResource(R.string.sb_icon_preview_traffic),
                selected = conditions.traffic,
                onClick = { state.conditions = conditions.copy(traffic = !conditions.traffic) },
            )
            PreviewChip(
                text = stringResource(R.string.sb_icon_preview_privacy),
                selected = conditions.privacyActive,
                onClick = {
                    state.conditions = conditions.copy(privacyActive = !conditions.privacyActive)
                },
            )
            PreviewChip(
                text = stringResource(R.string.sb_icon_preview_notifications),
                selected = conditions.hasNotifications,
                onClick = {
                    state.conditions = conditions.copy(hasNotifications = !conditions.hasNotifications)
                },
            )
            PreviewChip(
                text = stringResource(R.string.sb_icon_preview_alarm),
                selected = conditions.alarmWithin,
                onClick = { state.conditions = conditions.copy(alarmWithin = !conditions.alarmWithin) },
            )
        }
    }
}

@Composable
private fun PreviewChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val shape = RoundedCornerShape(50)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) colors.primary.copy(alpha = 0.12f) else colors.surfaceContainer)
            .toggleable(selected, role = Role.Checkbox) { onClick() }
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        BasicText(
            text = text,
            maxLines = 1,
            softWrap = false,
            style = MiuixTheme.textStyles.footnote1.copy(
                color = if (selected) colors.primary else colors.onSurfaceVariantSummary,
            ),
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** 当前窗口实际顶部挖孔的几何模型、原始矢量路径与窗口宽度。 */
private data class StatusBarPreviewCutoutVisual(
    val model: StatusBarPreviewCutout,
    val path: Path?,
    val windowWidthPx: Int,
)

@Composable
private fun StatusBarPreviewCutoutOverlay(
    cutout: StatusBarPreviewCutoutVisual?,
    color: Color,
) {
    if (cutout == null) return
    Canvas(modifier = Modifier.fillMaxSize()) {
        val cutoutScale = statusBarPreviewCutoutScale(size.width, cutout.windowWidthPx) ?: return@Canvas
        val path = cutout.path
        if (path != null) {
            // 路径坐标为窗口像素，横纵统一按预览宽度与窗口宽度比例缩放，保持挖孔原始宽高比。
            scale(
                scaleX = cutoutScale.x,
                scaleY = cutoutScale.y,
                pivot = Offset.Zero,
            ) {
                drawPath(path, color)
            }
            return@Canvas
        }
        cutout.model.shapes.forEach { shape ->
            val left = size.width * shape.leftFraction
            val top = (shape.topDp.dp.toPx() * cutoutScale.x).coerceIn(0f, size.height)
            val width = size.width * shape.widthFraction
            val height = minOf(shape.heightDp.dp.toPx() * cutoutScale.x, size.height - top)
            if (width > 0f && height > 0f) {
                drawRect(
                    color = color,
                    topLeft = Offset(left, top),
                    size = Size(width, height),
                )
            }
        }
    }
}

/** 读取当前窗口实际顶部挖孔与原生轮廓路径；没有顶部挖孔时不预留假挖孔。 */
private fun readStatusBarPreviewCutout(view: View): StatusBarPreviewCutoutVisual? {
    if (view.isInEditMode) return null
    val density = view.resources.displayMetrics.density
    val context = view.context
    val windowManager = runCatching {
        (context.findActivity() ?: context).getSystemService(WindowManager::class.java)
    }.getOrNull() ?: return null
    val metrics = runCatching { windowManager.currentWindowMetrics }.getOrNull() ?: return null
    val displayCutout = metrics.windowInsets.displayCutout ?: return null
    val rects = displayCutout.boundingRects.map { rect ->
        StatusBarPreviewCutoutRect(rect.left, rect.top, rect.right, rect.bottom)
    }
    val model = statusBarPreviewCutout(
        windowWidthPx = metrics.bounds.width(),
        windowHeightPx = metrics.bounds.height(),
        rects = rects,
        density = density,
    ) ?: return null
    val path = runCatching {
        displayCutout.cutoutPath?.takeIf { !it.isEmpty }?.asComposePath()
    }.getOrNull()
    return StatusBarPreviewCutoutVisual(
        model = model,
        path = path,
        windowWidthPx = metrics.bounds.width(),
    )
}

/** 详情页预览条：目标组件位于所属侧，另一侧提供少量上下文图标。 */
@Composable
internal fun StatusBarIconDetailPreviewBar(
    component: StatusBarIconComponent,
    config: StatusBarIconComponentConfig,
    modifier: Modifier = Modifier,
    darkBackground: Boolean = false,
    conditions: StatusBarPreviewConditions = StatusBarPreviewConditions(),
    deviceType: DeviceType = DeviceType.PHONE,
    networkSpeedEnabled: Boolean = false,
) {
    val environment = StatusBarPreviewEnvironment(deviceType, networkSpeedEnabled)
    fun previewItem(id: String, itemConfig: StatusBarIconComponentConfig? = null): StatusBarPreviewItem? {
        val item = StatusBarIconRegistry.byId(id) ?: return null
        val resolved = itemConfig ?: currentComponentConfig(id)
        return if (isStatusBarPreviewVisible(item, resolved, conditions, environment)) {
            StatusBarPreviewItem(item, resolved)
        } else {
            null
        }
    }
    val target = previewItem(component.id, config)
    val leftItems = if (component.side == StatusBarIconSide.LEFT) {
        listOfNotNull(target)
    } else {
        listOfNotNull(
            previewItem(StatusBarIconRegistry.CLOCK),
            previewItem(StatusBarIconRegistry.NOTIFICATIONS),
        )
    }
    val rightItems = when {
        component.side == StatusBarIconSide.LEFT -> listOfNotNull(
            previewItem(StatusBarIconRegistry.BATTERY),
            previewItem(StatusBarIconRegistry.PRIVACY),
        )
        component.id == StatusBarIconRegistry.BATTERY -> listOfNotNull(
            target,
            previewItem(StatusBarIconRegistry.PRIVACY),
        )
        component.id == StatusBarIconRegistry.PRIVACY -> listOfNotNull(
            previewItem(StatusBarIconRegistry.BATTERY),
            target,
        )
        else -> listOfNotNull(
            target,
            previewItem(StatusBarIconRegistry.BATTERY),
            previewItem(StatusBarIconRegistry.PRIVACY),
        )
    }
    StatusBarPreviewBar(
        leftItems = leftItems,
        rightItems = rightItems,
        modifier = modifier,
        focusId = if (target != null) component.id else null,
        darkBackground = darkBackground,
        conditions = conditions,
        deviceType = deviceType,
    )
}
