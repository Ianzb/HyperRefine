package cn.ianzb.hyperrefine.ui.screen.features

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.ui.component.AppTopAppBarIconAction
import cn.ianzb.hyperrefine.hook.device.DeviceType
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconComponent
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconArtwork
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconCondition
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconMode
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry
import cn.ianzb.hyperrefine.hook.systemui.statusbar.MobileTypePolicy
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarKeys
import cn.ianzb.hyperrefine.prefs.ConfigState
import cn.ianzb.hyperrefine.prefs.OptionRegistry
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType
import cn.ianzb.hyperrefine.ui.component.pref.HookDropdownCard
import cn.ianzb.hyperrefine.ui.component.pref.HookOptionView
import cn.ianzb.hyperrefine.ui.component.pref.HookSection
import cn.ianzb.hyperrefine.ui.component.pref.SearchLandingLazyColumn
import cn.ianzb.hyperrefine.ui.component.pref.HookSectionCard
import cn.ianzb.hyperrefine.ui.component.pref.HookSliderCard
import cn.ianzb.hyperrefine.ui.component.pref.HookSwitchCard
import cn.ianzb.hyperrefine.ui.component.pref.HookTextCard
import cn.ianzb.hyperrefine.ui.component.pref.rememberEffectiveDeviceType
import cn.ianzb.hyperrefine.ui.component.statusbar.StatusBarIconDetailPreviewBar
import cn.ianzb.hyperrefine.ui.component.statusbar.StatusBarPreviewControls
import cn.ianzb.hyperrefine.ui.component.statusbar.categoryTitleRes
import cn.ianzb.hyperrefine.ui.component.statusbar.componentTitleRes
import cn.ianzb.hyperrefine.ui.component.statusbar.conditionTitleRes
import cn.ianzb.hyperrefine.ui.component.statusbar.currentComponentConfig
import cn.ianzb.hyperrefine.ui.component.statusbar.displayTitleRes
import cn.ianzb.hyperrefine.ui.component.statusbar.effectiveDisplay
import cn.ianzb.hyperrefine.ui.component.statusbar.rememberStatusBarPreviewUiState
import cn.ianzb.hyperrefine.ui.component.search.AppSearchIndex
import cn.ianzb.hyperrefine.ui.util.LocalSubPageScrollBehavior
import cn.ianzb.hyperrefine.ui.util.pageScrollModifiers
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.icon.symbol.Help
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun IconSettingsActions(id: String) {
    if (id == StatusBarIconRegistry.CLOCK || id == StatusBarIconRegistry.PAD_CLOCK) {
        ClockFormatDocsAction()
    }
}

