package cn.ianzb.hyperrefine.ui.screen.features

import android.graphics.Color as AndroidColor
import android.media.AudioManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule.CapsuleBarKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule.CapsuleColorUtils
import cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule.CapsuleConfigReader
import cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule.CapsulePrefsSource
import cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule.CircularStatusView
import cn.ianzb.hyperrefine.prefs.ConfigState
import cn.ianzb.hyperrefine.prefs.OptionRegistry
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.ui.component.AppArrowPreference
import cn.ianzb.hyperrefine.ui.component.AppDialog
import cn.ianzb.hyperrefine.ui.component.AppDialogButton
import cn.ianzb.hyperrefine.ui.component.AppDialogButtonRow
import cn.ianzb.hyperrefine.ui.component.AppSectionCard
import cn.ianzb.hyperrefine.ui.component.pref.HookOptionView
import cn.ianzb.hyperrefine.ui.component.pref.HookSection
import cn.ianzb.hyperrefine.ui.component.pref.HookSectionCard
import cn.ianzb.hyperrefine.ui.component.pref.SearchLandingLazyColumn
import cn.ianzb.hyperrefine.ui.component.pref.rememberOptionEnabled
import cn.ianzb.hyperrefine.ui.util.LocalSubPageScrollBehavior
import cn.ianzb.hyperrefine.ui.util.claimPagerSwipe
import cn.ianzb.hyperrefine.ui.util.pageScrollModifiers
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.preference.CheckboxLocation
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.basic.HsvHueSlider
import top.yukonga.miuix.kmp.basic.HsvSaturationSlider
import top.yukonga.miuix.kmp.basic.HsvValueSlider
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.Text as MiuixText

