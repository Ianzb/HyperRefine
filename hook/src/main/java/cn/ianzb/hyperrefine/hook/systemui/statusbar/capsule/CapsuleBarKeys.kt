/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 7b8a0b8f779f585f10773902127f5c60f2e1ed93.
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
    const val CONTENT_SCALE_PCT = "statusbar_capsule_content_scale_pct"
    const val ICON_SCALE_PCT = "statusbar_capsule_icon_scale_pct"
    const val FONT_WEIGHT = "statusbar_capsule_font_weight"
    const val OFFSET_X = "statusbar_capsule_offset_x"
    const val OFFSET_Y = "statusbar_capsule_offset_y"
    const val INNER_GAP = "statusbar_capsule_inner_gap"
    const val LEFT_ICON_OFFSET = "statusbar_capsule_left_icon_offset"
    const val CELL_DISPLAY = "statusbar_capsule_cell_display"
    const val ADAPTIVE_WIDTH = "statusbar_capsule_adaptive_width"
    const val CAPSULE_ITEMS = "statusbar_capsule_items"
    const val CAPSULE_MAX_ITEMS = "statusbar_capsule_max_items"
    const val CAPSULE_SEPARATOR_DOT = "statusbar_capsule_separator_dot"
    const val RING_CENTER_ITEM = "statusbar_capsule_ring_center_item"
    const val RING_SHAPE_MODE = "statusbar_capsule_ring_shape_mode"
    const val RING_CHARGE_LIGHTNING = "statusbar_capsule_ring_charge_lightning"
    const val RING_BOLT_POS = "statusbar_capsule_ring_bolt_pos"
    const val RING_OUTER_INFO = "statusbar_capsule_ring_outer_info"
    const val RING_OUTER_SIDE = "statusbar_capsule_ring_outer_side"
    const val SHOW_WIFI_ICON = "statusbar_capsule_show_wifi_icon"
    const val SHOW_SIGNAL_DOTS = "statusbar_capsule_show_signal_dots"
    const val SINGLE_DATA_SIM = "statusbar_capsule_single_data_sim"
    const val NO_SIM_BOTTOM_BATTERY = "statusbar_capsule_no_sim_bottom_battery"
    const val ANTI_BURN_IN = "statusbar_capsule_anti_burn_in"
    const val CHARGING_WAVY_PROGRESS = "statusbar_capsule_charging_wavy_progress"
    const val DUAL_CELL_BATTERY = "statusbar_capsule_dual_cell_battery"
    const val SHADE_GLIDE_ANIM = "statusbar_capsule_shade_glide_anim"
    const val SHOW_LOCKSCREEN = "statusbar_capsule_show_lockscreen"
    const val SHOW_QS_HEADER = "statusbar_capsule_show_qs_header"
    const val COLOR_MODE = "statusbar_capsule_color_mode"
    const val CUSTOM_CHARGE_COLOR = "statusbar_capsule_custom_charge_color"
    const val CUSTOM_FAST_CHARGE_COLOR = "statusbar_capsule_custom_fast_charge_color"
    const val CUSTOM_LOW_BATT_COLOR = "statusbar_capsule_custom_low_batt_color"
    const val CUSTOM_POWER_SAVE_COLOR = "statusbar_capsule_custom_power_save_color"
    const val CUSTOM_VPN_COLOR = "statusbar_capsule_custom_vpn_color"
    const val FILL_ENABLED = "statusbar_capsule_fill_enabled"
    const val FILL_COLOR = "statusbar_capsule_fill_color"
    const val FILL_ALPHA = "statusbar_capsule_fill_alpha"
    const val TAP_ACTION = "statusbar_capsule_tap_action"
    const val TAP_TILE_SPEC = "statusbar_capsule_tap_tile_spec"
    const val TAP_TILE_LABEL = "statusbar_capsule_tap_tile_label"
    const val DOUBLE_TAP_ACTION = "statusbar_capsule_double_tap_action"
    const val DOUBLE_TAP_TILE_SPEC = "statusbar_capsule_double_tap_tile_spec"
    const val DOUBLE_TAP_TILE_LABEL = "statusbar_capsule_double_tap_tile_label"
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
    const val DEFAULT_CONTENT_SCALE_PCT = 100
    const val DEFAULT_ICON_SCALE_PCT = 100
    const val DEFAULT_FONT_WEIGHT = 700
    const val DEFAULT_OFFSET_X = 0
    const val DEFAULT_OFFSET_Y = 0
    const val DEFAULT_INNER_GAP = 0
    const val DEFAULT_LEFT_ICON_OFFSET = 0
    const val DEFAULT_CELL_DISPLAY = "icon"
    const val CELL_DISPLAY_ICON = "icon"
    const val CELL_DISPLAY_GEN = "gen"
    const val DEFAULT_ADAPTIVE_WIDTH = true
    const val DEFAULT_CAPSULE_MAX_ITEMS = 5
    const val DEFAULT_CAPSULE_SEPARATOR_DOT = false
    const val DEFAULT_RING_CENTER_ITEM = "net"
    const val DEFAULT_RING_SHAPE_MODE = "open"
    const val RING_SHAPE_OPEN = "open"
    const val RING_SHAPE_ROUND = "round"
    const val DEFAULT_RING_CHARGE_LIGHTNING = false
    const val DEFAULT_RING_BOLT_POS = "top"
    const val RING_BOLT_TOP = "top"
    const val RING_BOLT_LEFT = "left"
    const val RING_BOLT_RIGHT = "right"
    const val DEFAULT_RING_OUTER_INFO = "none"
    const val RING_OUTER_INFO_NONE = "none"
    const val RING_OUTER_INFO_POWER_TEMP = "power_temp"
    const val RING_OUTER_INFO_BATT_POWER = "batt_power"
    const val RING_OUTER_INFO_POWER = "power"
    const val RING_OUTER_INFO_TEMP = "temp"
    const val DEFAULT_RING_OUTER_SIDE = "left"
    const val RING_OUTER_SIDE_LEFT = "left"
    const val RING_OUTER_SIDE_RIGHT = "right"
    const val DEFAULT_SHOW_WIFI_ICON = true
    const val DEFAULT_SHOW_SIGNAL_DOTS = true
    const val DEFAULT_SINGLE_DATA_SIM = false
    const val DEFAULT_NO_SIM_BOTTOM_BATTERY = false
    const val DEFAULT_ANTI_BURN_IN = true
    const val DEFAULT_CHARGING_WAVY_PROGRESS = false
    const val DEFAULT_DUAL_CELL_BATTERY = false
    const val DEFAULT_SHADE_GLIDE_ANIM = false
    const val DEFAULT_SHOW_LOCKSCREEN = true
    const val DEFAULT_SHOW_QS_HEADER = true
    const val COLOR_MODE_MONET = "monet"
    const val COLOR_MODE_PIXEL_MONET = "pixel_monet"
    const val COLOR_MODE_CUSTOM = "custom"
    const val COLOR_MODE_OFF = "off"
    const val DEFAULT_COLOR_MODE = COLOR_MODE_CUSTOM
    const val DEFAULT_CUSTOM_CHARGE_COLOR = "#4ADE80"
    const val DEFAULT_CUSTOM_FAST_CHARGE_COLOR = "#4ADE80"
    const val DEFAULT_CUSTOM_LOW_BATT_COLOR = "#FF897D"
    const val DEFAULT_CUSTOM_POWER_SAVE_COLOR = "#FDD663"
    const val DEFAULT_CUSTOM_VPN_COLOR = "#4285F4"
    const val DEFAULT_FILL_ENABLED = false
    const val DEFAULT_FILL_COLOR = "#55000000"
    const val DEFAULT_FILL_ALPHA = 30
    const val DEFAULT_TAP_ACTION = "none"
    const val DEFAULT_TAP_TILE_SPEC = ""
    const val DEFAULT_TAP_TILE_LABEL = ""
    const val DEFAULT_DOUBLE_TAP_ACTION = "none"
    const val DEFAULT_DOUBLE_TAP_TILE_SPEC = ""
    const val DEFAULT_DOUBLE_TAP_TILE_LABEL = ""
    const val DEFAULT_LONG_PRESS_ACTION = "none"
    const val DEFAULT_LONG_PRESS_TILE_SPEC = ""
    const val DEFAULT_LONG_PRESS_TILE_LABEL = ""
    const val DEFAULT_HAPTIC_ENABLED = true
    const val DEFAULT_TOAST_ENABLED = true
    const val DEFAULT_LOW_BATT_THRESHOLD = 20

    const val MIN_SCALE = 60
    const val MAX_SCALE = 150
    const val MIN_CONTENT_SCALE = 70
    const val MAX_CONTENT_SCALE = 130
    const val MIN_FONT_WEIGHT = 400
    const val MAX_FONT_WEIGHT = 900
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
    const val MIN_CAPSULE_ITEMS = 2
    const val MAX_CAPSULE_MAX_ITEMS = 8

    const val ACTION_NONE = "none"
    const val ACTION_MOBILE_DATA = "mobile_data"
    const val ACTION_POWER_SAVE = "power_save"
    const val ACTION_WIFI = "wifi"
    const val ACTION_BLUETOOTH = "bluetooth"
    const val ACTION_LOCATION = "location"
    const val ACTION_FLASHLIGHT = "flashlight"
    const val ACTION_AUTO_ROTATE = "auto_rotate"
    const val ACTION_DND = "dnd"
    const val ACTION_RINGER_MODE = "ringer_mode"
    const val ACTION_AIRPLANE = "airplane"
    const val ACTION_LOCK_SCREEN = "lock_screen"
    const val ACTION_SCREENSHOT = "screenshot"
    const val ACTION_MEDIA_PLAY_PAUSE = "media_play_pause"
    const val ACTION_EXPAND_NOTIF = "expand_notif"
    const val ACTION_EXPAND_QS = "expand_qs"
    const val ACTION_QS_TILE = "qs_tile"

    val ACTION_VALUES: List<String> = listOf(
        ACTION_NONE,
        ACTION_MOBILE_DATA,
        ACTION_POWER_SAVE,
        ACTION_WIFI,
        ACTION_BLUETOOTH,
        ACTION_LOCATION,
        ACTION_FLASHLIGHT,
        ACTION_AUTO_ROTATE,
        ACTION_DND,
        ACTION_RINGER_MODE,
        ACTION_AIRPLANE,
        ACTION_LOCK_SCREEN,
        ACTION_SCREENSHOT,
        ACTION_MEDIA_PLAY_PAUSE,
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
        "开关定位",
        "开关手电筒",
        "开关自动旋转",
        "开关勿扰模式",
        "切换响铃 / 震动 / 静音",
        "开关飞行模式",
        "息屏锁屏",
        "截取屏幕",
        "媒体播放 / 暂停",
        "展开通知栏",
        "展开快捷设置面板",
        "改变指定快捷磁贴状态",
    )

    // 胶囊 / 圆环显示槽位
    const val SLOT_NET = "net"
    const val SLOT_BATTERY = "battery"
    const val SLOT_BLUETOOTH = "bluetooth"
    const val SLOT_NFC = "nfc"
    const val SLOT_WATTAGE = "wattage"
    const val SLOT_RINGER = "ringer"
    const val SLOT_ALARM = "alarm"
    const val SLOT_LOCATION = "location"
    const val SLOT_DND = "dnd"
    const val SLOT_HOTSPOT = "hotspot"
    const val SLOT_TEMP = "temp"
    const val SLOT_AIRPLANE = "airplane"
    const val SLOT_NET_SPEED = "net_speed"
    const val SLOT_NONE = "none"

    const val DEFAULT_CAPSULE_ITEMS = "$SLOT_NET,$SLOT_BATTERY"

    val SLOT_VALUES: List<String> = listOf(
        SLOT_NET,
        SLOT_BATTERY,
        SLOT_BLUETOOTH,
        SLOT_NFC,
        SLOT_WATTAGE,
        SLOT_RINGER,
        SLOT_ALARM,
        SLOT_LOCATION,
        SLOT_DND,
        SLOT_HOTSPOT,
        SLOT_TEMP,
        SLOT_AIRPLANE,
        SLOT_NET_SPEED,
    )

    /** 与 [SLOT_VALUES] 顺序一致的中文槽位名，用于单测与兜底文案（UI 使用字符串资源）。 */
    val SLOT_LABELS: List<String> = listOf(
        "Wi-Fi / 移动数据",
        "电量数字",
        "蓝牙连接",
        "NFC 状态",
        "功耗 / 充电功率",
        "响铃模式（响铃 / 震动 / 静音）",
        "闹钟",
        "定位（GPS）",
        "勿扰模式",
        "移动热点",
        "电池温度",
        "飞行模式",
        "上下行网速",
    )

    val STYLE_VALUES = listOf(STYLE_CAPSULE, STYLE_RING)
    val CELL_DISPLAY_VALUES = listOf(CELL_DISPLAY_ICON, CELL_DISPLAY_GEN)
    val COLOR_MODE_VALUES = listOf(COLOR_MODE_MONET, COLOR_MODE_PIXEL_MONET, COLOR_MODE_CUSTOM, COLOR_MODE_OFF)
    val RING_SHAPE_VALUES = listOf(RING_SHAPE_OPEN, RING_SHAPE_ROUND)
    val RING_BOLT_POS_VALUES = listOf(RING_BOLT_TOP, RING_BOLT_LEFT, RING_BOLT_RIGHT)
    val RING_OUTER_INFO_VALUES = listOf(
        RING_OUTER_INFO_NONE,
        RING_OUTER_INFO_POWER_TEMP,
        RING_OUTER_INFO_BATT_POWER,
        RING_OUTER_INFO_POWER,
        RING_OUTER_INFO_TEMP,
    )
    val RING_OUTER_SIDE_VALUES = listOf(RING_OUTER_SIDE_LEFT, RING_OUTER_SIDE_RIGHT)

    val ALL: List<String> = listOf(
        STYLE, SCALE, CONTENT_SCALE_PCT, ICON_SCALE_PCT, FONT_WEIGHT,
        OFFSET_X, OFFSET_Y, INNER_GAP, LEFT_ICON_OFFSET, CELL_DISPLAY,
        ADAPTIVE_WIDTH, CAPSULE_ITEMS, CAPSULE_MAX_ITEMS, CAPSULE_SEPARATOR_DOT,
        RING_CENTER_ITEM, RING_SHAPE_MODE, RING_CHARGE_LIGHTNING, RING_BOLT_POS,
        RING_OUTER_INFO, RING_OUTER_SIDE,
        SHOW_WIFI_ICON, SHOW_SIGNAL_DOTS, SINGLE_DATA_SIM, NO_SIM_BOTTOM_BATTERY,
        ANTI_BURN_IN, CHARGING_WAVY_PROGRESS, DUAL_CELL_BATTERY,
        SHADE_GLIDE_ANIM,
        SHOW_LOCKSCREEN, SHOW_QS_HEADER, COLOR_MODE,
        CUSTOM_CHARGE_COLOR, CUSTOM_FAST_CHARGE_COLOR, CUSTOM_LOW_BATT_COLOR,
        CUSTOM_POWER_SAVE_COLOR, CUSTOM_VPN_COLOR,
        FILL_ENABLED, FILL_COLOR, FILL_ALPHA,
        TAP_ACTION, TAP_TILE_SPEC, TAP_TILE_LABEL,
        DOUBLE_TAP_ACTION, DOUBLE_TAP_TILE_SPEC, DOUBLE_TAP_TILE_LABEL,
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

    fun ringShapeOf(value: String?): String =
        if (value in RING_SHAPE_VALUES) value!! else DEFAULT_RING_SHAPE_MODE

    fun ringBoltPosOf(value: String?): String =
        if (value in RING_BOLT_POS_VALUES) value!! else DEFAULT_RING_BOLT_POS

    fun ringOuterInfoOf(value: String?): String =
        if (value in RING_OUTER_INFO_VALUES) value!! else DEFAULT_RING_OUTER_INFO

    fun ringOuterSideOf(value: String?): String =
        if (value in RING_OUTER_SIDE_VALUES) value!! else DEFAULT_RING_OUTER_SIDE

    fun isValidSlot(slot: String?): Boolean = slot != null && slot in SLOT_VALUES

    fun slotLabel(slot: String?): String {
        val index = SLOT_VALUES.indexOf(slot)
        return if (index >= 0) SLOT_LABELS[index] else slot.orEmpty()
    }

    /** 解析并去重截断胶囊槽位；不足 2 项时自动补默认网络 / 电量项。 */
    fun parseCapsuleItems(raw: String?, maxItems: Int): List<String> {
        val limit = clampMaxItems(maxItems)
        val out = ArrayList<String>()
        if (raw != null) {
            for (part in raw.split(',')) {
                val id = part.trim()
                if (id in SLOT_VALUES && id !in out) {
                    out.add(id)
                    if (out.size >= limit) break
                }
            }
        }
        if (out.size < MIN_CAPSULE_ITEMS) {
            for (def in listOf(SLOT_NET, SLOT_BATTERY)) {
                if (def !in out) {
                    out.add(def)
                    if (out.size >= MIN_CAPSULE_ITEMS) break
                }
            }
        }
        return out.take(limit)
    }

    fun joinCapsuleItems(items: List<String>): String =
        if (items.isEmpty()) DEFAULT_CAPSULE_ITEMS else items.joinToString(",")

    fun clampThreshold(value: Int): Int = value.coerceIn(MIN_LOW_BATT_THRESHOLD, MAX_LOW_BATT_THRESHOLD)

    fun clampOffsetX(value: Int): Int = value.coerceIn(MIN_OFFSET_X, MAX_OFFSET_X)

    fun clampOffsetY(value: Int): Int = value.coerceIn(MIN_OFFSET_Y, MAX_OFFSET_Y)

    fun clampScale(value: Int): Int = value.coerceIn(MIN_SCALE, MAX_SCALE)

    fun clampContentScale(value: Int): Int = value.coerceIn(MIN_CONTENT_SCALE, MAX_CONTENT_SCALE)

    fun clampFontWeight(value: Int): Int =
        (((value + 50) / 100) * 100).coerceIn(MIN_FONT_WEIGHT, MAX_FONT_WEIGHT)

    fun clampInnerGap(value: Int): Int = value.coerceIn(MIN_INNER_GAP, MAX_INNER_GAP)

    fun effectiveInnerGapDp(value: Int): Int = clampInnerGap(value) + INNER_GAP_RENDER_OFFSET_DP

    fun clampLeftIconOffset(value: Int): Int = value.coerceIn(MIN_LEFT_ICON_OFFSET, MAX_LEFT_ICON_OFFSET)

    fun effectiveLeftIconOffsetDp(value: Int): Int =
        clampLeftIconOffset(value) + LEFT_ICON_OFFSET_RENDER_OFFSET_DP

    fun clampFillAlpha(value: Int): Int = value.coerceIn(MIN_FILL_ALPHA, MAX_FILL_ALPHA)

    fun clampMaxItems(value: Int): Int = value.coerceIn(MIN_CAPSULE_ITEMS, MAX_CAPSULE_MAX_ITEMS)
}