@Composable
internal fun IconSettingsContent(id: String, contentPadding: PaddingValues) {
    val context = LocalContext.current
    val component = StatusBarIconRegistry.byId(id) ?: return
    val scroll = LocalSubPageScrollBehavior.current
    val config = currentComponentConfig(id)
    val display = effectiveDisplay(config).let { current ->
        if (!StatusBarIconRegistry.supportsControlCenterDisplay(id) &&
            (current == StatusBarIconMode.CC_ONLY_SHOW.value ||
                current == StatusBarIconMode.CC_ONLY_HIDE.value)
        ) {
            StatusBarIconMode.SYSTEM.value
        } else {
            current
        }
    }
    val detailSummary = listOf(
        stringResource(categoryTitleRes(id)),
        stringResource(displayTitleRes(display)),
    ).joinToString(" · ")
    val wifiSpecs = remember(id) { iconWifiSectionSpecs(id) }
    val mobileSectionSpecs = remember(id) { iconMobileSectionSpecs(id) }
    val deviceType = rememberEffectiveDeviceType()
    val previewState = rememberStatusBarPreviewUiState()
    val supportsPad = deviceType == DeviceType.PAD || deviceType == DeviceType.FOLD
    val supportsHorizontalClock = deviceType == DeviceType.PHONE
    val displayOption = remember(component) { displaySpec(component) }
    val alarmOption = remember(component) { alarmWithinSpec(component) }
    val textStyleOptions = remember(id) { textStyleSpecs(id) }
    val sizeSpacingOptions = remember(id) { sizeSpacingSpecs(id) }
    val offsetOptions = remember(id) { offsetSpecs(id) }
    val clockPatterns = remember(id, supportsPad, supportsHorizontalClock) {
        if (id == StatusBarIconRegistry.CLOCK) {
            clockPatternSpecs(context, includePad = supportsPad, includeHorizontal = supportsHorizontalClock)
        } else {
            emptyList()
        }
    }
    val clockAmPm = remember(id) { if (id == StatusBarIconRegistry.CLOCK) clockAmPmSpec() else null }
    val clockRefresh = remember(id) { if (id == StatusBarIconRegistry.CLOCK) clockRefreshSpec() else null }
    val clockWidth = remember(id) { if (id == StatusBarIconRegistry.CLOCK) clockWidthSpec() else null }
    val padClockSpec = remember(id) {
        if (id == StatusBarIconRegistry.PAD_CLOCK) {
            clockPatternSpecs(context, includePad = true, includeHorizontal = false)
                .firstOrNull { it.key == StatusBarIconKeys.CLOCK_PATTERN_PAD }
        } else {
            null
        }
    }
    val speedOptions = remember(id) {
        if (id == StatusBarIconRegistry.NETWORK_SPEED) speedDropdownSpecs(id) else emptyList()
    }
    val notificationSpecs = remember(id) {
        if (id == StatusBarIconRegistry.NOTIFICATIONS) {
            listOf(notificationMultiDotSpec(id), maxNotificationSpec(id))
        } else {
            emptyList()
        }
    }
    val displaySectionSpecs = remember(id, displayOption, alarmOption) {
        buildList {
            if (id == StatusBarIconRegistry.MOBILE_TYPE) add(standaloneSpec(id))
            displayOption?.let(::add)
            alarmOption?.let(::add)
        }
    }
    val textSectionSpecs = remember(id, textStyleOptions, clockPatterns, clockAmPm, padClockSpec) {
        buildList {
            addAll(textStyleOptions)
            addAll(clockPatterns)
            clockAmPm?.let(::add)
            padClockSpec?.let(::add)
        }
    }
    val batteryDetailSpecs = remember(id) {
        if (id == StatusBarIconRegistry.BATTERY) {
            val keys = setOf(
                StatusBarExtraKeys.BATTERY_HIDE_ICON,
                StatusBarExtraKeys.BATTERY_HIDE_DIGITAL,
                StatusBarExtraKeys.BATTERY_HIDE_PERCENT_MARK,
                StatusBarExtraKeys.BATTERY_HIDE_CHARGE,
            )
            featureSpecs().filter { it.key in keys }
        } else {
            emptyList()
        }
    }
    val specialSectionSpecs = remember(clockRefresh, clockWidth, speedOptions, notificationSpecs) {
        buildList {
            clockRefresh?.let(::add)
            clockWidth?.let(::add)
            addAll(speedOptions)
            addAll(notificationSpecs)
        }
    }
    val allSpecs = buildList {
        add(masterSpec())
        addAll(displaySectionSpecs)
        addAll(wifiSpecs)
        addAll(mobileSectionSpecs)
        addAll(batteryDetailSpecs)
        addAll(textSectionSpecs)
        addAll(sizeSpacingOptions)
        addAll(offsetOptions)
        addAll(specialSectionSpecs)
    }.distinctBy { it.key }

    LaunchedEffect(allSpecs, id) {
        // 自定义二级页不会经过 HookOptionsPage 的自动注册路径，必须把本页
        // 实际渲染的 OptionSpec 全部登记，否则搜索/状态与标准页面不一致。
        allSpecs.forEach(OptionRegistry::register)
        val dynamicSpecs = allSpecs.filter { FeatureCatalog.ownerOf(it.key) == null }
        val labels = FeatureCatalog.pageTitlePath(FeatureCatalog.SB_ICON_DETAIL_ID)
        AppSearchIndex.putAll(dynamicSpecs.associate { it.key to labels })
        CatalogRuntimeDestinations.register(
            dynamicSpecs.associate {
                it.key to CatalogDestination(FeatureCatalog.SB_ICON_DETAIL_ID, it.key, id)
            },
        )
    }

    val previewSection = remember { HookSection(titleRes = R.string.sb_icon_preview, specs = emptyList()) }
    val displaySection = remember(displaySectionSpecs) {
        HookSection(titleRes = R.string.sb_icon_display, specs = displaySectionSpecs)
    }
    val wifiSection = remember(wifiSpecs) {
        wifiSpecs.takeIf { it.isNotEmpty() }?.let { HookSection(titleRes = R.string.sb_icon_wifi, specs = it) }
    }
    val mobileSection = remember(mobileSectionSpecs) {
        mobileSectionSpecs.takeIf { it.isNotEmpty() }?.let { HookSection(titleRes = R.string.sb_icon_mobile, specs = it) }
    }
    val batterySection = remember(batteryDetailSpecs) {
        batteryDetailSpecs.takeIf { it.isNotEmpty() }?.let { HookSection(titleRes = R.string.sb_icon_battery, specs = it) }
    }
    val artworkSection = remember(component) {
        if (StatusBarIconArtwork.supports(component)) {
            HookSection(titleRes = R.string.sb_icon_artwork, specs = emptyList())
        } else {
            null
        }
    }
    val textSection = remember(textSectionSpecs) {
        textSectionSpecs.takeIf { it.isNotEmpty() }?.let { HookSection(titleRes = R.string.sb_icon_text_style, specs = it) }
    }
    val sizeSection = remember(sizeSpacingOptions) {
        sizeSpacingOptions.takeIf { it.isNotEmpty() }?.let { HookSection(titleRes = R.string.sb_icon_size_spacing, specs = it) }
    }
    val offsetSection = remember(offsetOptions) {
        offsetOptions.takeIf { it.isNotEmpty() }?.let { HookSection(titleRes = R.string.sb_icon_position, specs = it) }
    }
    val specialSection = remember(specialSectionSpecs) {
        specialSectionSpecs.takeIf { it.isNotEmpty() }?.let { HookSection(titleRes = R.string.sb_icon_special, specs = it) }
    }
    val sections = remember(
        previewSection,
        displaySection,
        wifiSection,
        mobileSection,
        batterySection,
        artworkSection,
        textSection,
        sizeSection,
        offsetSection,
        specialSection,
    ) {
        listOfNotNull(
            previewSection,
            displaySection,
            wifiSection,
            mobileSection,
            batterySection,
            artworkSection,
            textSection,
            sizeSection,
            offsetSection,
            specialSection,
        )
    }

    val listState = rememberLazyListState()
    SearchLandingLazyColumn(
        sections = sections,
        scrollBehavior = scroll,
        state = listState,
        modifier = Modifier.fillMaxSize().then(
            if (scroll != null) {
                Modifier.pageScrollModifiers(showTopAppBar = true, topAppBarScrollBehavior = scroll, contentState = listState)
            } else {
                Modifier
            },
        ),
        contentPadding = contentPadding,
    ) {
        catalogPageHeaderItems(CATALOG_SB_ICON_DETAIL_ID)
        searchSectionItem(previewSection) { scope ->
            HookSectionCard(previewSection, modifier = scope.sectionModifier) {
                BasicComponent(
                    title = stringResource(componentTitleRes(id)),
                    summary = detailSummary,
                    bottomAction = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusBarIconDetailPreviewBar(
                                component = component,
                                config = config,
                                modifier = Modifier.padding(top = 4.dp),
                                darkBackground = previewState.darkBackground,
                                conditions = previewState.conditions,
                                deviceType = deviceType,
                                networkSpeedEnabled = previewState.networkSpeedEnabled,
                            )
                            StatusBarPreviewControls(state = previewState)
                        }
                    },
                )
            }
        }

        searchSectionItem(displaySection) { scope ->
            HookSectionCard(displaySection, modifier = scope.sectionModifier) {
                displaySectionSpecs.forEach { spec ->
                    HookOptionView(spec, modifier = scope.cardModifier(spec))
                }
            }
        }

        wifiSection?.let { section ->
            searchSectionItem(section) { scope ->
                HookSectionCard(section, modifier = scope.sectionModifier) {
                    wifiSpecs.forEach { spec ->
                        HookOptionView(spec, modifier = scope.cardModifier(spec))
                    }
                }
            }
        }

        mobileSection?.let { section ->
            searchSectionItem(section) { scope ->
                HookSectionCard(section, modifier = scope.sectionModifier) {
                    mobileSectionSpecs.forEach { spec ->
                        HookOptionView(spec, modifier = scope.cardModifier(spec))
                    }
                }
            }
        }

        batterySection?.let { section ->
            searchSectionItem(section) { scope ->
                HookSectionCard(section, modifier = scope.sectionModifier) {
                    batteryDetailSpecs.forEach { spec ->
                        HookOptionView(spec, modifier = scope.cardModifier(spec))
                    }
                }
            }
        }

        artworkSection?.let { section ->
            searchSectionItem(section) { _ ->
                StatusBarArtworkOptions(id)
            }
        }

        textSection?.let { section ->
            searchSectionItem(section) { scope ->
                HookSectionCard(section, modifier = scope.sectionModifier) {
                    textSectionSpecs.forEach { spec ->
                        HookOptionView(spec, modifier = scope.cardModifier(spec))
                    }
                }
            }
        }

        sizeSection?.let { section ->
            searchSectionItem(section) { scope ->
                HookSectionCard(section, modifier = scope.sectionModifier) {
                    sizeSpacingOptions.forEach { spec ->
                        HookOptionView(spec, modifier = scope.cardModifier(spec))
                    }
                }
            }
        }

        offsetSection?.let { section ->
            searchSectionItem(section) { scope ->
                HookSectionCard(section, modifier = scope.sectionModifier) {
                    offsetOptions.forEach { spec ->
                        HookOptionView(spec, modifier = scope.cardModifier(spec))
                    }
                }
            }
        }

        specialSection?.let { section ->
            searchSectionItem(section) { scope ->
                HookSectionCard(section, modifier = scope.sectionModifier) {
                    specialSectionSpecs.forEach { spec ->
                        HookOptionView(spec, modifier = scope.cardModifier(spec))
                    }
                }
            }
        }
    }
}

