package cn.ianzb.hyperrefine.ui.component.statusbar

import android.content.Context
import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StackedSignalDrawable
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarExtraKeys
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconComponent
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconComponentConfig
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconConfigParser
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconDisplayPolicy
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconCondition
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconGroup
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconLogic
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconMode
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconPrefsSource
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry
import cn.ianzb.hyperrefine.hook.systemui.statusbar.MobileTypePolicy
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarKeys
import cn.ianzb.hyperrefine.prefs.ConfigState
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.theme.MiuixTheme

@StringRes
fun componentTitleRes(id: String): Int = when (id) {
    StatusBarIconRegistry.CLOCK -> R.string.sb_icon_clock
    StatusBarIconRegistry.PAD_CLOCK -> R.string.sb_icon_pad_clock
    StatusBarIconRegistry.OPERATOR -> R.string.sb_icon_operator
    StatusBarIconRegistry.PRIVACY -> R.string.sb_icon_privacy
    StatusBarIconRegistry.NOTIFICATIONS -> R.string.sb_icon_notifications
    StatusBarIconRegistry.NETWORK_SPEED -> R.string.sb_icon_network_speed
    StatusBarIconRegistry.WIFI -> R.string.sb_icon_wifi
    StatusBarIconRegistry.MOBILE -> R.string.sb_icon_mobile
    StatusBarIconRegistry.MOBILE_TYPE -> R.string.sb_icon_mobile_type
    StatusBarIconRegistry.BLUETOOTH -> R.string.sb_icon_bluetooth
    StatusBarIconRegistry.ALARM -> R.string.sb_icon_alarm
    StatusBarIconRegistry.BATTERY -> R.string.sb_icon_battery
    StatusBarIconRegistry.LOCATION -> R.string.sb_icon_location
    StatusBarIconRegistry.HEADSET -> R.string.sb_icon_headset
    StatusBarIconRegistry.VPN -> R.string.sb_icon_vpn
    StatusBarIconRegistry.ZEN -> R.string.sb_icon_zen
    StatusBarIconRegistry.MUTE -> R.string.sb_icon_mute
    StatusBarIconRegistry.AIRPLANE -> R.string.sb_icon_airplane
    StatusBarIconRegistry.HOTSPOT -> R.string.sb_icon_hotspot
    StatusBarIconRegistry.ETHERNET -> R.string.sb_icon_ethernet
    StatusBarIconRegistry.NFC -> R.string.sb_icon_nfc
    StatusBarIconRegistry.CAST -> R.string.sb_icon_cast
    StatusBarIconRegistry.IME -> R.string.sb_icon_ime
    StatusBarIconRegistry.MANAGED_PROFILE -> R.string.sb_icon_managed_profile
    StatusBarIconRegistry.MICPHONE -> R.string.sb_icon_micphone
    StatusBarIconRegistry.MIKEY -> R.string.sb_icon_mikey
    StatusBarIconRegistry.PRIVACY_MODE -> R.string.sb_icon_privacy_mode
    StatusBarIconRegistry.GPS -> R.string.sb_icon_gps
    StatusBarIconRegistry.SECOND_SPACE -> R.string.sb_icon_second_space
    StatusBarIconRegistry.STEALTH -> R.string.sb_icon_stealth
    StatusBarIconRegistry.TTY -> R.string.sb_icon_tty
    StatusBarIconRegistry.BLUETOOTH_BATTERY -> R.string.sb_icon_bluetooth_battery
    StatusBarIconRegistry.SOUND_BOX_GROUP -> R.string.sb_icon_sound_box_group
    StatusBarIconRegistry.STEREO -> R.string.sb_icon_stereo
    StatusBarIconRegistry.SOUND_BOX_SCREEN -> R.string.sb_icon_sound_box_screen
    StatusBarIconRegistry.SOUND_BOX -> R.string.sb_icon_sound_box
    StatusBarIconRegistry.WIRELESS_HEADSET -> R.string.sb_icon_wireless_headset
    StatusBarIconRegistry.VOLUME -> R.string.sb_icon_volume
    StatusBarIconRegistry.DIST_COMPUTE -> R.string.sb_icon_dist_compute
    StatusBarIconRegistry.CAMERA -> R.string.sb_icon_camera
    StatusBarIconRegistry.GLASSES -> R.string.sb_icon_glasses
    StatusBarIconRegistry.CAR -> R.string.sb_icon_car
    StatusBarIconRegistry.TV -> R.string.sb_icon_tv
    StatusBarIconRegistry.PC -> R.string.sb_icon_pc
    StatusBarIconRegistry.PAD -> R.string.sb_icon_pad
    StatusBarIconRegistry.PHONE -> R.string.sb_icon_phone
    StatusBarIconRegistry.NO_SIM -> R.string.sb_icon_no_sim
    else -> R.string.sb_icon_title
}

