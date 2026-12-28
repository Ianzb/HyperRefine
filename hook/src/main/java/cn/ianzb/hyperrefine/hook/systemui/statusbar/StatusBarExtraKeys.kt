package cn.ianzb.hyperrefine.hook.systemui.statusbar

object StatusBarExtraKeys {
    const val TARGET = "com.android.systemui"

    const val LEGACY_DOUBLE_TAP_SLEEP = "statusbar_double_tap_sleep"
    const val SINGLE_TAP_ACTION = "statusbar_single_tap_action"
    const val DOUBLE_TAP_ACTION = "statusbar_double_tap_action"
    const val HIDE_BEFORE_SCREENSHOT = "statusbar_hide_before_screenshot"
    const val HIDE_ISLAND_BEFORE_SCREENSHOT = "statusbar_hide_island_before_screenshot"

    const val ACTION_DEFAULT = "default"
    const val ACTION_DISABLED = "disabled"
    const val ACTION_NOTIFICATIONS = "notifications"
    const val ACTION_QUICK_SETTINGS = "quick_settings"
    const val ACTION_LOCK_SCREEN = "lock_screen"
    const val ACTION_SCREENSHOT = "screenshot"
    const val ACTION_BACK = "back"
    const val ACTION_HOME = "home"
    const val ACTION_RECENTS = "recents"
    const val ACTION_SCREEN_RECOGNITION = "screen_recognition"
    const val ACTION_XIAOAI = "xiaoai"
    const val ACTION_FLOATING_WINDOW = "floating_window"
    const val ACTION_SCROLL_TO_TOP = "scroll_to_top"

    val ACTION_VALUES: List<String> = listOf(
        ACTION_DEFAULT,
        ACTION_DISABLED,
        ACTION_NOTIFICATIONS,
        ACTION_QUICK_SETTINGS,
        ACTION_LOCK_SCREEN,
        ACTION_SCREENSHOT,
        ACTION_BACK,
        ACTION_HOME,
        ACTION_RECENTS,
        ACTION_SCREEN_RECOGNITION,
        ACTION_XIAOAI,
        ACTION_FLOATING_WINDOW,
        ACTION_SCROLL_TO_TOP,
    )

    const val BATTERY_HIDE_ICON = "battery_detail_hide_icon"
    const val BATTERY_HIDE_DIGITAL = "battery_detail_hide_digital"
    const val BATTERY_HIDE_PERCENT_MARK = "battery_detail_hide_percent_mark"
    const val BATTERY_HIDE_CHARGE = "battery_detail_hide_charge"

    const val MOBILE_ACTIVITY = "statusbar_mobile_hide_activity"
    const val MOBILE_TYPE_TEXT_CUSTOM = "statusbar_mobile_type_custom_text"
}