/** Wi-Fi 专属详情项：仅在 Wi-Fi 图标详情页返回，与目录 `sb_icon_wifi` 分区一致。 */
internal fun iconWifiSectionSpecs(id: String): List<OptionSpec> =
    if (id == StatusBarIconRegistry.WIFI) {
        statusBarSpecs(featureSpecs()).filter { it.key == StatusBarKeys.WIFI_ACTIVITY }
    } else {
        emptyList()
    }

/** 移动网络专属详情项：仅在移动网络图标详情页返回，与目录 `sb_icon_mobile` 分区一致。 */
internal fun iconMobileSectionSpecs(id: String): List<OptionSpec> =
    if (id == StatusBarIconRegistry.MOBILE) {
        val base = statusBarSpecs(featureSpecs()).filter { it.key != StatusBarKeys.WIFI_ACTIVITY }
        val activity = featureSpec(StatusBarExtraKeys.MOBILE_ACTIVITY)
        base.flatMap { spec ->
            if (spec.key == StatusBarKeys.HIDE_TYPE) listOf(spec, activity) else listOf(spec)
        } + listOf(featureSpec(StatusBarExtraKeys.MOBILE_TYPE_TEXT_CUSTOM))
    } else {
        emptyList()
    }

private fun masterSpec() = OptionSpec(
    key = StatusBarIconKeys.ENABLED,
    type = OptionType.SWITCH,
    titleRes = R.string.sb_icon_custom,
    summaryRes = R.string.sb_icon_custom_summary,
    targetPackages = listOf(StatusBarKeys.TARGET),
    showStatus = true,
)