@StringRes
fun statusBarIconGroupTitleRes(group: StatusBarIconGroup): Int = when (group) {
    StatusBarIconGroup.TIME_TEXT -> R.string.sb_group_time_text
    StatusBarIconGroup.NETWORK_CONNECTIVITY -> R.string.sb_group_network
    StatusBarIconGroup.BATTERY_CHARGING -> R.string.sb_group_battery
    StatusBarIconGroup.SYSTEM_STATUS -> R.string.sb_group_system
    StatusBarIconGroup.PRIVACY_PROMPT -> R.string.sb_group_privacy
}

@StringRes
fun categoryTitleRes(id: String): Int =
    StatusBarIconRegistry.byId(id)?.let { statusBarIconGroupTitleRes(it.group) } ?: R.string.sb_category_status

@StringRes
fun modeTitleRes(mode: String): Int = when (StatusBarIconMode.from(mode)) {
    StatusBarIconMode.SYSTEM -> R.string.sb_mode_system
    StatusBarIconMode.ALWAYS -> R.string.sb_mode_always
    StatusBarIconMode.CC_ONLY_HIDE -> R.string.sb_mode_cc_only_hide
    StatusBarIconMode.CC_ONLY_SHOW -> R.string.sb_mode_cc_only_show
    StatusBarIconMode.HIDDEN -> R.string.sb_mode_hidden
}

@StringRes
fun conditionTitleRes(condition: String): Int = when (StatusBarIconCondition.from(condition)) {
    StatusBarIconCondition.NONE -> R.string.sb_cond_none
    StatusBarIconCondition.CONNECTED -> R.string.sb_cond_connected
    StatusBarIconCondition.DISCONNECTED -> R.string.sb_cond_disconnected
    StatusBarIconCondition.ENABLED -> R.string.sb_cond_enabled
    StatusBarIconCondition.DISABLED -> R.string.sb_cond_disabled
    StatusBarIconCondition.DATA_ON -> R.string.sb_cond_data_on
    StatusBarIconCondition.DATA_OFF -> R.string.sb_cond_data_off
    StatusBarIconCondition.ALARM_WITHIN -> R.string.sb_cond_alarm_within
    StatusBarIconCondition.NO_ALARM -> R.string.sb_cond_no_alarm
    StatusBarIconCondition.CHARGING -> R.string.sb_cond_charging
    StatusBarIconCondition.NOT_CHARGING -> R.string.sb_cond_not_charging
    StatusBarIconCondition.TRAFFIC -> R.string.sb_cond_traffic
    StatusBarIconCondition.NO_TRAFFIC -> R.string.sb_cond_no_traffic
    StatusBarIconCondition.HAS_NOTIFICATIONS -> R.string.sb_cond_has_notifications
    StatusBarIconCondition.NO_NOTIFICATIONS -> R.string.sb_cond_no_notifications
}

@StringRes
fun logicTitleRes(logic: String): Int = when (StatusBarIconLogic.from(logic)) {
    StatusBarIconLogic.DEFAULT -> R.string.sb_logic_default
    StatusBarIconLogic.INVERTED -> R.string.sb_logic_inverted
    StatusBarIconLogic.CUSTOM -> R.string.sb_logic_custom
}

/** 统一显示条件下的展示文案。 */
@StringRes
fun displayTitleRes(value: String): Int =
    if (value.startsWith("condition:")) {
        conditionTitleRes(value.removePrefix("condition:"))
    } else {
        modeTitleRes(value)
    }

fun effectiveDisplay(config: StatusBarIconComponentConfig): String =
    StatusBarIconDisplayPolicy.effectiveDisplay(config)

fun effectiveDisplay(component: StatusBarIconComponent, config: StatusBarIconComponentConfig): String =
    StatusBarIconDisplayPolicy.effectiveDisplay(component, config)

