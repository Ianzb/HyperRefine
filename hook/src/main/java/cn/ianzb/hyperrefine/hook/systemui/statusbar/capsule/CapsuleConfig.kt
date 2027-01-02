/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 7b8a0b8f779f585f10773902127f5c60f2e1ed93.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: immutable config snapshot read from HyperRefine preferences instead of
 * standalone SharedPreferences / broadcasts.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/** 配置读取的最小抽象，Hook 侧读 [HookPrefs]，App 侧读 ConfigState，单测可用 Map。 */
interface CapsulePrefsSource {
    fun boolean(key: String, default: Boolean): Boolean
    fun string(key: String, default: String): String
    fun int(key: String, default: Int): Int
}

object HookCapsulePrefsSource : CapsulePrefsSource {
    override fun boolean(key: String, default: Boolean): Boolean = HookPrefs.getBoolean(key, default)
    override fun string(key: String, default: String): String =
        HookPrefs.getString(key, default) ?: default

    override fun int(key: String, default: Int): Int = HookPrefs.getIntFlexible(key, default)
}

data class CapsuleConfig(
    val enabled: Boolean,
    val style: String,
    val scalePercent: Int,
    val contentScalePercent: Int,
    val iconScalePercent: Int,
    val fontWeight: Int,
    val offsetXdp: Int,
    val offsetYdp: Int,
    val innerGapDp: Int,
    val leftIconOffsetDp: Int,
    val cellDisplayMode: String,
    val adaptiveWidth: Boolean,
    val capsuleItems: String,
    val capsuleMaxItems: Int,
    val capsuleSeparatorDot: Boolean,
    val ringCenterItem: String,
    val ringShapeMode: String,
    val ringChargeLightning: Boolean,
    val ringBoltPos: String,
    val ringOuterInfo: String,
    val ringOuterSide: String,
    val showWifiIcon: Boolean,
    val showSignalDots: Boolean,
    val singleDataSim: Boolean,
    val noSimBottomBattery: Boolean,
    val antiBurnIn: Boolean,
    val chargingWavyProgress: Boolean,
    val dualCellBattery: Boolean,
    val shadeGlideAnim: Boolean,
    val showOnLockscreen: Boolean,
    val showOnQsHeader: Boolean,
    val colorMode: String,
    val customChargeColor: Int,
    val customFastChargeColor: Int,
    val customLowBattColor: Int,
    val customPowerSaveColor: Int,
    val customVpnColor: Int,
    val fillEnabled: Boolean,
    val fillColor: Int,
    val fillAlpha: Int,
    val tapAction: String,
    val tapTileSpec: String,
    val tapTileLabel: String,
    val doubleTapAction: String,
    val doubleTapTileSpec: String,
    val doubleTapTileLabel: String,
    val longPressAction: String,
    val longPressTileSpec: String,
    val longPressTileLabel: String,
    val hapticEnabled: Boolean,
    val toastEnabled: Boolean,
    val lowBattThreshold: Int,
) {
    val hasAnyGesture: Boolean
        get() = hasTapAction || hasDoubleTapAction || hasLongPressAction

    val hasTapAction: Boolean
        get() = tapAction != CapsuleBarKeys.ACTION_NONE

    val hasDoubleTapAction: Boolean
        get() = doubleTapAction != CapsuleBarKeys.ACTION_NONE

    val hasLongPressAction: Boolean
        get() = longPressAction != CapsuleBarKeys.ACTION_NONE

    /** 启用胶囊且任一手势需要活体磁贴（固定开关官方路径或指定快捷磁贴）时缓存磁贴。 */
    val needsTileBridge: Boolean
        get() = CapsuleTileContract.needsTileBridge(
            enabled, tapAction, doubleTapAction, longPressAction
        )

    /** 只有配置了用户指定快捷磁贴手势时才需要列表选择器广播接收器。 */
    val needsTilePicker: Boolean
        get() = CapsuleTileContract.needsTilePicker(
            enabled, tapAction, doubleTapAction, longPressAction
        )

    val isRing: Boolean get() = style == CapsuleBarKeys.STYLE_RING

    val isRoundRing: Boolean get() = isRing && ringShapeMode == CapsuleBarKeys.RING_SHAPE_ROUND

    val isCustomColorMode: Boolean get() = colorMode == CapsuleBarKeys.COLOR_MODE_CUSTOM

    val isPixelMonetMode: Boolean get() = colorMode == CapsuleBarKeys.COLOR_MODE_PIXEL_MONET

    val isAccentDisabled: Boolean get() = colorMode == CapsuleBarKeys.COLOR_MODE_OFF

    val isGenText: Boolean get() = cellDisplayMode == CapsuleBarKeys.CELL_DISPLAY_GEN

    val visibleCapsuleItems: List<String>
        get() = CapsuleBarKeys.parseCapsuleItems(capsuleItems, capsuleMaxItems)

    val hasRingOuterInfo: Boolean
        get() = ringOuterInfo != CapsuleBarKeys.RING_OUTER_INFO_NONE

    companion object {
        val DEFAULT: CapsuleConfig = CapsuleConfig(
            enabled = CapsuleBarKeys.DEFAULT_ENABLED,
            style = CapsuleBarKeys.DEFAULT_STYLE,
            scalePercent = CapsuleBarKeys.DEFAULT_SCALE,
            contentScalePercent = CapsuleBarKeys.DEFAULT_CONTENT_SCALE_PCT,
            iconScalePercent = CapsuleBarKeys.DEFAULT_ICON_SCALE_PCT,
            fontWeight = CapsuleBarKeys.DEFAULT_FONT_WEIGHT,
            offsetXdp = CapsuleBarKeys.DEFAULT_OFFSET_X,
            offsetYdp = CapsuleBarKeys.DEFAULT_OFFSET_Y,
            innerGapDp = CapsuleBarKeys.DEFAULT_INNER_GAP,
            leftIconOffsetDp = CapsuleBarKeys.DEFAULT_LEFT_ICON_OFFSET,
            cellDisplayMode = CapsuleBarKeys.DEFAULT_CELL_DISPLAY,
            adaptiveWidth = CapsuleBarKeys.DEFAULT_ADAPTIVE_WIDTH,
            capsuleItems = CapsuleBarKeys.DEFAULT_CAPSULE_ITEMS,
            capsuleMaxItems = CapsuleBarKeys.DEFAULT_CAPSULE_MAX_ITEMS,
            capsuleSeparatorDot = CapsuleBarKeys.DEFAULT_CAPSULE_SEPARATOR_DOT,
            ringCenterItem = CapsuleBarKeys.DEFAULT_RING_CENTER_ITEM,
            ringShapeMode = CapsuleBarKeys.DEFAULT_RING_SHAPE_MODE,
            ringChargeLightning = CapsuleBarKeys.DEFAULT_RING_CHARGE_LIGHTNING,
            ringBoltPos = CapsuleBarKeys.DEFAULT_RING_BOLT_POS,
            ringOuterInfo = CapsuleBarKeys.DEFAULT_RING_OUTER_INFO,
            ringOuterSide = CapsuleBarKeys.DEFAULT_RING_OUTER_SIDE,
            showWifiIcon = CapsuleBarKeys.DEFAULT_SHOW_WIFI_ICON,
            showSignalDots = CapsuleBarKeys.DEFAULT_SHOW_SIGNAL_DOTS,
            singleDataSim = CapsuleBarKeys.DEFAULT_SINGLE_DATA_SIM,
            noSimBottomBattery = CapsuleBarKeys.DEFAULT_NO_SIM_BOTTOM_BATTERY,
            antiBurnIn = CapsuleBarKeys.DEFAULT_ANTI_BURN_IN,
            chargingWavyProgress = CapsuleBarKeys.DEFAULT_CHARGING_WAVY_PROGRESS,
            dualCellBattery = CapsuleBarKeys.DEFAULT_DUAL_CELL_BATTERY,
            shadeGlideAnim = CapsuleBarKeys.DEFAULT_SHADE_GLIDE_ANIM,
            showOnLockscreen = CapsuleBarKeys.DEFAULT_SHOW_LOCKSCREEN,
            showOnQsHeader = CapsuleBarKeys.DEFAULT_SHOW_QS_HEADER,
            colorMode = CapsuleBarKeys.DEFAULT_COLOR_MODE,
            customChargeColor = CapsuleColorUtils.parse(CapsuleBarKeys.DEFAULT_CUSTOM_CHARGE_COLOR)!!,
            customFastChargeColor = CapsuleColorUtils.parse(CapsuleBarKeys.DEFAULT_CUSTOM_FAST_CHARGE_COLOR)!!,
            customLowBattColor = CapsuleColorUtils.parse(CapsuleBarKeys.DEFAULT_CUSTOM_LOW_BATT_COLOR)!!,
            customPowerSaveColor = CapsuleColorUtils.parse(CapsuleBarKeys.DEFAULT_CUSTOM_POWER_SAVE_COLOR)!!,
            customVpnColor = CapsuleColorUtils.parse(CapsuleBarKeys.DEFAULT_CUSTOM_VPN_COLOR)!!,
            fillEnabled = CapsuleBarKeys.DEFAULT_FILL_ENABLED,
            fillColor = CapsuleColorUtils.parse(CapsuleBarKeys.DEFAULT_FILL_COLOR)!!,
            fillAlpha = CapsuleBarKeys.DEFAULT_FILL_ALPHA,
            tapAction = CapsuleBarKeys.DEFAULT_TAP_ACTION,
            tapTileSpec = CapsuleBarKeys.DEFAULT_TAP_TILE_SPEC,
            tapTileLabel = CapsuleBarKeys.DEFAULT_TAP_TILE_LABEL,
            doubleTapAction = CapsuleBarKeys.DEFAULT_DOUBLE_TAP_ACTION,
            doubleTapTileSpec = CapsuleBarKeys.DEFAULT_DOUBLE_TAP_TILE_SPEC,
            doubleTapTileLabel = CapsuleBarKeys.DEFAULT_DOUBLE_TAP_TILE_LABEL,
            longPressAction = CapsuleBarKeys.DEFAULT_LONG_PRESS_ACTION,
            longPressTileSpec = CapsuleBarKeys.DEFAULT_LONG_PRESS_TILE_SPEC,
            longPressTileLabel = CapsuleBarKeys.DEFAULT_LONG_PRESS_TILE_LABEL,
            hapticEnabled = CapsuleBarKeys.DEFAULT_HAPTIC_ENABLED,
            toastEnabled = CapsuleBarKeys.DEFAULT_TOAST_ENABLED,
            lowBattThreshold = CapsuleBarKeys.DEFAULT_LOW_BATT_THRESHOLD,
        )
    }
}

