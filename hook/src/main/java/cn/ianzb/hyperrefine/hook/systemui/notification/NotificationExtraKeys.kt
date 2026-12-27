package cn.ianzb.hyperrefine.hook.systemui.notification

object NotificationExtraKeys {
    const val TARGET = "com.android.systemui"

    const val CHANNEL_MENU_REDIRECT = "notification_channel_menu_redirect"
    const val FREE_FORM_SLIDE = "notification_freeform_slide"
    const val SCREEN_ON_SILENT = "notification_screen_on_silent"
    const val ZEN_SOUND_FIX = "notification_zen_sound_fix"

    const val DEFAULT_EXPAND = "notification_default_expand"
    const val DEFAULT_EXPAND_PACKAGES = "notification_default_expand_packages"

    const val HEADS_UP_AUTO_COLLAPSE = "notification_heads_up_auto_collapse"
    const val HEADS_UP_COLLAPSE_DELAY = "notification_heads_up_collapse_delay"

    const val MEDIA_CUSTOM_ACTIONS_UNLOCK = "media_custom_actions_unlock"

    const val AUTO_EXPAND = "notification_auto_expand_mode"
    const val AUTO_EXPAND_DEFAULT = "0"
    const val AUTO_EXPAND_FIRST = "1"
    const val AUTO_EXPAND_UNGROUPED = "2"
    val AUTO_EXPAND_VALUES: List<String> = listOf(AUTO_EXPAND_DEFAULT, AUTO_EXPAND_FIRST, AUTO_EXPAND_UNGROUPED)
    const val AUTO_EXPAND_IGNORE_FOCUS = "notification_auto_expand_ignore_focus"

    const val PINNED_APPS_ENABLED = "notification_pinned_apps_enabled"
    const val PINNED_APPS_RULES = "notification_pinned_apps_rules"

    const val DISABLE_WHITELIST = "notification_whitelist_disable"
}