private object ConfigStatePrefsSource : StatusBarIconPrefsSource {
    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        ConfigState.bool(key, defaultValue)

    override fun getString(key: String, defaultValue: String?): String? =
        when (val value = ConfigState.get(key)) {
            is String -> value
            else -> defaultValue
        }

    override fun getFloat(key: String, defaultValue: Float): Float =
        ConfigState.float(key, defaultValue)

    override fun getIntFlexible(key: String, defaultValue: Int): Int =
        when (val value = ConfigState.get(key)) {
            is Number -> value.toInt()
            is String -> value.toIntOrNull() ?: defaultValue
            else -> defaultValue
        }
}

fun currentComponentConfig(id: String): StatusBarIconComponentConfig =
    StatusBarIconConfigParser.parseComponent(id, ConfigStatePrefsSource)

/**
 * 状态栏图标预览。
 *
 * 列表行使用默认尺寸与简短样例；`applyConfig = true` 时按当前配置应用缩放、透明度、
 * 偏移、字号字重、时间格式和网速样式，供实时状态栏预览条与详情页使用。
 */
@Composable
internal fun StatusBarIconPreview(
    component: StatusBarIconComponent,
    modifier: Modifier = Modifier,
    config: StatusBarIconComponentConfig? = null,
    contentColor: Color? = null,
    applyConfig: Boolean = false,
    baseSize: Dp = 24.dp,
    conditions: StatusBarPreviewConditions = StatusBarPreviewConditions(),
    recolorContent: Boolean = false,
    darkBackground: Boolean = false,
) {
    val resolved = config ?: currentComponentConfig(component.id)
    val color = contentColor ?: MiuixTheme.colorScheme.onSurface
    val scale = if (applyConfig) resolved.scale.coerceIn(0.3f, 3f) else 1f
    val alpha = if (applyConfig) resolved.alpha.coerceIn(0f, 1f) else 1f
    val offsetY = if (applyConfig) resolved.offsetY.coerceIn(-24f, 24f) else 0f
    val glyphHeight = if (applyConfig) baseSize * (20f / 13f) else baseSize
    val nativeName = systemPreviewIcon(component.id, conditions)
    Box(
        modifier = modifier
            .then(if (applyConfig) Modifier else Modifier.defaultMinSize(minWidth = 36.dp, minHeight = 28.dp))
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.alpha = alpha
                translationY = offsetY * density
            },
        contentAlignment = Alignment.Center,
    ) {
        when (component.id) {
            StatusBarIconRegistry.CLOCK -> {
                val patternKey = StatusBarIconKeys.CLOCK_PATTERN_STATUS
                PreviewText(
                    text = clockPreviewText(
                        componentId = component.id,
                        customEnabled = ConfigState.bool(StatusBarIconKeys.clockCustom(patternKey), false),
                        pattern = ConfigState.string(patternKey, ""),
                    ),
                    componentId = component.id,
                    config = resolved,
                    applyConfig = applyConfig,
                    color = color,
                )
            }

            StatusBarIconRegistry.PAD_CLOCK -> {
                val patternKey = StatusBarIconKeys.CLOCK_PATTERN_PAD
                PreviewText(
                    text = clockPreviewText(
                        componentId = component.id,
                        customEnabled = ConfigState.bool(StatusBarIconKeys.clockCustom(patternKey), false),
                        pattern = ConfigState.string(patternKey, ""),
                    ),
                    componentId = component.id,
                    config = resolved,
                    applyConfig = applyConfig,
                    color = color,
                )
            }

            StatusBarIconRegistry.NETWORK_SPEED -> NetworkSpeedPreview(
                componentId = component.id,
                config = resolved,
                applyConfig = applyConfig,
                color = color,
                active = conditions.traffic,
            )

            StatusBarIconRegistry.OPERATOR -> PreviewText(
                text = stringResource(R.string.sb_icon_carrier_sample),
                componentId = component.id,
                config = resolved,
                applyConfig = applyConfig,
                color = color,
            )

            StatusBarIconRegistry.MOBILE_TYPE -> MobileTypePreview(
                config = resolved,
                applyConfig = applyConfig,
                color = color,
            )

            StatusBarIconRegistry.BATTERY -> SystemPreviewGlyph(
                if (conditions.charging) "charging" else "battery", glyphHeight, color,
                stringResource(componentTitleRes(component.id)),
            ) {
                BatteryPreview(color, Modifier.size(glyphHeight * 1.4f, glyphHeight), conditions.charging)
            }

            StatusBarIconRegistry.PRIVACY -> PrivacyPreview(glyphHeight)

            else -> {
                val mobile = component.id == StatusBarIconRegistry.MOBILE
                val hideActivity = when (component.id) {
                    StatusBarIconRegistry.MOBILE -> ConfigState.bool(StatusBarExtraKeys.MOBILE_ACTIVITY, false)
                    StatusBarIconRegistry.WIFI -> ConfigState.bool(StatusBarKeys.WIFI_ACTIVITY, false)
                    else -> true
                }
                val activity = if (applyConfig && !hideActivity) previewActivity(component.id, conditions) else null
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (mobile && activity != null) SystemPreviewGlyph(activity, glyphHeight, color, null) {}
                    if (mobile && ConfigState.string(StatusBarKeys.DUAL_MODE, StatusBarKeys.DUAL_HIDDEN) == StatusBarKeys.DUAL_ALWAYS) {
                        StackedPreview(glyphHeight, color, applyConfig, conditions.enabled)
                    } else if (nativeName != null) {
                        SystemPreviewGlyph(nativeName, glyphHeight, color, stringResource(componentTitleRes(component.id))) {
                            FallbackPreview(component, baseSize, color, recolorContent, darkBackground)
                        }
                    } else {
                        FallbackPreview(component, baseSize, color, recolorContent, darkBackground)
                    }
                    if (!mobile && activity != null) SystemPreviewGlyph(activity, glyphHeight, color, null) {}
                }
            }
        }
    }
}