private fun standaloneSpec(id: String) = OptionSpec(
    key = StatusBarIconKeys.standalone(id),
    type = OptionType.SWITCH,
    titleRes = R.string.sb_icon_mobile_type_standalone,
    summaryRes = R.string.sb_icon_mobile_type_standalone_summary,
    defaultBoolean = false,
    targetPackages = listOf(StatusBarKeys.TARGET),
    dependsOn = StatusBarIconKeys.ENABLED,
)

private fun textStyleSpecs(id: String): List<OptionSpec> {
    if (StatusBarIconRegistry.byId(id)?.textual != true) return emptyList()
    val target = listOf(StatusBarKeys.TARGET)
    val dependency = if (id == StatusBarIconRegistry.MOBILE_TYPE) {
        StatusBarIconKeys.standalone(id)
    } else {
        null
    }
    val specs = mutableListOf(
        slider(
            key = StatusBarIconKeys.fontWeight(id),
            title = R.string.sb_icon_font_weight,
            default = StatusBarIconRegistry.recommendedFontWeight(id).toFloat(),
            min = 100f,
            max = 900f,
            step = 10f,
            decimals = 0,
            unit = 0,
            target = target,
            masterKey = StatusBarIconKeys.fontWeightEnabled(id),
            masterTitle = R.string.sb_icon_font_weight_enable,
            masterSummary = R.string.sb_icon_font_weight_summary,
            dependsOn = dependency,
        ),
    )
    if (id == StatusBarIconRegistry.NETWORK_SPEED) {
        specs += slider(
            key = StatusBarIconKeys.speedFontSize(id),
            title = R.string.sb_speed_font_size,
            default = 7f,
            min = 6f,
            max = 24f,
            step = 0.5f,
            decimals = 1,
            unit = R.string.sb_unit_sp,
            target = target,
            masterKey = StatusBarIconKeys.fontSizeEnabled(id),
            masterTitle = R.string.sb_icon_font_size_enable,
            masterSummary = R.string.sb_icon_font_size_summary,
            masterDefault = ConfigState.float(StatusBarIconKeys.speedFontSize(id), 0f) > 0f,
        )
    } else {
        specs += slider(
            key = StatusBarIconKeys.fontSize(id),
            title = R.string.sb_icon_font_size,
            default = StatusBarIconRegistry.recommendedFontSizeFloat(id),
            min = if (id == StatusBarIconRegistry.MOBILE_TYPE) {
                MobileTypePolicy.MIN_FONT_SIZE
            } else {
                8f
            },
            max = if (id == StatusBarIconRegistry.MOBILE_TYPE) {
                MobileTypePolicy.MAX_FONT_SIZE
            } else {
                32f
            },
            step = if (id == StatusBarIconRegistry.MOBILE_TYPE) 0.5f else 1f,
            decimals = if (id == StatusBarIconRegistry.MOBILE_TYPE) 1 else 0,
            unit = R.string.sb_unit_sp,
            target = target,
            masterKey = StatusBarIconKeys.fontSizeEnabled(id),
            masterTitle = R.string.sb_icon_font_size_enable,
            masterSummary = R.string.sb_icon_font_size_summary,
            dependsOn = dependency,
        )
    }
    if (id == StatusBarIconRegistry.MOBILE_TYPE) {
        specs += slider(
            key = StatusBarIconKeys.subscriptSize(id),
            title = R.string.sb_icon_mobile_type_subscript_size,
            default = MobileTypePolicy.DEFAULT_SUBSCRIPT_SIZE,
            min = MobileTypePolicy.MIN_SUBSCRIPT_SIZE,
            max = MobileTypePolicy.MAX_SUBSCRIPT_SIZE,
            step = 0.5f,
            decimals = 1,
            unit = R.string.sb_unit_sp,
            target = target,
            dependsOn = dependency,
        )
        specs += slider(
            key = StatusBarIconKeys.subscriptDrop(id),
            title = R.string.sb_icon_mobile_type_subscript_drop,
            default = MobileTypePolicy.DEFAULT_SUBSCRIPT_DROP,
            min = MobileTypePolicy.MIN_SUBSCRIPT_DROP,
            max = MobileTypePolicy.MAX_SUBSCRIPT_DROP,
            step = 0.5f,
            decimals = 1,
            unit = R.string.sb_unit_dp,
            target = target,
            dependsOn = dependency,
        )
        specs += slider(
            key = StatusBarIconKeys.gaRightMargin(id),
            title = R.string.sb_icon_mobile_type_ga_right_margin,
            default = MobileTypePolicy.DEFAULT_GA_RIGHT_MARGIN,
            min = MobileTypePolicy.MIN_GA_RIGHT_MARGIN,
            max = MobileTypePolicy.MAX_GA_RIGHT_MARGIN,
            step = 0.5f,
            decimals = 1,
            unit = R.string.sb_unit_dp,
            target = target,
            dependsOn = dependency,
        )
    }
    return specs
}

