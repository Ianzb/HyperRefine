/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 126828eb62ae2d790998d7edfafb99d06b9943c6.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: preference keys, defaults and clamping consolidated for Host/UI sharing.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

/**
 * 状态栏胶囊的配置键、取值与约束。
 *
 * 所有键同时被 App 侧 `OptionSpec` 与 Hook 侧 `BaseHook.key` / `CapsuleConfig` 使用，
 * 禁止任一端单独改名。
 */
object CapsuleBarKeys {
    const val TARGET = "com.android.systemui"
    const val PREFIX = "statusbar_capsule_"

    const val ENABLED = "statusbar_capsule_enabled"
    const val STYLE = "statusbar_capsule_style"
    const val SCALE = "statusbar_capsule_scale"
    const val OFFSET_X = "statusbar_capsule_offset_x"
    const val OFFSET_Y = "statusbar_capsule_offset_y"
    const val INNER_GAP = "statusbar_capsule_inner_gap"
    const val LEFT_ICON_OFFSET = "statusbar_capsule_left_icon_offset"
    const val CELL_DISPLAY = "statusbar_capsule_cell_display"
    const val SHOW_LOCKSCREEN = "statusbar_capsule_show_lockscreen"
    const val SHOW_QS_HEADER = "statusbar_capsule_show_qs_header"
    const val COLOR_MODE = "statusbar_capsule_color_mode"
    const val CUSTOM_CHARGE_COLOR = "statusbar_capsule_custom_charge_color"
    const val CUSTOM_LOW_BATT_COLOR = "statusbar_capsule_custom_low_batt_color"
    const val CUSTOM_POWER_SAVE_COLOR = "statusbar_capsule_custom_power_save_color"
    const val CUSTOM_VPN_COLOR = "statusbar_capsule_custom_vpn_color"
    const val FILL_ENABLED = "statusbar_capsule_fill_enabled"
    const val FILL_COLOR = "statusbar_capsule_fill_color"
    const val FILL_ALPHA = "statusbar_capsule_fill_alpha"
    const val TAP_ACTION = "statusbar_capsule_tap_action"
    const val TAP_TILE_SPEC = "statusbar_capsule_tap_tile_spec"
    const val TAP_TILE_LABEL = "statusbar_capsule_tap_tile_label"
    const val LONG_PRESS_ACTION = "statusbar_capsule_long_press_action"
    const val LONG_PRESS_TILE_SPEC = "statusbar_capsule_long_press_tile_spec"
    const val LONG_PRESS_TILE_LABEL = "statusbar_capsule_long_press_tile_label"
    const val HAPTIC_ENABLED = "statusbar_capsule_haptic_enabled"
    const val TOAST_ENABLED = "statusbar_capsule_toast_enabled"
    const val LOW_BATT_THRESHOLD = "statusbar_capsule_low_batt_threshold"

    const val DEFAULT_ENABLED = false
    const val DEFAULT_STYLE = "capsule"
    const val STYLE_CAPSULE = "capsule"
    const val STYLE_RING = "ring"
    const val DEFAULT_SCALE = 100
    const val DEFAULT_OFFSET_X = 0
    const val DEFAULT_OFFSET_Y = 0
    const val DEFAULT_INNER_GAP = 0
    const val DEFAULT_LEFT_ICON_OFFSET = 0
    const val DEFAULT_CELL_DISPLAY = "icon"
    const val CELL_DISPLAY_ICON = "icon"
    const val CELL_DISPLAY_GEN = "gen"
    const val DEFAULT_SHOW_LOCKSCREEN = true
    const val DEFAULT_SHOW_QS_HEADER = true
    const val COLOR_MODE_MONET = "monet"
    const val COLOR_MODE_CUSTOM = "custom"
    const val COLOR_MODE_OFF = "off"
    const val DEFAULT_COLOR_MODE = COLOR_MODE_CUSTOM
    const val DEFAULT_CUSTOM_CHARGE_COLOR = "#4ADE80"
    const val DEFAULT_CUSTOM_LOW_BATT_COLOR = "#FF897D"
    const val DEFAULT_CUSTOM_POWER_SAVE_COLOR = "#FDD663"
    const val DEFAULT_CUSTOM_VPN_COLOR = "#4285F4"
    const val DEFAULT_FILL_ENABLED = false
    const val DEFAULT_FILL_COLOR = "#55000000"
    const val DEFAULT_FILL_ALPHA = 30
    const val DEFAULT_TAP_ACTION = "none"
    const val DEFAULT_TAP_TILE_SPEC = ""
    const val DEFAULT_TAP_TILE_LABEL = ""
    const val DEFAULT_LONG_PRESS_ACTION = "none"
    const val DEFAULT_LONG_PRESS_TILE_SPEC = ""
    const val DEFAULT_LONG_PRESS_TILE_LABEL = ""
    const val DEFAULT_HAPTIC_ENABLED = true
    const val DEFAULT_TOAST_ENABLED = true
    const val DEFAULT_LOW_BATT_THRESHOLD = 20

    const val MIN_SCALE = 60
    const val MAX_SCALE = 150
    const val MIN_OFFSET_X = -24
    const val MAX_OFFSET_X = 24
    const val MIN_OFFSET_Y = -12
    const val MAX_OFFSET_Y = 12
    const val MIN_INNER_GAP = -12
    const val MAX_INNER_GAP = 8
    /** 间距渲染偏移：设置值 0 dp 对应旧版 −2 dp 的实际视觉间距。 */
    const val INNER_GAP_RENDER_OFFSET_DP = -2
    const val MIN_LEFT_ICON_OFFSET = -6
    const val MAX_LEFT_ICON_OFFSET = 6
    /** 左侧图标渲染偏移：设置值 0 dp 对应向左 2 dp 的实际位移。 */
    const val LEFT_ICON_OFFSET_RENDER_OFFSET_DP = -2
    const val MIN_FILL_ALPHA = 0
    const val MAX_FILL_ALPHA = 100
    const val MIN_LOW_BATT_THRESHOLD = 0
    const val MAX_LOW_BATT_THRESHOLD = 50