@Composable
private fun StackedPreview(height: Dp, color: Color, applyConfig: Boolean, enabled: Boolean) {
    val density = LocalDensity.current.density
    val argb = color.toArgb()
    val level = if (enabled) 4 else 0
    val signal = remember(density, argb, level) { StackedSignalDrawable(density, level, level, argb) }
    val scale = if (applyConfig) ConfigState.float(StatusBarKeys.DUAL_SCALE, 1f).coerceIn(0.5f, 2f) else 1f
    val start = if (applyConfig) ConfigState.float(StatusBarKeys.DUAL_LEFT_GAP, 0f).coerceIn(0f, 8f) else 0f
    val end = if (applyConfig) ConfigState.float(StatusBarKeys.DUAL_RIGHT_GAP, 0f).coerceIn(0f, 8f) else 0f
    Canvas(Modifier.padding(start = start.dp, end = end.dp).size(height * 0.8f, height)) {
        signal.setBounds(0, 0, size.width.toInt(), size.height.toInt())
        signal.update(level, level, argb, scale, 0f)
        signal.draw(drawContext.canvas.nativeCanvas)
    }
}

@Composable
private fun FallbackPreview(
    component: StatusBarIconComponent, baseSize: Dp, color: Color, recolorContent: Boolean, darkBackground: Boolean,
) {
    val context = LocalContext.current
    val iconRes = remember(component.id) { xiaomiIconRes(component.id) }
    val contentArgb = color.toArgb()
    val bitmap = remember(iconRes, contentArgb, recolorContent, darkBackground, context) {
        iconRes?.let { res ->
            val source = loadLocalBitmap(context, res) ?: return@remember null
            if (recolorContent) {
                loadPreviewBitmap(source, res, contentArgb, darkBackground)
            } else {
                source
            }
        }
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = stringResource(componentTitleRes(component.id)),
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(baseSize),
        )
    } else {
        MonogramIcon(component.id, baseSize, color)
    }
}

@Composable
private fun PreviewText(
    text: String,
    componentId: String,
    config: StatusBarIconComponentConfig,
    applyConfig: Boolean,
    color: Color,
) {
    val baseStyle = MiuixTheme.textStyles.footnote2
    val style = if (applyConfig) {
        val size = statusBarPreviewTextSize(componentId, config).sp
        baseStyle.copy(
            color = color,
            fontSize = size,
            lineHeight = (size.value * 1.18f).sp,
            fontWeight = previewFontWeight(componentId, config),
        )
    } else {
        baseStyle.copy(color = color)
    }
    BasicText(
        text = text,
        maxLines = 1,
        softWrap = false,
        style = style,
    )
}