private fun sizeSpacingSpecs(id: String): List<OptionSpec> {
    val target = listOf(StatusBarKeys.TARGET)
    val specs = listOf(
        slider(
            key = StatusBarIconKeys.scale(id),
            title = R.string.sb_icon_item_scale,
            default = 1f,
            min = 0.3f,
            max = 3f,
            step = 0.05f,
            decimals = 2,
            unit = R.string.sb_unit_scale,
            target = target,
        ),
        slider(
            key = StatusBarIconKeys.alpha(id),
            title = R.string.sb_icon_alpha,
            default = 1f,
            min = 0f,
            max = 1f,
            step = 0.05f,
            decimals = 2,
            unit = 0,
            target = target,
        ),
        slider(
            key = StatusBarIconKeys.gapStart(id),
            title = R.string.sb_icon_gap_start,
            default = 0f,
            min = -16f,
            max = 32f,
            step = 0.5f,
            decimals = 1,
            unit = R.string.sb_unit_dp,
            target = target,
        ),
        slider(
            key = StatusBarIconKeys.gapEnd(id),
            title = R.string.sb_icon_gap_end,
            default = 0f,
            min = -16f,
            max = 32f,
            step = 0.5f,
            decimals = 1,
            unit = R.string.sb_unit_dp,
            target = target,
        ),
    )
    return if (id == StatusBarIconRegistry.MOBILE_TYPE) {
        val dependency = StatusBarIconKeys.standalone(id)
        specs.map { it.copy(dependsOn = dependency) }
    } else {
        specs
    }
}

private fun offsetSpecs(id: String): List<OptionSpec> {
    val target = listOf(StatusBarKeys.TARGET)
    val specs = mutableListOf(
        slider(
            key = StatusBarIconKeys.offsetY(id),
            title = R.string.sb_icon_offset_y,
            default = 0f,
            min = -24f,
            max = 24f,
            step = 0.5f,
            decimals = 1,
            unit = R.string.sb_unit_dp,
            target = target,
        ),
    )
    if (id == StatusBarIconRegistry.CLOCK || id == StatusBarIconRegistry.NETWORK_SPEED) {
        specs += alignSpec(id)
    }
    return if (id == StatusBarIconRegistry.MOBILE_TYPE) {
        val dependency = StatusBarIconKeys.standalone(id)
        specs.map { it.copy(dependsOn = dependency) }
    } else {
        specs
    }
}