@Composable
internal fun CapsuleContent(contentPadding: PaddingValues) {
    val scrollBehavior = LocalSubPageScrollBehavior.current
    val listState = rememberLazyListState()
    val specs = remember { capsuleSpecs(featureSpecs()) }
    LaunchedEffect(specs) { OptionRegistry.registerAll(specs) }

    fun spec(key: String): OptionSpec = specs.first { it.key == key }

    val generalSection = HookSection(
        titleRes = R.string.capsule_section_general,
        specs = listOf(spec(CapsuleBarKeys.ENABLED)),
    )
    val previewSection = HookSection(
        titleRes = R.string.capsule_section_preview,
        specs = emptyList(),
    )
    val appearanceKeys = listOf(
        CapsuleBarKeys.STYLE,
        CapsuleBarKeys.ADAPTIVE_WIDTH,
        CapsuleBarKeys.CAPSULE_ITEMS,
        CapsuleBarKeys.CAPSULE_MAX_ITEMS,
        CapsuleBarKeys.CAPSULE_SEPARATOR_DOT,
        CapsuleBarKeys.CELL_DISPLAY,
        CapsuleBarKeys.SHOW_WIFI_ICON,
        CapsuleBarKeys.SHOW_SIGNAL_DOTS,
        CapsuleBarKeys.SINGLE_DATA_SIM,
        CapsuleBarKeys.NO_SIM_BOTTOM_BATTERY,
        CapsuleBarKeys.FILL_ENABLED,
        CapsuleBarKeys.FILL_COLOR,
        CapsuleBarKeys.FILL_ALPHA,
    )
    val sizePositionKeys = listOf(
        CapsuleBarKeys.SCALE,
        CapsuleBarKeys.CONTENT_SCALE_PCT,
        CapsuleBarKeys.ICON_SCALE_PCT,
        CapsuleBarKeys.FONT_WEIGHT,
        CapsuleBarKeys.OFFSET_X,
        CapsuleBarKeys.OFFSET_Y,
        CapsuleBarKeys.INNER_GAP,
        CapsuleBarKeys.LEFT_ICON_OFFSET,
    )
    val ringKeys = listOf(
        CapsuleBarKeys.RING_CENTER_ITEM,
        CapsuleBarKeys.RING_SHAPE_MODE,
        CapsuleBarKeys.RING_CHARGE_LIGHTNING,
        CapsuleBarKeys.RING_BOLT_POS,
        CapsuleBarKeys.RING_OUTER_INFO,
        CapsuleBarKeys.RING_OUTER_SIDE,
    )
    val effectsKeys = listOf(
        CapsuleBarKeys.ANTI_BURN_IN,
        CapsuleBarKeys.CHARGING_WAVY_PROGRESS,
        CapsuleBarKeys.DUAL_CELL_BATTERY,
        CapsuleBarKeys.SHADE_GLIDE_ANIM,
    )
    val colorKeys = listOf(
        CapsuleBarKeys.COLOR_MODE,
        CapsuleBarKeys.CUSTOM_CHARGE_COLOR,
        CapsuleBarKeys.CUSTOM_FAST_CHARGE_COLOR,
        CapsuleBarKeys.CUSTOM_LOW_BATT_COLOR,
        CapsuleBarKeys.LOW_BATT_THRESHOLD,
        CapsuleBarKeys.CUSTOM_POWER_SAVE_COLOR,
        CapsuleBarKeys.CUSTOM_VPN_COLOR,
    )
    val sceneKeys = listOf(
        CapsuleBarKeys.SHOW_LOCKSCREEN,
        CapsuleBarKeys.SHOW_QS_HEADER,
    )
    val gestureKeys = listOf(
        CapsuleBarKeys.TAP_ACTION,
        CapsuleBarKeys.TAP_TILE_SPEC,
        CapsuleBarKeys.DOUBLE_TAP_ACTION,
        CapsuleBarKeys.DOUBLE_TAP_TILE_SPEC,
        CapsuleBarKeys.LONG_PRESS_ACTION,
        CapsuleBarKeys.LONG_PRESS_TILE_SPEC,
    )
    val feedbackKeys = listOf(
        CapsuleBarKeys.HAPTIC_ENABLED,
        CapsuleBarKeys.TOAST_ENABLED,
    )
    val appearanceSection = HookSection(R.string.capsule_section_appearance, appearanceKeys.map(::spec))
    val sizePositionSection = HookSection(R.string.capsule_section_size_position, sizePositionKeys.map(::spec))
    val ringSection = HookSection(R.string.capsule_section_ring, ringKeys.map(::spec))
    val effectsSection = HookSection(R.string.capsule_section_effects, effectsKeys.map(::spec))
    val colorSection = HookSection(R.string.capsule_section_colors, colorKeys.map(::spec))
    val sceneSection = HookSection(R.string.capsule_section_scene, sceneKeys.map(::spec))
    val gestureSection = HookSection(R.string.capsule_section_gestures, gestureKeys.map(::spec))
    val feedbackSection = HookSection(R.string.capsule_section_feedback, feedbackKeys.map(::spec))
    val sections = listOf(
        generalSection,
        previewSection,
        appearanceSection,
        sizePositionSection,
        ringSection,
        effectsSection,
        colorSection,
        sceneSection,
        gestureSection,
        feedbackSection,
    )

    var colorDialogKey by remember { mutableStateOf<String?>(null) }
    var confirmReset by remember { mutableStateOf(false) }

    SearchLandingLazyColumn(
        sections = sections,
        scrollBehavior = scrollBehavior,
        state = listState,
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
        catalogPageHeaderItems(KEY_STATUS_BAR_CAPSULE)
        searchSectionItem(generalSection) { scope ->
            HookSectionCard(generalSection, modifier = scope.sectionModifier) {
                generalSection.specs.forEach { option ->
                    HookOptionView(
                        spec = option,
                        modifier = scope.cardModifier(option),
                    )
                }
            }
        }
        searchSectionItem(previewSection) { _ ->
            CapsulePreviewCard()
        }
        listOf(
            appearanceSection,
            sizePositionSection,
            ringSection,
            effectsSection,
            colorSection,
            sceneSection,
            gestureSection,
            feedbackSection,
        ).forEach { section ->
            searchSectionItem(section) { scope ->
                HookSectionCard(section, modifier = scope.sectionModifier) {
                    section.specs.forEach { option ->
                        val optionModifier = scope.cardModifier(option)
                        when (option.key) {
                            in CAPSULE_COLOR_KEYS -> CapsuleColorPreference(
                                spec = option,
                                onClick = { colorDialogKey = option.key },
                                modifier = optionModifier,
                            )
                            CapsuleBarKeys.CAPSULE_ITEMS -> CapsuleItemsPreference(
                                spec = option,
                                modifier = optionModifier,
                            )
                            CapsuleBarKeys.TAP_TILE_SPEC -> CapsuleTilePreference(
                                spec = option,
                                labelKey = CapsuleBarKeys.TAP_TILE_LABEL,
                                modifier = optionModifier,
                            )
                            CapsuleBarKeys.DOUBLE_TAP_TILE_SPEC -> CapsuleTilePreference(
                                spec = option,
                                labelKey = CapsuleBarKeys.DOUBLE_TAP_TILE_LABEL,
                                modifier = optionModifier,
                            )
                            CapsuleBarKeys.LONG_PRESS_TILE_SPEC -> CapsuleTilePreference(
                                spec = option,
                                labelKey = CapsuleBarKeys.LONG_PRESS_TILE_LABEL,
                                modifier = optionModifier,
                            )
                            else -> HookOptionView(spec = option, modifier = optionModifier)
                        }
                    }
                }
            }
        }
        item(key = "capsule_reset") {
            AppSectionCard(topSpace = 12.dp) {
                AppArrowPreference(
                    title = stringResource(R.string.capsule_reset_title),
                    summary = stringResource(R.string.capsule_reset_summary),
                    onClick = { confirmReset = true },
                )
            }
        }
    }

    colorDialogKey?.let { keyName ->
        val colorSpec = specs.firstOrNull { it.key == keyName }
        if (colorSpec != null) {
            key(keyName) {
                CapsuleColorDialog(spec = colorSpec, onDismiss = { colorDialogKey = null })
            }
        }
    }
    if (confirmReset) {
        CapsuleResetDialog(onDismiss = { confirmReset = false })
    }
}