    const val ACTION_NONE = "none"
    const val ACTION_MOBILE_DATA = "mobile_data"
    const val ACTION_POWER_SAVE = "power_save"
    const val ACTION_WIFI = "wifi"
    const val ACTION_BLUETOOTH = "bluetooth"
    const val ACTION_FLASHLIGHT = "flashlight"
    const val ACTION_AUTO_ROTATE = "auto_rotate"
    const val ACTION_DND = "dnd"
    const val ACTION_RINGER_MODE = "ringer_mode"
    const val ACTION_AIRPLANE = "airplane"
    const val ACTION_LOCK_SCREEN = "lock_screen"
    const val ACTION_SCREENSHOT = "screenshot"
    const val ACTION_EXPAND_NOTIF = "expand_notif"
    const val ACTION_EXPAND_QS = "expand_qs"
    const val ACTION_QS_TILE = "qs_tile"

    val ACTION_VALUES: List<String> = listOf(
        ACTION_NONE,
        ACTION_MOBILE_DATA,
        ACTION_POWER_SAVE,
        ACTION_WIFI,
        ACTION_BLUETOOTH,
        ACTION_FLASHLIGHT,
        ACTION_AUTO_ROTATE,
        ACTION_DND,
        ACTION_RINGER_MODE,
        ACTION_AIRPLANE,
        ACTION_LOCK_SCREEN,
        ACTION_SCREENSHOT,
        ACTION_EXPAND_NOTIF,
        ACTION_EXPAND_QS,
        ACTION_QS_TILE,
    )

    /** 与 [ACTION_VALUES] 顺序一致的中文动作名，用于单测与兜底文案（UI 使用字符串资源）。 */
    val ACTION_LABELS: List<String> = listOf(
        "无动作（关闭此手势）",
        "开关移动数据流量",
        "开关省电模式",
        "开关 Wi-Fi",
        "开关蓝牙",
        "开关手电筒",
        "开关自动旋转",
        "开关勿扰模式",
        "切换响铃 / 震动 / 静音",
        "开关飞行模式",
        "息屏锁屏",
        "截取屏幕",
        "展开通知栏",
        "展开快捷设置面板",
        "改变指定快捷磁贴状态",
    )

    val STYLE_VALUES = listOf(STYLE_CAPSULE, STYLE_RING)
    val CELL_DISPLAY_VALUES = listOf(CELL_DISPLAY_ICON, CELL_DISPLAY_GEN)
    val COLOR_MODE_VALUES = listOf(COLOR_MODE_MONET, COLOR_MODE_CUSTOM, COLOR_MODE_OFF)

    val ALL: List<String> = listOf(
        STYLE, SCALE, OFFSET_X, OFFSET_Y, INNER_GAP, LEFT_ICON_OFFSET, CELL_DISPLAY,
        SHOW_LOCKSCREEN, SHOW_QS_HEADER, COLOR_MODE,
        CUSTOM_CHARGE_COLOR, CUSTOM_LOW_BATT_COLOR, CUSTOM_POWER_SAVE_COLOR, CUSTOM_VPN_COLOR,
        FILL_ENABLED, FILL_COLOR, FILL_ALPHA,
        TAP_ACTION, TAP_TILE_SPEC, TAP_TILE_LABEL,
        LONG_PRESS_ACTION, LONG_PRESS_TILE_SPEC, LONG_PRESS_TILE_LABEL,
        HAPTIC_ENABLED, TOAST_ENABLED, LOW_BATT_THRESHOLD,
    )

    fun isValidAction(action: String): Boolean = action in ACTION_VALUES

    fun actionOf(value: String?, fallback: String): String =
        if (value != null && value in ACTION_VALUES) value else fallback

    fun styleOf(value: String?): String =
        if (value in STYLE_VALUES) value!! else DEFAULT_STYLE

    fun cellDisplayOf(value: String?): String =
        if (value in CELL_DISPLAY_VALUES) value!! else DEFAULT_CELL_DISPLAY

    fun colorModeOf(value: String?): String =
        if (value in COLOR_MODE_VALUES) value!! else DEFAULT_COLOR_MODE

    fun clampThreshold(value: Int): Int = value.coerceIn(MIN_LOW_BATT_THRESHOLD, MAX_LOW_BATT_THRESHOLD)

    fun clampOffsetX(value: Int): Int = value.coerceIn(MIN_OFFSET_X, MAX_OFFSET_X)

    fun clampOffsetY(value: Int): Int = value.coerceIn(MIN_OFFSET_Y, MAX_OFFSET_Y)

    fun clampScale(value: Int): Int = value.coerceIn(MIN_SCALE, MAX_SCALE)

    fun clampInnerGap(value: Int): Int = value.coerceIn(MIN_INNER_GAP, MAX_INNER_GAP)

    fun effectiveInnerGapDp(value: Int): Int = clampInnerGap(value) + INNER_GAP_RENDER_OFFSET_DP

    fun clampLeftIconOffset(value: Int): Int = value.coerceIn(MIN_LEFT_ICON_OFFSET, MAX_LEFT_ICON_OFFSET)

    fun effectiveLeftIconOffsetDp(value: Int): Int =
        clampLeftIconOffset(value) + LEFT_ICON_OFFSET_RENDER_OFFSET_DP

    fun clampFillAlpha(value: Int): Int = value.coerceIn(MIN_FILL_ALPHA, MAX_FILL_ALPHA)
}