private fun displaySpec(component: StatusBarIconComponent): OptionSpec {
    val entries = buildList {
        add(R.string.sb_mode_system to StatusBarIconMode.SYSTEM.value)
        add(R.string.sb_mode_always to StatusBarIconMode.ALWAYS.value)
        add(R.string.sb_mode_hidden to StatusBarIconMode.HIDDEN.value)
        if (StatusBarIconRegistry.supportsControlCenterDisplay(component.id)) {
            add(R.string.sb_mode_cc_only_show to StatusBarIconMode.CC_ONLY_SHOW.value)
            add(R.string.sb_mode_cc_only_hide to StatusBarIconMode.CC_ONLY_HIDE.value)
        }
        component.conditions.forEach { condition ->
            add(
                conditionTitleRes(condition.value) to
                    "condition:${condition.value}",
            )
        }
    }
    return dropdown(
        key = StatusBarIconKeys.display(component.id),
        title = R.string.sb_icon_display_condition,
        entries = entries,
    ).copy(
        // 旧版 mode/condition/logic 没有 display 键时，下拉仍显示迁移后的真实条件。
        defaultString = effectiveDisplay(currentComponentConfig(component.id)).let { current ->
            if (!StatusBarIconRegistry.supportsControlCenterDisplay(component.id) &&
                (current == StatusBarIconMode.CC_ONLY_SHOW.value ||
                    current == StatusBarIconMode.CC_ONLY_HIDE.value)
            ) {
                StatusBarIconMode.SYSTEM.value
            } else {
                current
            }
        },
        dependsOn = if (component.id == StatusBarIconRegistry.MOBILE_TYPE) {
            StatusBarIconKeys.standalone(component.id)
        } else {
            StatusBarIconKeys.ENABLED
        },
    )
}

private fun alarmWithinSpec(component: StatusBarIconComponent): OptionSpec? {
    if (StatusBarIconCondition.ALARM_WITHIN !in component.conditions) return null
    return slider(
        key = StatusBarIconKeys.alarmWithin(component.id),
        title = R.string.sb_icon_alarm_within,
        default = 24f,
        min = 0f,
        max = 72f,
        step = 1f,
        decimals = 0,
        unit = R.string.sb_unit_hour,
        target = listOf(StatusBarKeys.TARGET),
        summary = R.string.sb_icon_alarm_within_summary,
        dependsOn = StatusBarIconKeys.display(component.id),
        dependsOnValues = setOf("condition:${StatusBarIconCondition.ALARM_WITHIN.value}"),
    )
}

private fun clockPatternSpecs(
    context: android.content.Context,
    includePad: Boolean,
    includeHorizontal: Boolean,
): List<OptionSpec> {
    val target = listOf(StatusBarKeys.TARGET)
    val timePattern = runCatching {
        (android.text.format.DateFormat.getTimeFormat(context) as? java.text.SimpleDateFormat)
            ?.toPattern()
    }.getOrNull().orEmpty().ifBlank { "HH:mm" }
    val datePattern = runCatching {
        android.text.format.DateFormat.getBestDateTimePattern(
            java.util.Locale.getDefault(),
            "EMMMd",
        )
    }.getOrNull().orEmpty().ifBlank { "E, MMM d" }
    val horizontalPattern = "$timePattern ${spaceBeforeWeekday(datePattern)}"
    return buildList {
        add(text(StatusBarIconKeys.CLOCK_PATTERN_STATUS, R.string.sb_clock_pattern_status, target, timePattern))
        add(text(StatusBarIconKeys.CLOCK_PATTERN_NOTIFICATION_BIG, R.string.sb_clock_pattern_notification_big, target, timePattern))
        add(
            text(
                StatusBarIconKeys.CLOCK_PATTERN_NOTIFICATION_SMALL,
                R.string.sb_clock_pattern_notification_small,
                target,
                datePattern,
            ),
        )
        add(
            text(
                StatusBarIconKeys.CLOCK_PATTERN_CONTROL_CENTER,
                R.string.sb_clock_pattern_control_center,
                target,
                datePattern,
            ),
        )
        if (includeHorizontal) {
            add(
                text(
                    StatusBarIconKeys.CLOCK_PATTERN_HORIZONTAL,
                    R.string.sb_clock_pattern_horizontal,
                    target,
                    horizontalPattern,
                ),
            )
        }
        if (includePad) {
            add(text(StatusBarIconKeys.CLOCK_PATTERN_PAD, R.string.sb_clock_pattern_pad, target, datePattern))
        }
    }
}