@Composable
private fun MobileTypePreview(
    config: StatusBarIconComponentConfig,
    applyConfig: Boolean,
    color: Color,
) {
    val baseStyle = MiuixTheme.textStyles.footnote2
    val mainSizeSp: Float
    val subSizeSp: Float
    val dropDp: Float
    val weight: FontWeight
    if (applyConfig) {
        mainSizeSp = statusBarPreviewTextSize(StatusBarIconRegistry.MOBILE_TYPE, config)
        subSizeSp = MobileTypePolicy.effectiveSubscriptSize(config)
        dropDp = MobileTypePolicy.effectiveSubscriptDrop(config)
        weight = previewFontWeight(StatusBarIconRegistry.MOBILE_TYPE, config)
    } else {
        mainSizeSp = baseStyle.fontSize.value.coerceAtLeast(8f)
        subSizeSp = mainSizeSp * (MobileTypePolicy.DEFAULT_SUBSCRIPT_SIZE /
            MobileTypePolicy.DEFAULT_FONT_SIZE)
        dropDp = mainSizeSp * (MobileTypePolicy.DEFAULT_SUBSCRIPT_DROP /
            MobileTypePolicy.DEFAULT_FONT_SIZE)
        weight = baseStyle.fontWeight ?: FontWeight.Normal
    }
    val mainStyle = baseStyle.copy(
        color = color,
        fontSize = mainSizeSp.sp,
        lineHeight = (mainSizeSp * 1.18f).sp,
        fontWeight = weight,
    )
    val subStyle = baseStyle.copy(
        color = color,
        fontSize = subSizeSp.sp,
        lineHeight = (subSizeSp * 1.18f).sp,
        fontWeight = weight,
    )
    val baselineShift = (0.78f * (mainSizeSp - subSizeSp) + dropDp).coerceAtLeast(0f)
    Row(verticalAlignment = Alignment.Top) {
        BasicText(
            text = "5G",
            maxLines = 1,
            softWrap = false,
            style = mainStyle,
        )
        BasicText(
            text = "A",
            maxLines = 1,
            softWrap = false,
            style = subStyle,
            modifier = Modifier.padding(top = baselineShift.dp),
        )
    }
}

@Composable
private fun NetworkSpeedPreview(
    componentId: String,
    config: StatusBarIconComponentConfig,
    applyConfig: Boolean,
    color: Color,
    active: Boolean = true,
) {
    if (!applyConfig) {
        BasicText(
            text = if (active) "1.2M" else "0",
            maxLines = 1,
            softWrap = false,
            style = MiuixTheme.textStyles.footnote2.copy(color = color),
        )
        return
    }
    val lines = networkSpeedPreviewLines(config, active)
    val size = statusBarPreviewTextSize(componentId, config).sp
    val style = MiuixTheme.textStyles.footnote2.copy(
        color = color,
        fontSize = size,
        lineHeight = (size.value * 1.12f).sp,
        fontWeight = previewFontWeight(componentId, config),
    )
    val unitStyle = style.copy(
        fontSize = (size.value * 0.914f).sp,
        lineHeight = (size.value * 1.12f * 0.914f).sp,
    )
    val rowGap = config.speedRowGap.coerceIn(-4f, 12f)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        lines.forEachIndexed { index, line ->
            // 双排行间距允许负值；用绘制位移而非负 spacing，避免布局参数拒绝负间距。
            val rowShift = if (lines.size > 1) {
                if (index == 0) -rowGap / 2f else rowGap / 2f
            } else {
                0f
            }
            val rowModifier = Modifier.graphicsLayer { translationY = rowShift * density }
            val parts = if (config.speedStyle == "system") line.split(' ', limit = 2) else emptyList()
            if (parts.size == 2 && parts[1].isNotEmpty()) {
                // 系统样式保持原生数值与单位大小差异（约 7dp / 6.4dp）。
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = rowModifier,
                ) {
                    BasicText(
                        text = parts[0],
                        maxLines = 1,
                        softWrap = false,
                        style = style,
                    )
                    BasicText(
                        text = parts[1],
                        maxLines = 1,
                        softWrap = false,
                        style = unitStyle,
                        modifier = Modifier.padding(start = 1.6.dp),
                    )
                }
            } else {
                BasicText(
                    text = line,
                    maxLines = 1,
                    softWrap = false,
                    style = style,
                    modifier = rowModifier,
                )
            }
        }
    }
}