@Composable
private fun CapsuleResetDialog(onDismiss: () -> Unit) {
    AppDialog(
        show = true,
        title = stringResource(R.string.capsule_reset_title),
        summary = stringResource(R.string.capsule_reset_summary),
        onDismissRequest = onDismiss,
    ) {
        AppDialogButtonRow {
            AppDialogButton(
                text = stringResource(R.string.action_cancel),
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
            AppDialogButton(
                text = stringResource(R.string.hook_slider_restore_default),
                onClick = {
                    resetCapsuleDefaults()
                    onDismiss()
                },
                modifier = Modifier.weight(1f),
                destructive = true,
            )
        }
    }
}

// ---------------- Color picker ----------------

@Composable
private fun CapsuleColorPreference(
    spec: OptionSpec,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val enabled = rememberOptionEnabled(spec)
    val raw = ConfigState.string(spec.key, spec.defaultString)
    val opaque = (CapsuleColorUtils.parse(raw) ?: CapsuleColorUtils.parse(spec.defaultString) ?: Color.White.toArgb()) or 0xFF000000.toInt()
    AppArrowPreference(
        title = stringResource(spec.titleRes),
        summary = CapsuleColorUtils.format(opaque),
        startAction = { ColorSwatch(Color(opaque)) },
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
    )
}

@Composable
private fun ColorSwatch(color: Color) {
    Box(
        Modifier.size(18.dp)
            .background(color, CircleShape)
            .border(1.dp, MiuixTheme.colorScheme.outline.copy(alpha = 0.5f), CircleShape),
    )
}

private fun parsePickerHex(input: String): Int? {
    val raw = input.trim().removePrefix("#")
    if (raw.length != 6) return null
    return CapsuleColorUtils.parse(raw)
}

private fun hsvOf(color: Int): FloatArray = FloatArray(3).also { AndroidColor.colorToHSV(color, it) }

@Composable
private fun CapsuleColorDialog(spec: OptionSpec, onDismiss: () -> Unit) {
    val defaultRgb = (CapsuleColorUtils.parse(spec.defaultString) ?: Color.White.toArgb()) or 0xFF000000.toInt()
    val stored = ConfigState.string(spec.key, spec.defaultString)
    val initial = (CapsuleColorUtils.parse(stored) ?: defaultRgb) or 0xFF000000.toInt()
    val hex = rememberTextFieldState(CapsuleColorUtils.format(initial))
    val input = hex.text.toString().trim()
    val parsed = parsePickerHex(input)
    val invalid = parsed == null

    var sliderColor by remember { mutableStateOf(initial) }
    val initialHsv = remember { hsvOf(initial) }
    var hue by remember { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember { mutableFloatStateOf(initialHsv[1]) }
    var brightness by remember { mutableFloatStateOf(initialHsv[2]) }

    LaunchedEffect(parsed) {
        val target = parsed ?: return@LaunchedEffect
        if (target != sliderColor) {
            val hsv = hsvOf(target)
            hue = hsv[0]
            saturation = hsv[1]
            brightness = hsv[2]
            sliderColor = target
        }
    }

    fun updateDraft() {
        val selected = Color.hsv(hue, saturation, brightness).toArgb() or 0xFF000000.toInt()
        sliderColor = selected
        hex.setTextAndPlaceCursorAtEnd(CapsuleColorUtils.format(selected))
    }

    val previewColor = parsed ?: sliderColor

    AppDialog(
        show = true,
        title = stringResource(spec.titleRes),
        summary = spec.summaryRes.takeIf { it != 0 }?.let { stringResource(it) },
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassTextField(
                state = hex,
                label = stringResource(R.string.monet_hex_input),
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth(),
            )
            if (invalid) {
                MiuixText(
                    text = stringResource(R.string.monet_hex_invalid),
                    color = MiuixTheme.colorScheme.error,
                    style = MiuixTheme.textStyles.footnote2,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ColorSwatch(Color(previewColor))
                MiuixText(
                    text = CapsuleColorUtils.format(previewColor),
                    style = MiuixTheme.textStyles.body2,
                )
                Spacer(Modifier.weight(1f))
                MiuixText(
                    text = stringResource(R.string.capsule_color_default, CapsuleColorUtils.format(defaultRgb)),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote2,
                )
            }
            MiuixText(
                text = stringResource(R.string.capsule_color_presets),
                style = MiuixTheme.textStyles.body2,
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CapsuleColorUtils.presets().forEach { preset ->
                    val presetColor = CapsuleColorUtils.parse(preset) ?: return@forEach
                    val selected = (presetColor or 0xFF000000.toInt()) == previewColor
                    Box(
                        Modifier.size(28.dp)
                            .clip(CircleShape)
                            .background(Color(presetColor))
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.outline.copy(alpha = 0.5f),
                                shape = CircleShape,
                            )
                            .clickable {
                                hex.setTextAndPlaceCursorAtEnd(CapsuleColorUtils.format(presetColor or 0xFF000000.toInt()))
                            },
                    )
                }
            }
            MiuixText(text = stringResource(R.string.monet_color_hue), style = MiuixTheme.textStyles.body2)
            HsvHueSlider(hue, { hue = it * 360f; updateDraft() })
            MiuixText(text = stringResource(R.string.monet_color_saturation), style = MiuixTheme.textStyles.body2)
            HsvSaturationSlider(hue, saturation, { saturation = it; updateDraft() })
            MiuixText(text = stringResource(R.string.monet_color_brightness), style = MiuixTheme.textStyles.body2)
            HsvValueSlider(hue, saturation, brightness, { brightness = it; updateDraft() })
        }
        AppDialogButtonRow {
            AppDialogButton(
                text = stringResource(R.string.action_cancel),
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
            AppDialogButton(
                text = stringResource(R.string.hook_slider_restore_default),
                onClick = {
                    ConfigState.set(spec.key, spec.defaultString)
                    onDismiss()
                },
                modifier = Modifier.weight(1f),
            )
            AppDialogButton(
                text = stringResource(R.string.action_confirm),
                onClick = {
                    parsed?.let { ConfigState.set(spec.key, CapsuleColorUtils.format(it)) }
                    onDismiss()
                },
                modifier = Modifier.weight(1f),
                primary = true,
                enabled = !invalid,
            )
        }
    }
}

// ---------------- Live preview ----------------

private data class CapsulePreviewScenario(
    val titleRes: Int,
    val battery: Int,
    val charging: Boolean,
    val wifiConnected: Boolean,
    val wifiLevel: Int,
    val cellularDataActive: Boolean,
    val dataSlot: Int,
    val sim1Level: Int,
    val sim2Level: Int,
    val sim1Is5G: Boolean,
    val sim2Is5G: Boolean,
    val sim1NetGen: String,
    val sim2NetGen: String,
    val powerSave: Boolean,
    val vpnOnWifi: Boolean,
)

private val previewScenarios: List<CapsulePreviewScenario> = listOf(
    CapsulePreviewScenario(
        titleRes = R.string.capsule_preview_scenario_daily,
        battery = 76, charging = false,
        wifiConnected = true, wifiLevel = 3,
        cellularDataActive = false, dataSlot = 0,
        sim1Level = 4, sim2Level = 3,
        sim1Is5G = true, sim2Is5G = false,
        sim1NetGen = "5G", sim2NetGen = "4G",
        powerSave = false, vpnOnWifi = false,
    ),
    CapsulePreviewScenario(
        titleRes = R.string.capsule_preview_scenario_mobile,
        battery = 64, charging = false,
        wifiConnected = false, wifiLevel = 0,
        cellularDataActive = true, dataSlot = 0,
        sim1Level = 4, sim2Level = 3,
        sim1Is5G = true, sim2Is5G = false,
        sim1NetGen = "5G", sim2NetGen = "4G",
        powerSave = false, vpnOnWifi = false,
    ),
    CapsulePreviewScenario(
        titleRes = R.string.capsule_preview_scenario_charging,
        battery = 42, charging = true,
        wifiConnected = true, wifiLevel = 2,
        cellularDataActive = false, dataSlot = 0,
        sim1Level = 3, sim2Level = 2,
        sim1Is5G = false, sim2Is5G = false,
        sim1NetGen = "4G", sim2NetGen = "4G",
        powerSave = false, vpnOnWifi = false,
    ),
    CapsulePreviewScenario(
        titleRes = R.string.capsule_preview_scenario_low_batt,
        battery = 12, charging = false,
        wifiConnected = true, wifiLevel = 1,
        cellularDataActive = false, dataSlot = 0,
        sim1Level = 2, sim2Level = 1,
        sim1Is5G = false, sim2Is5G = false,
        sim1NetGen = "4G", sim2NetGen = "4G",
        powerSave = false, vpnOnWifi = false,
    ),
    CapsulePreviewScenario(
        titleRes = R.string.capsule_preview_scenario_power_save,
        battery = 35, charging = false,
        wifiConnected = true, wifiLevel = 2,
        cellularDataActive = false, dataSlot = 0,
        sim1Level = 3, sim2Level = 2,
        sim1Is5G = false, sim2Is5G = false,
        sim1NetGen = "4G", sim2NetGen = "4G",
        powerSave = true, vpnOnWifi = false,
    ),
    CapsulePreviewScenario(
        titleRes = R.string.capsule_preview_scenario_vpn,
        battery = 58, charging = false,
        wifiConnected = true, wifiLevel = 3,
        cellularDataActive = false, dataSlot = 0,
        sim1Level = 4, sim2Level = 2,
        sim1Is5G = true, sim2Is5G = false,
        sim1NetGen = "5G", sim2NetGen = "4G",
        powerSave = false, vpnOnWifi = true,
    ),
)

@Composable
private fun CapsuleItemsPreference(
    spec: OptionSpec,
    modifier: Modifier = Modifier,
) {
    val enabled = rememberOptionEnabled(spec)
    val maxItems = CapsuleBarKeys.clampMaxItems(
        ConfigState.int(CapsuleBarKeys.CAPSULE_MAX_ITEMS, CapsuleBarKeys.DEFAULT_CAPSULE_MAX_ITEMS)
    )
    val items = CapsuleBarKeys.parseCapsuleItems(
        ConfigState.string(spec.key, spec.defaultString),
        maxItems,
    )
    val names = ArrayList<String>()
    for (id in items) {
        val index = CapsuleBarKeys.SLOT_VALUES.indexOf(id)
        if (index >= 0) names.add(stringResource(SLOT_LABEL_RES[index]))
    }
    val summary = stringResource(
        R.string.capsule_items_summary_value,
        items.size,
        maxItems,
        names.joinToString("、"),
    )
    var showDialog by remember { mutableStateOf(false) }
    AppArrowPreference(
        title = stringResource(spec.titleRes),
        summary = summary,
        onClick = { if (enabled) showDialog = true },
        enabled = enabled,
        modifier = modifier,
    )
    if (showDialog) {
        CapsuleItemsDialog(spec = spec, maxItems = maxItems, onDismiss = { showDialog = false })
    }
}

@Composable
private fun CapsuleItemsDialog(
    spec: OptionSpec,
    maxItems: Int,
    onDismiss: () -> Unit,
) {
    val minItems = CapsuleBarKeys.MIN_CAPSULE_ITEMS
    var selected by remember(spec) {
        mutableStateOf(
            CapsuleBarKeys.parseCapsuleItems(
                ConfigState.string(spec.key, spec.defaultString),
                maxItems,
            )
        )
    }
    var orderMode by remember { mutableStateOf(false) }
    AppDialog(
        show = true,
        title = stringResource(if (orderMode) R.string.capsule_items_order else spec.titleRes),
        summary = stringResource(
            if (orderMode) R.string.capsule_items_order_summary else spec.summaryRes,
        ),
        onDismissRequest = onDismiss,
    ) {
        if (!orderMode) {
            val ordered = selected + CapsuleBarKeys.SLOT_VALUES.filter { it !in selected }
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                GlassCard(modifier = Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Column(
                        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    ) {
                        for (id in ordered) {
                            val index = CapsuleBarKeys.SLOT_VALUES.indexOf(id)
                            if (index < 0) continue
                            val checked = id in selected
                            CheckboxPreference(
                                title = stringResource(SLOT_LABEL_RES[index]),
                                checked = checked,
                                onCheckedChange = {
                                    if (checked) {
                                        if (selected.size > minItems) selected = selected - id
                                    } else if (selected.size < maxItems) {
                                        selected = selected + id
                                    }
                                },
                                enabled = if (checked) selected.size > minItems else selected.size < maxItems,
                                checkboxLocation = CheckboxLocation.End,
                            )
                        }
                    }
                }
            }
            AppDialogButtonRow {
                AppDialogButton(
                    text = stringResource(R.string.action_cancel),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                AppDialogButton(
                    text = stringResource(R.string.capsule_items_order),
                    onClick = { orderMode = true },
                    modifier = Modifier.weight(1f),
                    enabled = selected.size > 1,
                )
                AppDialogButton(
                    text = stringResource(R.string.action_confirm),
                    onClick = {
                        ConfigState.set(spec.key, CapsuleBarKeys.joinCapsuleItems(selected))
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                    primary = true,
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                selected.forEachIndexed { index, id ->
                    val slotIndex = CapsuleBarKeys.SLOT_VALUES.indexOf(id)
                    if (slotIndex < 0) return@forEachIndexed
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MiuixText(
                            text = stringResource(SLOT_LABEL_RES[slotIndex]),
                            style = MiuixTheme.textStyles.body1,
                            modifier = Modifier.weight(1f),
                        )
                        val upEnabled = index > 0
                        MiuixText(
                            text = stringResource(R.string.capsule_items_move_up),
                            style = MiuixTheme.textStyles.body2,
                            color = if (upEnabled) MiuixTheme.colorScheme.primary
                            else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier
                                .clickable(enabled = upEnabled) {
                                    val list = selected.toMutableList()
                                    val moved = list.removeAt(index)
                                    list.add(index - 1, moved)
                                    selected = list
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                        val downEnabled = index < selected.size - 1
                        MiuixText(
                            text = stringResource(R.string.capsule_items_move_down),
                            style = MiuixTheme.textStyles.body2,
                            color = if (downEnabled) MiuixTheme.colorScheme.primary
                            else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier
                                .clickable(enabled = downEnabled) {
                                    val list = selected.toMutableList()
                                    val moved = list.removeAt(index)
                                    list.add(index + 1, moved)
                                    selected = list
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            AppDialogButtonRow {
                AppDialogButton(
                    text = stringResource(R.string.capsule_items_order_done),
                    onClick = { orderMode = false },
                    modifier = Modifier.weight(1f),
                    primary = true,
                )
            }
        }
    }
}

private object AppCapsulePrefsSource : CapsulePrefsSource {
    override fun boolean(key: String, default: Boolean): Boolean = ConfigState.bool(key, default)
    override fun string(key: String, default: String): String = ConfigState.string(key, default)
    override fun int(key: String, default: Int): Int = ConfigState.int(key, default)
}

@Composable
private fun CapsulePreviewCard() {
    val cfg = CapsuleConfigReader.read(AppCapsulePrefsSource)
    var scenarioIndex by rememberSaveable { mutableStateOf(0) }
    var darkBackground by rememberSaveable { mutableStateOf(true) }
    val scenario = previewScenarios[scenarioIndex.coerceIn(previewScenarios.indices)]
    val clockColor = if (darkBackground) Color.White else Color(0xFF1A1C1E)
    val previewBackground = if (darkBackground) Color(0xFF1E2430) else Color(0xFFEFF3FA)
    val mutedColor = MiuixTheme.colorScheme.onSurfaceVariantSummary

    AppSectionCard(title = stringResource(R.string.capsule_section_preview)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier.fillMaxWidth().height(72.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(previewBackground),
            ) {
                MiuixText(
                    text = "9:41",
                    color = clockColor,
                    style = MiuixTheme.textStyles.headline1,
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 18.dp),
                )
                Box(
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 44.dp),
                ) {
                    AndroidView(
                        factory = { ctx ->
                            CircularStatusView(ctx).apply {
                                isPreviewMode = true
                                hasGestureActive = false
                                hasTapAction = false
                                hasLongPressAction = false
                                isClickable = false
                                isLongClickable = false
                            }
                        },
                        update = { view ->
                            view.isPreviewMode = true
                            view.applyVisualConfig(cfg)
                            view.hasGestureActive = false
                            view.hasTapAction = false
                            view.hasDoubleTapAction = false
                            view.hasLongPressAction = false
                            view.isClickable = false
                            view.isLongClickable = false
                            view.batteryLevel = scenario.battery
                            view.wifiConnected = scenario.wifiConnected
                            view.wifiLevel = scenario.wifiLevel
                            view.cellularDataActive = scenario.cellularDataActive
                            view.dataSlot = scenario.dataSlot
                            view.sim1Level = scenario.sim1Level
                            view.sim2Level = scenario.sim2Level
                            view.sim1Is5G = scenario.sim1Is5G
                            view.sim2Is5G = scenario.sim2Is5G
                            view.sim1Roam = false
                            view.sim2Roam = false
                            view.sim1NetGen = scenario.sim1NetGen
                            view.sim2NetGen = scenario.sim2NetGen
                            view.isPowerSaveMode = scenario.powerSave
                            view.vpnOnWifi = scenario.vpnOnWifi
                            view.vpnCellularSlot = -1
                            view.btOn = true
                            view.btConnected = false
                            view.nfcOn = false
                            view.ringerMode = AudioManager.RINGER_MODE_NORMAL
                            view.powerWatts = if (scenario.charging) 18f else 3.5f
                            view.alarmOn = false
                            view.locationOn = false
                            view.dndOn = false
                            view.hotspotOn = false
                            view.batteryTempC = 31.5f
                            view.airplaneOn = false
                            view.rxBps = 1_280_000L
                            view.txBps = 180_000L
                            view.setChargingState(scenario.charging)
                            view.updateTint(clockColor.toArgb())
                            view.invalidate()
                        },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).claimPagerSwipe(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                previewScenarios.forEachIndexed { index, item ->
                    CapsuleChip(
                        text = stringResource(item.titleRes),
                        selected = scenarioIndex == index,
                        onClick = { scenarioIndex = index },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CapsuleChip(
                    text = stringResource(R.string.capsule_preview_dark),
                    selected = darkBackground,
                    onClick = { darkBackground = true },
                )
                CapsuleChip(
                    text = stringResource(R.string.capsule_preview_light),
                    selected = !darkBackground,
                    onClick = { darkBackground = false },
                )
            }
            if (!cfg.enabled) {
                MiuixText(
                    text = stringResource(R.string.capsule_preview_disabled),
                    color = mutedColor,
                    style = MiuixTheme.textStyles.footnote2,
                )
            }
            MiuixText(
                text = stringResource(R.string.capsule_preview_monet_hint),
                color = mutedColor,
                style = MiuixTheme.textStyles.footnote2,
            )
        }
    }
}

@Composable
private fun CapsuleChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) colors.onSurface else colors.surfaceContainer)
            .border(
                width = 1.dp,
                color = if (selected) colors.onSurface else colors.outline.copy(alpha = 0.35f),
                shape = RoundedCornerShape(50),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        MiuixText(
            text = text,
            style = MiuixTheme.textStyles.footnote1,
            color = if (selected) colors.surface else colors.onSurfaceVariantSummary,
        )
    }
}