/** 日期与星期之间补一个空格；星期在最前或已有分隔符时保持原样。 */
private fun spaceBeforeWeekday(pattern: String): String {
    val index = pattern.indexOf("EEE")
    if (index <= 0) return pattern
    val previous = pattern[index - 1]
    if (previous.isWhitespace() ||
        previous == '(' || previous == '（' ||
        previous == ',' || previous == '，'
    ) {
        return pattern
    }
    return pattern.substring(0, index) + " " + pattern.substring(index)
}

private fun text(
    key: String,
    title: Int,
    target: List<String>,
    defaultPattern: String,
) = OptionSpec(
    key = key,
    type = OptionType.TEXT,
    titleRes = title,
    defaultString = defaultPattern,
    targetPackages = target,
    dependsOn = StatusBarIconKeys.ENABLED,
    masterKey = StatusBarIconKeys.clockCustom(key),
    masterTitleRes = R.string.sb_clock_custom,
)

private fun clockAmPmSpec() = OptionSpec(
    key = StatusBarIconKeys.CLOCK_AM_PM,
    type = OptionType.SWITCH,
    titleRes = R.string.sb_clock_am_pm,
    summaryRes = R.string.sb_clock_am_pm_summary,
    targetPackages = listOf(StatusBarKeys.TARGET),
    dependsOn = StatusBarIconKeys.ENABLED,
)

private fun clockRefreshSpec() = OptionSpec(
    key = StatusBarIconKeys.CLOCK_REFRESH,
    type = OptionType.SWITCH,
    titleRes = R.string.sb_clock_refresh,
    summaryRes = R.string.sb_clock_refresh_summary,
    targetPackages = listOf(StatusBarKeys.TARGET),
    dependsOn = StatusBarIconKeys.ENABLED,
)

private fun clockWidthSpec() = slider(
    key = StatusBarIconKeys.CLOCK_WIDTH,
    title = R.string.sb_clock_width,
    default = 60f,
    min = 20f,
    max = 240f,
    step = 1f,
    decimals = 0,
    unit = R.string.sb_unit_dp,
    target = listOf(StatusBarKeys.TARGET),
    masterKey = StatusBarIconKeys.CLOCK_LOCK_WIDTH,
    masterTitle = R.string.sb_clock_lock_width,
    masterSummary = R.string.sb_clock_lock_width_summary,
)

private fun alignSpec(id: String) = dropdown(
    key = StatusBarIconKeys.align(id),
    title = R.string.sb_icon_align,
    entries = alignEntries(),
)

private fun speedDropdownSpecs(id: String): List<OptionSpec> {
    val target = listOf(StatusBarKeys.TARGET)
    val styleKey = StatusBarIconKeys.speedStyle(id)
    val dualLine = setOf("dual_line")
    return listOf(
        dropdown(
            key = styleKey,
            title = R.string.sb_speed_style,
            entries = listOf(
                R.string.sb_speed_style_system to "system",
                R.string.sb_speed_style_single to "single_line",
                R.string.sb_speed_style_dual to "dual_line",
            ),
        ),
        dropdown(
            key = StatusBarIconKeys.speedUnitStyle(id),
            title = R.string.sb_speed_unit_style,
            entries = listOf(
                R.string.sb_speed_unit_style_kb_s to "kb_s",
                R.string.sb_speed_unit_style_k to "k",
                R.string.sb_speed_unit_style_kb to "kb",
                R.string.sb_speed_unit_style_kbit to "kbit",
                R.string.sb_speed_unit_style_kbit_s to "kbit_s",
                R.string.sb_speed_unit_style_none to "none",
            ),
        ).copy(defaultString = "kb_s"),
        dropdown(
            key = StatusBarIconKeys.speedDualArrowStyle(id),
            title = R.string.sb_speed_arrow_style,
            entries = listOf(
                R.string.sb_speed_arrow_arrow to "arrow",
                R.string.sb_speed_arrow_triangle to "triangle",
                R.string.sb_speed_arrow_none to "none",
            ),
        ).copy(
            defaultString = "arrow",
            dependsOn = styleKey,
            dependsOnValues = dualLine,
        ),
        dropdown(
            key = StatusBarIconKeys.speedDualArrowPosition(id),
            title = R.string.sb_speed_arrow_position,
            entries = listOf(
                R.string.sb_speed_arrow_left to "left",
                R.string.sb_speed_arrow_right to "right",
            ),
        ).copy(
            defaultString = "left",
            dependsOn = StatusBarIconKeys.speedDualArrowStyle(id),
            dependsOnValues = setOf("arrow", "triangle"),
        ),
        OptionSpec(
            key = StatusBarIconKeys.speedDualUploadFirst(id),
            type = OptionType.SWITCH,
            titleRes = R.string.sb_speed_dual_upload_first,
            summaryRes = R.string.sb_speed_dual_upload_first_summary,
            defaultBoolean = true,
            targetPackages = target,
            dependsOn = styleKey,
            dependsOnValues = dualLine,
        ),
        slider(
            key = StatusBarIconKeys.speedRowGap(id),
            title = R.string.sb_speed_row_gap,
            default = 0f,
            min = -4f,
            max = 12f,
            step = 0.5f,
            decimals = 1,
            unit = R.string.sb_unit_dp,
            target = target,
            summary = R.string.sb_speed_row_gap_summary,
            dependsOn = styleKey,
            dependsOnValues = dualLine,
        ),
        slider(
            key = StatusBarIconKeys.speedSlowThreshold(id),
            title = R.string.sb_speed_slow_threshold,
            default = 10f,
            min = 0f,
            max = 1024f,
            step = 1f,
            decimals = 0,
            unit = R.string.sb_speed_unit_kb,
            target = target,
            summary = R.string.sb_speed_slow_threshold_summary,
            masterKey = StatusBarIconKeys.speedSlowHide(id),
            masterTitle = R.string.sb_speed_slow_hide,
            masterSummary = R.string.sb_speed_slow_hide_summary,
        ),
        slider(
            key = StatusBarIconKeys.speedInterval(id),
            title = R.string.sb_speed_interval,
            default = 1f,
            min = 1f,
            max = 10f,
            step = 1f,
            decimals = 0,
            unit = R.string.sb_speed_interval_unit,
            target = target,
        ),
    )
}