object CapsuleConfigReader {

    fun readHook(): CapsuleConfig = read(HookCapsulePrefsSource)

    fun read(source: CapsulePrefsSource): CapsuleConfig {
        val d = CapsuleBarKeys
        val maxItems = d.clampMaxItems(source.int(d.CAPSULE_MAX_ITEMS, d.DEFAULT_CAPSULE_MAX_ITEMS))
        val items = d.joinCapsuleItems(
            d.parseCapsuleItems(source.string(d.CAPSULE_ITEMS, d.DEFAULT_CAPSULE_ITEMS), maxItems)
        )
        val ringCenter = source.string(d.RING_CENTER_ITEM, d.DEFAULT_RING_CENTER_ITEM).let {
            if (it == d.SLOT_NONE || d.isValidSlot(it)) it else d.DEFAULT_RING_CENTER_ITEM
        }
        return CapsuleConfig(
            enabled = source.boolean(d.ENABLED, d.DEFAULT_ENABLED),
            style = d.styleOf(source.string(d.STYLE, d.DEFAULT_STYLE)),
            scalePercent = d.clampScale(source.int(d.SCALE, d.DEFAULT_SCALE)),
            contentScalePercent = d.clampContentScale(
                source.int(d.CONTENT_SCALE_PCT, d.DEFAULT_CONTENT_SCALE_PCT)
            ),
            iconScalePercent = d.clampContentScale(
                source.int(d.ICON_SCALE_PCT, d.DEFAULT_ICON_SCALE_PCT)
            ),
            fontWeight = d.clampFontWeight(source.int(d.FONT_WEIGHT, d.DEFAULT_FONT_WEIGHT)),
            offsetXdp = d.clampOffsetX(source.int(d.OFFSET_X, d.DEFAULT_OFFSET_X)),
            offsetYdp = d.clampOffsetY(source.int(d.OFFSET_Y, d.DEFAULT_OFFSET_Y)),
            innerGapDp = d.clampInnerGap(source.int(d.INNER_GAP, d.DEFAULT_INNER_GAP)),
            leftIconOffsetDp = d.clampLeftIconOffset(
                source.int(d.LEFT_ICON_OFFSET, d.DEFAULT_LEFT_ICON_OFFSET),
            ),
            cellDisplayMode = d.cellDisplayOf(source.string(d.CELL_DISPLAY, d.DEFAULT_CELL_DISPLAY)),
            adaptiveWidth = source.boolean(d.ADAPTIVE_WIDTH, d.DEFAULT_ADAPTIVE_WIDTH),
            capsuleItems = items,
            capsuleMaxItems = maxItems,
            capsuleSeparatorDot = source.boolean(d.CAPSULE_SEPARATOR_DOT, d.DEFAULT_CAPSULE_SEPARATOR_DOT),
            ringCenterItem = ringCenter,
            ringShapeMode = d.ringShapeOf(source.string(d.RING_SHAPE_MODE, d.DEFAULT_RING_SHAPE_MODE)),
            ringChargeLightning = source.boolean(
                d.RING_CHARGE_LIGHTNING, d.DEFAULT_RING_CHARGE_LIGHTNING
            ),
            ringBoltPos = d.ringBoltPosOf(source.string(d.RING_BOLT_POS, d.DEFAULT_RING_BOLT_POS)),
            ringOuterInfo = d.ringOuterInfoOf(
                source.string(d.RING_OUTER_INFO, d.DEFAULT_RING_OUTER_INFO)
            ),
            ringOuterSide = d.ringOuterSideOf(
                source.string(d.RING_OUTER_SIDE, d.DEFAULT_RING_OUTER_SIDE)
            ),
            showWifiIcon = source.boolean(d.SHOW_WIFI_ICON, d.DEFAULT_SHOW_WIFI_ICON),
            showSignalDots = source.boolean(d.SHOW_SIGNAL_DOTS, d.DEFAULT_SHOW_SIGNAL_DOTS),
            singleDataSim = source.boolean(d.SINGLE_DATA_SIM, d.DEFAULT_SINGLE_DATA_SIM),
            noSimBottomBattery = source.boolean(
                d.NO_SIM_BOTTOM_BATTERY, d.DEFAULT_NO_SIM_BOTTOM_BATTERY
            ),
            antiBurnIn = source.boolean(d.ANTI_BURN_IN, d.DEFAULT_ANTI_BURN_IN),
            chargingWavyProgress = source.boolean(
                d.CHARGING_WAVY_PROGRESS, d.DEFAULT_CHARGING_WAVY_PROGRESS
            ),
            dualCellBattery = source.boolean(d.DUAL_CELL_BATTERY, d.DEFAULT_DUAL_CELL_BATTERY),
            shadeGlideAnim = source.boolean(d.SHADE_GLIDE_ANIM, d.DEFAULT_SHADE_GLIDE_ANIM),
            showOnLockscreen = source.boolean(d.SHOW_LOCKSCREEN, d.DEFAULT_SHOW_LOCKSCREEN),
            showOnQsHeader = source.boolean(d.SHOW_QS_HEADER, d.DEFAULT_SHOW_QS_HEADER),
            colorMode = d.colorModeOf(source.string(d.COLOR_MODE, d.DEFAULT_COLOR_MODE)),
            customChargeColor = parseHex(
                source.string(d.CUSTOM_CHARGE_COLOR, d.DEFAULT_CUSTOM_CHARGE_COLOR),
                d.DEFAULT_CUSTOM_CHARGE_COLOR,
            ),
            customFastChargeColor = parseHex(
                source.string(d.CUSTOM_FAST_CHARGE_COLOR, d.DEFAULT_CUSTOM_FAST_CHARGE_COLOR),
                d.DEFAULT_CUSTOM_FAST_CHARGE_COLOR,
            ),
            customLowBattColor = parseHex(
                source.string(d.CUSTOM_LOW_BATT_COLOR, d.DEFAULT_CUSTOM_LOW_BATT_COLOR),
                d.DEFAULT_CUSTOM_LOW_BATT_COLOR,
            ),
            customPowerSaveColor = parseHex(
                source.string(d.CUSTOM_POWER_SAVE_COLOR, d.DEFAULT_CUSTOM_POWER_SAVE_COLOR),
                d.DEFAULT_CUSTOM_POWER_SAVE_COLOR,
            ),
            customVpnColor = parseHex(
                source.string(d.CUSTOM_VPN_COLOR, d.DEFAULT_CUSTOM_VPN_COLOR),
                d.DEFAULT_CUSTOM_VPN_COLOR,
            ),
            fillEnabled = source.boolean(d.FILL_ENABLED, d.DEFAULT_FILL_ENABLED),
            fillColor = parseHex(source.string(d.FILL_COLOR, d.DEFAULT_FILL_COLOR), d.DEFAULT_FILL_COLOR),
            fillAlpha = d.clampFillAlpha(source.int(d.FILL_ALPHA, d.DEFAULT_FILL_ALPHA)),
            tapAction = d.actionOf(source.string(d.TAP_ACTION, d.DEFAULT_TAP_ACTION), d.DEFAULT_TAP_ACTION),
            tapTileSpec = source.string(d.TAP_TILE_SPEC, d.DEFAULT_TAP_TILE_SPEC),
            tapTileLabel = source.string(d.TAP_TILE_LABEL, d.DEFAULT_TAP_TILE_LABEL),
            doubleTapAction = d.actionOf(
                source.string(d.DOUBLE_TAP_ACTION, d.DEFAULT_DOUBLE_TAP_ACTION),
                d.DEFAULT_DOUBLE_TAP_ACTION,
            ),
            doubleTapTileSpec = source.string(d.DOUBLE_TAP_TILE_SPEC, d.DEFAULT_DOUBLE_TAP_TILE_SPEC),
            doubleTapTileLabel = source.string(d.DOUBLE_TAP_TILE_LABEL, d.DEFAULT_DOUBLE_TAP_TILE_LABEL),
            longPressAction = d.actionOf(
                source.string(d.LONG_PRESS_ACTION, d.DEFAULT_LONG_PRESS_ACTION),
                d.DEFAULT_LONG_PRESS_ACTION,
            ),
            longPressTileSpec = source.string(d.LONG_PRESS_TILE_SPEC, d.DEFAULT_LONG_PRESS_TILE_SPEC),
            longPressTileLabel = source.string(d.LONG_PRESS_TILE_LABEL, d.DEFAULT_LONG_PRESS_TILE_LABEL),
            hapticEnabled = source.boolean(d.HAPTIC_ENABLED, d.DEFAULT_HAPTIC_ENABLED),
            toastEnabled = source.boolean(d.TOAST_ENABLED, d.DEFAULT_TOAST_ENABLED),
            lowBattThreshold = d.clampThreshold(source.int(d.LOW_BATT_THRESHOLD, d.DEFAULT_LOW_BATT_THRESHOLD)),
        )
    }

    private fun parseHex(value: String, fallback: String): Int =
        CapsuleColorUtils.parse(value) ?: CapsuleColorUtils.parse(fallback)!!
}