private fun previewFontWeight(
    componentId: String,
    config: StatusBarIconComponentConfig,
): FontWeight {
    val weight = if (config.fontWeight in 100..900) {
        config.fontWeight
    } else {
        StatusBarIconRegistry.recommendedFontWeight(componentId)
    }
    return FontWeight(weight)
}

@Composable
private fun MonogramIcon(componentId: String, baseSize: Dp, color: Color) {
    val label = remember(componentId) {
        when (componentId) {
            StatusBarIconRegistry.ETHERNET -> "ETH"
            StatusBarIconRegistry.IME -> "IME"
            StatusBarIconRegistry.TTY -> "TTY"
            else -> componentId.split('_')
                .mapNotNull { part -> part.firstOrNull()?.uppercaseChar() }
                .take(2)
                .joinToString("")
        }
    }
    Box(
        modifier = Modifier
            .size(baseSize)
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(percent = 30)),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = label,
            maxLines = 1,
            softWrap = false,
            style = MiuixTheme.textStyles.footnote2.copy(
                color = color,
                fontSize = (if (label.length > 2) 6 else 8).sp,
                lineHeight = 9.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        )
    }
}

/** 状态栏电池使用稳定的样例电量与可切换充电状态自绘，避免预览随设备电量跳动。 */
@Composable
private fun BatteryPreview(
    color: Color = MiuixTheme.colorScheme.onSurface,
    modifier: Modifier = Modifier.size(24.dp),
    charging: Boolean = false,
) {
    val charge = STATUS_BAR_PREVIEW_BATTERY_LEVEL
    val fillColor = if (charging) Color(0xFF1DCD3A) else color
    Canvas(modifier) {
        val stroke = size.minDimension * 0.085f
        val bodyLeft = size.width * 0.04f
        val bodyTop = size.height * 0.24f
        val bodyWidth = size.width * 0.78f
        val bodyHeight = size.height * 0.52f
        drawRoundRect(
            color = color,
            topLeft = Offset(bodyLeft, bodyTop),
            size = Size(bodyWidth, bodyHeight),
            cornerRadius = CornerRadius(size.minDimension * 0.14f),
            style = Stroke(stroke),
        )
        val capWidth = size.width * 0.08f
        val capHeight = bodyHeight * 0.42f
        drawRoundRect(
            color = color,
            topLeft = Offset(bodyLeft + bodyWidth + stroke * 0.5f, bodyTop + (bodyHeight - capHeight) / 2f),
            size = Size(capWidth, capHeight),
            cornerRadius = CornerRadius(capWidth / 2f),
        )
        val inset = stroke * 1.1f
        val fillWidth = (bodyWidth - inset * 2f).coerceAtLeast(0f) * charge
        if (fillWidth > 0f) {
            drawRoundRect(
                color = fillColor,
                topLeft = Offset(bodyLeft + inset, bodyTop + inset),
                size = Size(fillWidth, (bodyHeight - inset * 2f).coerceAtLeast(0f)),
                cornerRadius = CornerRadius(size.minDimension * 0.06f),
            )
        }
        if (charging) {
            val centerX = bodyLeft + bodyWidth / 2f
            val centerY = bodyTop + bodyHeight / 2f
            val bolt = Path().apply {
                moveTo(centerX + size.minDimension * 0.055f, centerY - size.minDimension * 0.15f)
                lineTo(centerX - size.minDimension * 0.075f, centerY + size.minDimension * 0.02f)
                lineTo(centerX + size.minDimension * 0.005f, centerY + size.minDimension * 0.02f)
                lineTo(centerX - size.minDimension * 0.045f, centerY + size.minDimension * 0.16f)
                lineTo(centerX + size.minDimension * 0.085f, centerY - size.minDimension * 0.025f)
                lineTo(centerX + size.minDimension * 0.015f, centerY - size.minDimension * 0.025f)
                close()
            }
            drawPath(bolt, Color.White)
        }
    }
}