private fun maxNotificationSpec(id: String) = slider(
    key = StatusBarIconKeys.maxNotifications(id),
    title = R.string.sb_icon_max_notifications,
    default = 3f,
    min = 1f,
    max = 16f,
    step = 1f,
    decimals = 0,
    unit = 0,
    target = listOf(StatusBarKeys.TARGET),
)

private fun notificationMultiDotSpec(id: String) = OptionSpec(
    key = StatusBarIconKeys.notificationMultiDot(id),
    type = OptionType.SWITCH,
    titleRes = R.string.sb_icon_notification_multi_dot,
    summaryRes = R.string.sb_icon_notification_multi_dot_summary,
    defaultBoolean = false,
    targetPackages = listOf(StatusBarKeys.TARGET),
    dependsOn = StatusBarIconKeys.ENABLED,
)

private fun alignEntries(): List<Pair<Int, String>> = listOf(
    R.string.sb_align_system to "system",
    R.string.sb_align_start to "start",
    R.string.sb_align_center to "center",
    R.string.sb_align_end to "end",
)

private fun dropdown(
    key: String,
    title: Int,
    entries: List<Pair<Int, String>>,
) = OptionSpec(
    key = key,
    type = OptionType.DROPDOWN,
    titleRes = title,
    defaultString = entries.first().second,
    entryResIds = entries.map { it.first },
    entryValues = entries.map { it.second },
    targetPackages = listOf(StatusBarKeys.TARGET),
    dependsOn = StatusBarIconKeys.ENABLED,
)

private fun slider(
    key: String,
    title: Int,
    default: Float,
    min: Float,
    max: Float,
    step: Float,
    decimals: Int,
    unit: Int,
    target: List<String>,
    summary: Int = 0,
    masterKey: String? = null,
    masterTitle: Int = 0,
    masterSummary: Int = 0,
    masterDefault: Boolean = false,
    dependsOn: String? = null,
    dependsOnValues: Set<String> = emptySet(),
) = OptionSpec(
    key = key,
    type = OptionType.SLIDER,
    titleRes = title,
    summaryRes = summary,
    sliderValueLabelRes = title,
    defaultFloat = default,
    sliderMin = min,
    sliderMax = max,
    sliderStep = step,
    sliderDecimals = decimals,
    sliderUnitRes = unit,
    targetPackages = target,
    dependsOn = dependsOn ?: StatusBarIconKeys.ENABLED,
    dependsOnValues = dependsOnValues,
    masterKey = masterKey,
    masterTitleRes = masterTitle,
    masterSummaryRes = masterSummary,
    masterDefault = masterDefault,
)

@Composable
private fun ClockFormatDocsAction() {
    val context = LocalContext.current
    AppTopAppBarIconAction(
        onClick = {
            try {
                context.startActivity(
                    Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://zhuti.designer.xiaomi.com/docs/grammar/#时间日期"),
                    ),
                )
            } catch (_: Throwable) {}
        },
    ) {
        Icon(
            imageVector = MiuixIcons.Symbol.Help.toImageVector(),
            contentDescription = stringResource(R.string.sb_clock_format_docs),
            tint = MiuixTheme.colorScheme.onSurface,
        )
    }
}
