/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 126828eb62ae2d790998d7edfafb99d06b9943c6.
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
    val offsetXdp: Int,
    val offsetYdp: Int,
    val innerGapDp: Int,
    val leftIconOffsetDp: Int,
    val cellDisplayMode: String,
    val showOnLockscreen: Boolean,
    val showOnQsHeader: Boolean,
    val colorMode: String,
    val customChargeColor: Int,
    val customLowBattColor: Int,
    val customPowerSaveColor: Int,
    val customVpnColor: Int,
    val fillEnabled: Boolean,
    val fillColor: Int,
    val fillAlpha: Int,
    val tapAction: String,
    val tapTileSpec: String,
    val tapTileLabel: String,
    val longPressAction: String,
    val longPressTileSpec: String,
    val longPressTileLabel: String,
    val hapticEnabled: Boolean,
    val toastEnabled: Boolean,
    val lowBattThreshold: Int,
) {
    val hasAnyGesture: Boolean
        get() = hasTapAction || hasLongPressAction

    val hasTapAction: Boolean
        get() = tapAction != CapsuleBarKeys.ACTION_NONE

    val hasLongPressAction: Boolean
        get() = longPressAction != CapsuleBarKeys.ACTION_NONE

    /** 启用胶囊且任一手势需要活体磁贴（固定开关官方路径或指定快捷磁贴）时缓存磁贴。 */
    val needsTileBridge: Boolean
        get() = CapsuleTileContract.needsTileBridge(enabled, tapAction, longPressAction)

    /** 只有配置了用户指定快捷磁贴手势时才需要列表选择器广播接收器。 */
    val needsTilePicker: Boolean
        get() = CapsuleTileContract.needsTilePicker(enabled, tapAction, longPressAction)

    val isRing: Boolean get() = style == CapsuleBarKeys.STYLE_RING

    val isCustomColorMode: Boolean get() = colorMode == CapsuleBarKeys.COLOR_MODE_CUSTOM

    val isAccentDisabled: Boolean get() = colorMode == CapsuleBarKeys.COLOR_MODE_OFF

    val isGenText: Boolean get() = cellDisplayMode == CapsuleBarKeys.CELL_DISPLAY_GEN

    companion object {
        val DEFAULT: CapsuleConfig = CapsuleConfig(
            enabled = CapsuleBarKeys.DEFAULT_ENABLED,
            style = CapsuleBarKeys.DEFAULT_STYLE,
            scalePercent = CapsuleBarKeys.DEFAULT_SCALE,
            offsetXdp = CapsuleBarKeys.DEFAULT_OFFSET_X,
            offsetYdp = CapsuleBarKeys.DEFAULT_OFFSET_Y,
            innerGapDp = CapsuleBarKeys.DEFAULT_INNER_GAP,
            leftIconOffsetDp = CapsuleBarKeys.DEFAULT_LEFT_ICON_OFFSET,
            cellDisplayMode = CapsuleBarKeys.DEFAULT_CELL_DISPLAY,
            showOnLockscreen = CapsuleBarKeys.DEFAULT_SHOW_LOCKSCREEN,
            showOnQsHeader = CapsuleBarKeys.DEFAULT_SHOW_QS_HEADER,
            colorMode = CapsuleBarKeys.DEFAULT_COLOR_MODE,
            customChargeColor = CapsuleColorUtils.parse(CapsuleBarKeys.DEFAULT_CUSTOM_CHARGE_COLOR)!!,
            customLowBattColor = CapsuleColorUtils.parse(CapsuleBarKeys.DEFAULT_CUSTOM_LOW_BATT_COLOR)!!,
            customPowerSaveColor = CapsuleColorUtils.parse(CapsuleBarKeys.DEFAULT_CUSTOM_POWER_SAVE_COLOR)!!,
            customVpnColor = CapsuleColorUtils.parse(CapsuleBarKeys.DEFAULT_CUSTOM_VPN_COLOR)!!,
            fillEnabled = CapsuleBarKeys.DEFAULT_FILL_ENABLED,
            fillColor = CapsuleColorUtils.parse(CapsuleBarKeys.DEFAULT_FILL_COLOR)!!,
            fillAlpha = CapsuleBarKeys.DEFAULT_FILL_ALPHA,
            tapAction = CapsuleBarKeys.DEFAULT_TAP_ACTION,
            tapTileSpec = CapsuleBarKeys.DEFAULT_TAP_TILE_SPEC,
            tapTileLabel = CapsuleBarKeys.DEFAULT_TAP_TILE_LABEL,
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
        return CapsuleConfig(
            enabled = source.boolean(d.ENABLED, d.DEFAULT_ENABLED),
            style = d.styleOf(source.string(d.STYLE, d.DEFAULT_STYLE)),
            scalePercent = d.clampScale(source.int(d.SCALE, d.DEFAULT_SCALE)),
            offsetXdp = d.clampOffsetX(source.int(d.OFFSET_X, d.DEFAULT_OFFSET_X)),
            offsetYdp = d.clampOffsetY(source.int(d.OFFSET_Y, d.DEFAULT_OFFSET_Y)),
            innerGapDp = d.clampInnerGap(source.int(d.INNER_GAP, d.DEFAULT_INNER_GAP)),
            leftIconOffsetDp = d.clampLeftIconOffset(
                source.int(d.LEFT_ICON_OFFSET, d.DEFAULT_LEFT_ICON_OFFSET),
            ),
            cellDisplayMode = d.cellDisplayOf(source.string(d.CELL_DISPLAY, d.DEFAULT_CELL_DISPLAY)),
            showOnLockscreen = source.boolean(d.SHOW_LOCKSCREEN, d.DEFAULT_SHOW_LOCKSCREEN),
            showOnQsHeader = source.boolean(d.SHOW_QS_HEADER, d.DEFAULT_SHOW_QS_HEADER),
            colorMode = d.colorModeOf(source.string(d.COLOR_MODE, d.DEFAULT_COLOR_MODE)),
            customChargeColor = parseHex(
                source.string(d.CUSTOM_CHARGE_COLOR, d.DEFAULT_CUSTOM_CHARGE_COLOR),
                d.DEFAULT_CUSTOM_CHARGE_COLOR,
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