/** 持续使用时显示系统隐私点。展开提示由系统动态提供，不假设相机与麦克风同时启用。 */
@Composable
private fun PrivacyPreview(height: Dp) {
    val dotSize = height * (6.545f / 20f)
    Box(
        modifier = Modifier.padding(start = height * 0.15f),
        contentAlignment = Alignment.Center,
    ) {
        SystemPreviewGlyph(
            PRIVACY_DOT, dotSize, null, stringResource(R.string.sb_icon_privacy),
        ) {
            Canvas(Modifier.size(dotSize)) { drawCircle(Color(0xFF3DDC84)) }
        }
    }
}

/**
 * 标准设置行：图标 + 名称 + 分类/状态摘要 + 可选排序手柄 + 箭头。
 *
 * 外层必须由 `HookSectionCard` 的 Card 包裹，不能在这里再套 Card 或硬编码卡片间距。
 */
@Composable
fun StatusBarIconRow(
    component: StatusBarIconComponent,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    dragHandleModifier: Modifier? = null,
    onOpen: () -> Unit,
) {
    val config = currentComponentConfig(component.id)
    val display = if (component.id == StatusBarIconRegistry.MOBILE_TYPE && !config.standalone) {
        stringResource(R.string.sb_icon_component_disabled)
    } else {
        stringResource(displayTitleRes(effectiveDisplay(component, config)))
    }
    val category = stringResource(categoryTitleRes(component.id))
    val actionColor = if (enabled) {
        MiuixTheme.colorScheme.onSurfaceVariantActions
    } else {
        MiuixTheme.colorScheme.disabledOnSecondaryVariant
    }

    BasicComponent(
        modifier = modifier,
        title = stringResource(componentTitleRes(component.id)),
        summary = listOf(category, display).joinToString(" · "),
        enabled = enabled,
        onClick = onOpen,
        startAction = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 抓手放到最左侧，右手滑动页面时不会误触拖动。
                if (dragHandleModifier != null) {
                    val dragLabel = stringResource(R.string.sb_icon_drag_handle)
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .semantics { contentDescription = dragLabel }
                            .then(dragHandleModifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(modifier = Modifier.size(20.dp)) {
                            val radius = 1.5.dp.toPx()
                            val xs = listOf(size.width * 0.32f, size.width * 0.68f)
                            val ys = listOf(
                                size.height * 0.25f,
                                size.height * 0.5f,
                                size.height * 0.75f,
                            )
                            xs.forEach { x ->
                                ys.forEach { y ->
                                    drawCircle(
                                        color = actionColor,
                                        radius = radius,
                                        center = Offset(x, y),
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                }
                Box(modifier = Modifier.padding(end = 12.dp).alpha(if (enabled) 1f else 0.45f)) {
                    StatusBarIconPreview(component)
                }
            }
        },
        endActions = {
            Icon(
                imageVector = MiuixIcons.Symbol.ChevronForward.toImageVector(),
                contentDescription = null,
                tint = actionColor,
                modifier = Modifier.size(16.dp),
            )
        },
    )
}

/**
 * 普通图标预览使用 MIUI 状态栏资源，而不是直接取 SystemUI 的
 * `stat_sys_*`（后者在部分版本是 AOSP 风格或带信号底的合成图）；隐私/电池单独按原生状态自绘。
 */
@DrawableRes
private fun xiaomiIconRes(id: String): Int? = when (id) {
    StatusBarIconRegistry.NOTIFICATIONS -> R.drawable.ic_stat_sys_compound
    StatusBarIconRegistry.NETWORK_SPEED -> R.drawable.ic_stat_sys_net_speed
    StatusBarIconRegistry.WIFI -> R.drawable.ic_stat_sys_wifi
    StatusBarIconRegistry.MOBILE -> R.drawable.ic_stat_sys_mobile
    StatusBarIconRegistry.BLUETOOTH -> R.drawable.ic_stat_sys_bluetooth
    StatusBarIconRegistry.ALARM -> R.drawable.ic_stat_sys_alarm_clock
    StatusBarIconRegistry.LOCATION -> R.drawable.ic_stat_sys_location
    StatusBarIconRegistry.GPS -> R.drawable.ic_stat_sys_location
    StatusBarIconRegistry.HEADSET -> R.drawable.ic_stat_sys_headset
    StatusBarIconRegistry.VPN -> R.drawable.ic_stat_sys_vpn
    StatusBarIconRegistry.ZEN -> R.drawable.ic_stat_sys_zen
    StatusBarIconRegistry.MUTE -> R.drawable.ic_stat_sys_call_mute
    StatusBarIconRegistry.VOLUME -> R.drawable.ic_stat_sys_volume
    StatusBarIconRegistry.AIRPLANE -> R.drawable.ic_stat_sys_airplane
    StatusBarIconRegistry.HOTSPOT -> R.drawable.ic_stat_sys_hotspot
    StatusBarIconRegistry.NFC -> R.drawable.ic_stat_sys_nfc
    StatusBarIconRegistry.PRIVACY_MODE -> R.drawable.ic_stat_sys_privacy_notice
    StatusBarIconRegistry.MICPHONE -> R.drawable.ic_stat_sys_micphone
    StatusBarIconRegistry.SECOND_SPACE -> R.drawable.ic_stat_sys_second_space
    StatusBarIconRegistry.STEALTH -> R.drawable.ic_stat_sys_stealth
    StatusBarIconRegistry.BLUETOOTH_BATTERY ->
        R.drawable.ic_stat_sys_bluetooth_handsfree_battery
    StatusBarIconRegistry.SOUND_BOX_GROUP -> R.drawable.ic_stat_sys_sound_box_group
    StatusBarIconRegistry.STEREO -> R.drawable.ic_stat_sys_stereo
    StatusBarIconRegistry.SOUND_BOX_SCREEN -> R.drawable.ic_stat_sys_sound_box_screen
    StatusBarIconRegistry.SOUND_BOX -> R.drawable.ic_stat_sys_sound_box
    StatusBarIconRegistry.WIRELESS_HEADSET -> R.drawable.ic_stat_sys_wireless_headset
    StatusBarIconRegistry.DIST_COMPUTE -> R.drawable.ic_stat_sys_dist_compute
    StatusBarIconRegistry.CAMERA -> R.drawable.ic_stat_sys_camera
    StatusBarIconRegistry.GLASSES -> R.drawable.ic_stat_sys_glasses
    StatusBarIconRegistry.CAR -> R.drawable.ic_stat_sys_car
    StatusBarIconRegistry.TV -> R.drawable.ic_stat_sys_tv
    StatusBarIconRegistry.PC -> R.drawable.ic_stat_sys_pc
    StatusBarIconRegistry.PAD -> R.drawable.ic_stat_sys_pad
    StatusBarIconRegistry.PHONE -> R.drawable.ic_stat_sys_phone
    StatusBarIconRegistry.NO_SIM -> R.drawable.ic_stat_sys_no_sim
    else -> null
}

private val localBitmapCache = HashMap<Int, Bitmap>()
private data class PreviewBitmapKey(val res: Int, val contentArgb: Int, val dark: Boolean)
private val previewBitmapCache = object : LinkedHashMap<PreviewBitmapKey, Bitmap>(32, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<PreviewBitmapKey, Bitmap>?): Boolean =
        size > 128
}

private fun loadPreviewBitmap(
    source: Bitmap,
    @DrawableRes res: Int,
    contentArgb: Int,
    darkBackground: Boolean,
): Bitmap {
    val key = PreviewBitmapKey(res, contentArgb, darkBackground)
    synchronized(previewBitmapCache) { previewBitmapCache[key] }?.let { return it }
    val width = source.width
    val height = source.height
    val pixels = IntArray(width * height)
    source.getPixels(pixels, 0, width, 0, 0, width, height)
    val tileAlpha = statusBarPreviewColors(darkBackground).tileAlpha
    for (index in pixels.indices) {
        pixels[index] = tintStatusBarPreviewPixel(pixels[index], contentArgb, tileAlpha)
    }
    val tinted = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    tinted.setPixels(pixels, 0, width, 0, 0, width, height)
    synchronized(previewBitmapCache) { previewBitmapCache[key] = tinted }
    return tinted
}

private fun loadLocalBitmap(context: Context, @DrawableRes res: Int): Bitmap? {
    synchronized(localBitmapCache) { localBitmapCache[res] }?.let { return it }
    val target = (32f * context.resources.displayMetrics.density).toInt().coerceAtLeast(72)
    val bitmap = runCatching {
        val drawable = ContextCompat.getDrawable(context, res) ?: return@runCatching null
        drawable.toBitmap(target, target, Bitmap.Config.ARGB_8888)
    }.getOrNull() ?: return null
    synchronized(localBitmapCache) { localBitmapCache[res] = bitmap }
    return bitmap
}
