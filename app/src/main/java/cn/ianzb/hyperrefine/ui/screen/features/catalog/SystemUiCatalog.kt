package cn.ianzb.hyperrefine.ui.screen.features.catalog

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.aod.AodKeys
import cn.ianzb.hyperrefine.hook.home.HomeExtraKeys
import cn.ianzb.hyperrefine.hook.home.HomeKeys
import cn.ianzb.hyperrefine.hook.misound.AppVolumeKeys
import cn.ianzb.hyperrefine.hook.notification.NotificationKeys
import cn.ianzb.hyperrefine.hook.settings.SettingsExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.CcTileTiltHook
import cn.ianzb.hyperrefine.hook.systemui.VolumeBarKeys
import cn.ianzb.hyperrefine.hook.systemui.controlcenter.ControlCenterExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.glass.CcGlassKeys
import cn.ianzb.hyperrefine.hook.systemui.lockscreen.LockScreenExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.notification.NotificationExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.plugin.SuperIslandKeys
import cn.ianzb.hyperrefine.hook.systemui.power.PowerMenuKeys
import cn.ianzb.hyperrefine.hook.systemui.radius.CcRadiusKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule.CapsuleBarKeys
import cn.ianzb.hyperrefine.hook.xmsf.XmsfKeys
import cn.ianzb.hyperrefine.ui.screen.features.*

internal fun systemUiPages(f: CatalogSectionFactory): List<CatalogPage> = with(f) {
    listOf(
        CatalogPage(
            id = KEY_SYSTEM_UI,
            titleRes = R.string.feature_system_ui,
            sections = listOf(
                keySection(
                    0,
                    KEY_STATUS_BAR_ROOT,
                    KEY_CONTROL_CENTER,
                    KEY_NOTIFICATION_CENTER,
                    KEY_VOLUME_PANEL,
                    KEY_GLASS,
                    KEY_APPEARANCE,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_STATUS_BAR_ROOT,
            titleRes = R.string.section_status_bar,
            parentId = KEY_SYSTEM_UI,
            sections = listOf(
                keySection(0, KEY_STATUS_BAR, KEY_STATUS_BAR_CAPSULE),
                keySection(
                    R.string.ext_sec_sb_behavior,
                    StatusBarExtraKeys.SINGLE_TAP_ACTION,
                    StatusBarExtraKeys.DOUBLE_TAP_ACTION,
                    StatusBarExtraKeys.HIDE_BEFORE_SCREENSHOT,
                    StatusBarExtraKeys.HIDE_ISLAND_BEFORE_SCREENSHOT,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_CONTROL_CENTER,
            titleRes = R.string.feature_control_center,
            parentId = KEY_SYSTEM_UI,
            sections = listOf(
                keySection(
                    R.string.section_cc_style_buttons,
                    ControlCenterExtraKeys.STYLE_UNLOCK,
                    ControlCenterExtraKeys.HIDE_EDIT_BUTTON,
                    ControlCenterExtraKeys.SHOW_WEATHER,
                    ControlCenterExtraKeys.SHOW_WEATHER_CITY,
                ),
                keySection(
                    R.string.section_cc_tile_extensions,
                    ControlCenterExtraKeys.STOCK_TILES_COMPLETE,
                    ControlCenterExtraKeys.GMS_TILE,
                ),
                keySection(
                    R.string.section_cc_tile_effects,
                    CcTileTiltHook.KEY,
                    CcGlassKeys.CARD_PRESS_LIGHT,
                    ControlCenterExtraKeys.EXTRA_DIM_ICON_FIX,
                    ControlCenterExtraKeys.TILE_AUTO_COLLAPSE,
                ),
                keySection(
                    R.string.section_cc_media,
                    NotificationExtraKeys.MEDIA_CUSTOM_ACTIONS_UNLOCK,
                ),
                keySection(
                    R.string.cc_ext_section_carrier,
                    ControlCenterExtraKeys.HIDE_CARRIER_SIM1,
                    ControlCenterExtraKeys.HIDE_CARRIER_SIM2,
                    ControlCenterExtraKeys.HIDE_CARRIER_HD,
                ),
                keySection(
                    R.string.cc_section_sliders,
                    ccBrightnessArrow,
                    ccVolumeArrow,
                ),
                keySection(
                    R.string.section_related_settings,
                    KEY_GLASS,
                    KEY_CC_RADIUS,
                    isRelatedJump = true,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_NOTIFICATION_CENTER,
            titleRes = R.string.notification_center_title,
            parentId = KEY_SYSTEM_UI,
            sections = listOf(
                keySection(
                    R.string.notification_section_display,
                    NotificationKeys.GROUP_SWIPE_CLIP,
                    NotificationKeys.DISABLE_FOLD,
                    NotificationKeys.REMOVE_LIMIT,
                ),
                keySection(
                    R.string.notification_section_lockscreen,
                    NotificationKeys.KEEP_ON_LOCKSCREEN,
                    NotificationKeys.ALLOW_LOCKSCREEN,
                    LockScreenExtraKeys.BLE_UNLOCK_TOAST_HIDE,
                ),
                keySection(
                    R.string.notification_section_lockscreen_status_bar,
                    LockScreenExtraKeys.KEEP_START_CONTAINER,
                    LockScreenExtraKeys.HIDE_CARRIER_SIM1,
                    LockScreenExtraKeys.HIDE_CARRIER_SIM2,
                ),
                keySection(
                    R.string.ext_sec_notif_expand,
                    NotificationExtraKeys.DEFAULT_EXPAND,
                    NotificationExtraKeys.DEFAULT_EXPAND_PACKAGES,
                    NotificationExtraKeys.AUTO_EXPAND,
                    NotificationExtraKeys.AUTO_EXPAND_IGNORE_FOCUS,
                ),
                keySection(
                    R.string.notification_section_ranking,
                    KEY_PINNED_NOTIFICATION_RULES,
                ),
                keySection(
                    R.string.notification_section_heads_up,
                    NotificationExtraKeys.HEADS_UP_AUTO_COLLAPSE,
                    NotificationExtraKeys.HEADS_UP_COLLAPSE_DELAY,
                ),
                keySection(
                    R.string.notification_section_permissions,
                    NotificationKeys.ALLOW_FLOAT,
                    NotificationKeys.ALLOW_EDIT,
                    NotificationKeys.IMPORTANCE,
                    SettingsExtraKeys.MORE_NOTIFICATION_PREFS,
                    NotificationExtraKeys.CHANNEL_MENU_REDIRECT,
                    NotificationExtraKeys.DISABLE_WHITELIST,
                ),
                keySection(
                    R.string.ext_sec_notif_remind,
                    NotificationExtraKeys.FREE_FORM_SLIDE,
                    NotificationExtraKeys.SCREEN_ON_SILENT,
                    NotificationExtraKeys.ZEN_SOUND_FIX,
                ),
                keySection(
                    R.string.section_notification_focus_barrage,
                    XmsfKeys.UNLOCK_FOCUS_AUTH_WHITELIST,
                    SuperIslandKeys.NOTIFICATION_WHITELIST,
                    SuperIslandKeys.MEDIA_WHITELIST,
                    SuperIslandKeys.HEADS_UP_BLEND,
                    KEY_BARRAGE,
                ),
            ),
            aliases = listOf(R.string.feature_lockscreen_title),
        ),
        CatalogPage(
            id = KEY_VOLUME_PANEL,
            titleRes = R.string.feature_volume_panel_title,
            parentId = KEY_SYSTEM_UI,
            sections = listOf(
                keySection(0, KEY_VOLUME_BAR_LAYOUT, sideVolumeArrow, KEY_APP_VOLUME),
            ),
        ),
        CatalogPage(
            id = KEY_AOD_DISPLAY,
            titleRes = R.string.feature_aod_display_title,
            sections = listOf(
                keySection(
                    R.string.aod_section_display,
                    KEY_AOD_FULL,
                    KEY_AOD_BATTERY,
                    KEY_AOD_BOTTOM_ICONS,
                    AodKeys.UNLOCK_AI_WALLPAPER,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_MULTITASK_HOME,
            titleRes = R.string.feature_system_home_title,
            sections = listOf(
                keySection(
                    0,
                    HomeExtraKeys.APPEARANCE,
                    HomeExtraKeys.ALLOW_ROTATION,
                    HomeKeys.SHOW_DRAWER_TITLES_IN_NO_WORD,
                ),
                keySection(0, KEY_HOME_LONG_PRESS),
                keySection(
                    R.string.home_section_behavior,
                    HomeKeys.HIDE_RECENTS_WORLD_CIRCULATE,
                    HomeKeys.HIDE_REPORT_TEXT,
                ),
                keySection(
                    R.string.home_section_tablet_dock,
                    HomeKeys.TABLET_DOCK_UNLOCK_APPS,
                    HomeKeys.TABLET_DOCK_UNLOCK_RECENTS,
                ),
            ),
            aliases = listOf(
                R.string.category_multitask_home,
                R.string.home_layout_page_title,
                R.string.home_drawer_page_title,
                R.string.home_recents_page_title,
            ),
        ),
        CatalogPage(
            id = KEY_HOME_LONG_PRESS,
            titleRes = R.string.home_section_long_press_menu,
            parentId = KEY_MULTITASK_HOME,
            sections = listOf(
                keySection(0, HomeKeys.LONG_PRESS_SHARE_APP, HomeKeys.SHORTCUT_MENU_SOFT_GLASS),
                keySection(
                    R.string.home_section_shortcut_hide,
                    HomeKeys.SHORTCUT_HIDE_APP_DETAILS,
                    HomeKeys.SHORTCUT_HIDE_UNINSTALL,
                    HomeKeys.SHORTCUT_HIDE_SMALL_WINDOW,
                    HomeKeys.SHORTCUT_HIDE_SPLIT_SCREEN,
                    HomeKeys.SHORTCUT_HIDE_ICON_SIZE,
                    HomeKeys.SHORTCUT_HIDE_EDIT,
                    HomeKeys.SHORTCUT_HIDE_DELETE,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_GLASS,
            titleRes = R.string.feature_glass,
            parentId = KEY_SYSTEM_UI,
            sections = listOf(
                keySection(
                    R.string.glass_section_global,
                    CcGlassKeys.MASTER,
                    CcGlassKeys.THEME_MATERIAL,
                ),
                keySection(
                    R.string.glass_section_cc,
                    CcGlassKeys.BRIGHTNESS,
                    CcGlassKeys.NETWORK,
                    CcGlassKeys.MEDIA,
                    CcGlassKeys.CC_VOLUME,
                ),
                keySection(0, CcGlassKeys.NOTIFICATION_MEDIA, CcGlassKeys.SIDE_VOLUME),
                keySection(
                    R.string.glass_section_device_connect,
                    CcGlassKeys.DEVICE_CENTER,
                    CcGlassKeys.DEVICE_CARD,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_APPEARANCE,
            titleRes = R.string.section_appearance_root,
            parentId = KEY_SYSTEM_UI,
            sections = listOf(
                keySection(0, KEY_WALLPAPER, KEY_CC_RADIUS),
                keySection(R.string.feature_power_menu, PowerMenuKeys.MULTI_FUNCTION),
            ),
        ),
        CatalogPage(
            id = KEY_STATUS_BAR,
            titleRes = R.string.sb_icon_title,
            kind = CatalogPageKind.NETWORK_ICONS,
            parentId = KEY_STATUS_BAR_ROOT,
            sections = listOf(keySection(0, StatusBarIconKeys.ENABLED)),
        ),
        CatalogPage(
            id = CATALOG_SB_ICON_DETAIL_ID,
            titleRes = R.string.sb_icon_detail,
            kind = CatalogPageKind.ICON_SETTINGS,
            parentId = KEY_STATUS_BAR,
            sections = listOf(
                keySection(R.string.sb_icon_wifi, StatusBarKeys.WIFI_ACTIVITY),
                keySection(
                    R.string.sb_icon_mobile,
                    StatusBarKeys.HIDE_TYPE,
                    StatusBarExtraKeys.MOBILE_ACTIVITY,
                    StatusBarKeys.DUAL_MODE,
                    StatusBarKeys.DUAL_SCALE,
                    StatusBarKeys.DUAL_LEFT_GAP,
                    StatusBarKeys.DUAL_RIGHT_GAP,
                    StatusBarExtraKeys.MOBILE_TYPE_TEXT_CUSTOM,
                ),
                keySection(
                    R.string.sb_icon_battery,
                    StatusBarExtraKeys.BATTERY_HIDE_ICON,
                    StatusBarExtraKeys.BATTERY_HIDE_DIGITAL,
                    StatusBarExtraKeys.BATTERY_HIDE_PERCENT_MARK,
                    StatusBarExtraKeys.BATTERY_HIDE_CHARGE,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_STATUS_BAR_CAPSULE,
            titleRes = R.string.capsule_title,
            kind = CatalogPageKind.CAPSULE,
            parentId = KEY_STATUS_BAR_ROOT,
            sections = listOf(
                keySection(R.string.capsule_section_general, CapsuleBarKeys.ENABLED),
                keySection(
                    R.string.capsule_section_appearance,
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
                ),
                keySection(
                    R.string.capsule_section_size_position,
                    CapsuleBarKeys.SCALE,
                    CapsuleBarKeys.CONTENT_SCALE_PCT,
                    CapsuleBarKeys.ICON_SCALE_PCT,
                    CapsuleBarKeys.FONT_WEIGHT,
                    CapsuleBarKeys.OFFSET_X,
                    CapsuleBarKeys.OFFSET_Y,
                    CapsuleBarKeys.INNER_GAP,
                    CapsuleBarKeys.LEFT_ICON_OFFSET,
                ),
                keySection(
                    R.string.capsule_section_ring,
                    CapsuleBarKeys.RING_CENTER_ITEM,
                    CapsuleBarKeys.RING_SHAPE_MODE,
                    CapsuleBarKeys.RING_CHARGE_LIGHTNING,
                    CapsuleBarKeys.RING_BOLT_POS,
                    CapsuleBarKeys.RING_OUTER_INFO,
                    CapsuleBarKeys.RING_OUTER_SIDE,
                ),
                keySection(
                    R.string.capsule_section_effects,
                    CapsuleBarKeys.ANTI_BURN_IN,
                    CapsuleBarKeys.CHARGING_WAVY_PROGRESS,
                    CapsuleBarKeys.DUAL_CELL_BATTERY,
                    CapsuleBarKeys.SHADE_GLIDE_ANIM,
                ),
                keySection(
                    R.string.capsule_section_colors,
                    CapsuleBarKeys.COLOR_MODE,
                    CapsuleBarKeys.CUSTOM_CHARGE_COLOR,
                    CapsuleBarKeys.CUSTOM_FAST_CHARGE_COLOR,
                    CapsuleBarKeys.CUSTOM_LOW_BATT_COLOR,
                    CapsuleBarKeys.LOW_BATT_THRESHOLD,
                    CapsuleBarKeys.CUSTOM_POWER_SAVE_COLOR,
                    CapsuleBarKeys.CUSTOM_VPN_COLOR,
                ),
                keySection(
                    R.string.capsule_section_scene,
                    CapsuleBarKeys.SHOW_LOCKSCREEN,
                    CapsuleBarKeys.SHOW_QS_HEADER,
                ),
                keySection(
                    R.string.capsule_section_gestures,
                    CapsuleBarKeys.TAP_ACTION,
                    CapsuleBarKeys.TAP_TILE_SPEC,
                    CapsuleBarKeys.DOUBLE_TAP_ACTION,
                    CapsuleBarKeys.DOUBLE_TAP_TILE_SPEC,
                    CapsuleBarKeys.LONG_PRESS_ACTION,
                    CapsuleBarKeys.LONG_PRESS_TILE_SPEC,
                ),
                keySection(
                    R.string.capsule_section_feedback,
                    CapsuleBarKeys.HAPTIC_ENABLED,
                    CapsuleBarKeys.TOAST_ENABLED,
                ),
            ),
        ),
        CatalogPage(
            id = ccBrightnessArrow,
            titleRes = R.string.appearance_cc_brightness,
            kind = CatalogPageKind.PERCENT_CC_BRIGHTNESS,
            parentId = KEY_CONTROL_CENTER,
            sections = listOf(
                percentDisplaySection(PercentLocation.CC_BRIGHTNESS),
                keySection(
                    R.string.cc_brightness_icon_section,
                    ControlCenterExtraKeys.BRIGHTNESS_ICON_AUTO_TOGGLE,
                ),
            ),
        ),
        CatalogPage(
            id = ccVolumeArrow,
            titleRes = R.string.appearance_cc_volume,
            kind = CatalogPageKind.PERCENT_CC_VOLUME,
            parentId = KEY_CONTROL_CENTER,
            sections = listOf(percentDisplaySection(PercentLocation.CC_VOLUME)),
        ),
        CatalogPage(
            id = KEY_CC_RADIUS,
            titleRes = R.string.cc_radius_title,
            parentId = KEY_APPEARANCE,
            sections = listOf(
                keySection(
                    R.string.corner_section_unified,
                    CcRadiusKeys.MASTER,
                    CcRadiusKeys.COMPONENT,
                    CcRadiusKeys.BACKGROUND,
                ),
                keySection(
                    R.string.corner_section_control_center,
                    CcRadiusKeys.valueKey(CcRadiusKeys.HORIZONTAL_TILE),
                    CcRadiusKeys.valueKey(CcRadiusKeys.SMALL_TILE),
                    CcRadiusKeys.valueKey(CcRadiusKeys.MEDIA),
                    CcRadiusKeys.valueKey(CcRadiusKeys.MEDIA_L2_BG),
                    CcRadiusKeys.valueKey(CcRadiusKeys.SLIDER_L1),
                    CcRadiusKeys.valueKey(CcRadiusKeys.BRIGHTNESS_L2),
                    CcRadiusKeys.valueKey(CcRadiusKeys.BRIGHTNESS_L2_BG),
                    CcRadiusKeys.valueKey(CcRadiusKeys.CC_VOLUME_L2),
                    CcRadiusKeys.valueKey(CcRadiusKeys.CC_VOLUME_L2_BG),
                    CcRadiusKeys.valueKey(CcRadiusKeys.DETAIL_BG),
                ),
                keySection(
                    R.string.corner_section_volume_panel,
                    CcRadiusKeys.valueKey(CcRadiusKeys.SIDE_VOLUME_L1),
                    CcRadiusKeys.valueKey(CcRadiusKeys.SIDE_VOLUME_L2),
                    CcRadiusKeys.valueKey(CcRadiusKeys.SIDE_VOLUME_L2_BG),
                    CcRadiusKeys.valueKey(CcRadiusKeys.RINGER),
                    CcRadiusKeys.valueKey(CcRadiusKeys.TIMER),
                    CcRadiusKeys.valueKey(CcRadiusKeys.APP_VOLUME_BAR),
                    CcRadiusKeys.valueKey(CcRadiusKeys.APP_VOLUME_PANEL),
                ),
                keySection(
                    R.string.corner_section_device_connect,
                    CcRadiusKeys.valueKey(CcRadiusKeys.DEVICE_CENTER),
                ),
            ),
        ),
        CatalogPage(
            id = sideVolumeArrow,
            titleRes = R.string.appearance_side_volume,
            kind = CatalogPageKind.PERCENT_SIDE_VOLUME,
            parentId = KEY_VOLUME_PANEL,
            sections = listOf(
                keySection(
                    R.string.percent_display_section,
                    PercentLocation.masterKey(PercentLocation.SIDE_VOLUME),
                    SIDE_INSIDE_KEY,
                    SIDE_LONGPRESS_KEY,
                ),
                keySection(
                    R.string.percent_style_section,
                    "${PercentLocation.SIDE_VOLUME}_font_size",
                    "${PercentLocation.SIDE_VOLUME}_font_weight",
                    "${PercentLocation.SIDE_VOLUME}_follow_icon",
                    PercentLocation.positionKey(PercentLocation.SIDE_VOLUME),
                ),
                keySection(R.string.side_volume_section_ringer, AppVolumeKeys.HIDE_RINGER),
                keySection(R.string.side_volume_section_dnd, AppVolumeKeys.HIDE_DND),
            ),
        ),
        CatalogPage(
            id = KEY_APP_VOLUME,
            titleRes = R.string.app_volume_section,
            parentId = KEY_VOLUME_PANEL,
            sections = listOf(
                keySection(
                    R.string.app_volume_group_entry,
                    AppVolumeKeys.ENTRY,
                    AppVolumeKeys.ENTRY_VISIBILITY,
                    AppVolumeKeys.HIDE_FLOAT,
                    AppVolumeKeys.AUTO_SHOW,
                ),
                keySection(
                    R.string.app_volume_group_panel,
                    AppVolumeKeys.HEIGHT_AUTO,
                    AppVolumeKeys.HEIGHT_PERCENT,
                    AppVolumeKeys.HIDE_PANEL_BG,
                ),
                keySection(
                    R.string.volume_bar_auto_balance_section,
                    VolumeBarKeys.AUTO_BALANCE_PORTRAIT,
                    VolumeBarKeys.AUTO_BALANCE_LANDSCAPE,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_VOLUME_BAR_LAYOUT,
            titleRes = R.string.volume_bar_layout_title,
            parentId = KEY_VOLUME_PANEL,
            sections = listOf(
                keySection(
                    R.string.volume_bar_panel_group_section,
                    VolumeBarKeys.PANEL_BG,
                    VolumeBarKeys.REMOVE_SHADOW,
                    VolumeBarKeys.PANEL_PAD_HORIZONTAL,
                    VolumeBarKeys.PANEL_PAD_VERTICAL,
                ),
                keySection(
                    R.string.volume_bar_size_group_section,
                    VolumeBarKeys.BAR_SIZE,
                    VolumeBarKeys.BAR_HEIGHT,
                    VolumeBarKeys.BAR_WIDTH,
                ),
                keySection(
                    R.string.volume_bar_button_group_section,
                    VolumeBarKeys.BUTTON_STYLE,
                    VolumeBarKeys.BUTTON_HEIGHT,
                    VolumeBarKeys.BUTTON_WIDTH,
                    VolumeBarKeys.BUTTON_RADIUS,
                ),
                keySection(
                    R.string.volume_bar_spacing_group_section,
                    VolumeBarKeys.SPACING,
                    VolumeBarKeys.COLUMN_SPACING,
                ),
                keySection(
                    R.string.volume_bar_position_section,
                    VolumeBarKeys.SIDE_POS,
                    VolumeBarKeys.SIDE_POS_PORTRAIT,
                    VolumeBarKeys.SIDE_POS_LANDSCAPE,
                    VolumeBarKeys.L2_POS,
                    VolumeBarKeys.L2_POS_PORTRAIT,
                    VolumeBarKeys.L2_POS_LANDSCAPE,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_BARRAGE,
            titleRes = R.string.extra_barrage_title,
            parentId = KEY_NOTIFICATION_CENTER,
            sections = listOf(specSection(0, AppExtrasSpecs.barrageSpecs())),
        ),
        CatalogPage(
            id = KEY_PINNED_NOTIFICATION_RULES,
            titleRes = R.string.ntf_ext_notif_pinned_apps,
            kind = CatalogPageKind.PINNED_NOTIFICATION_RULES,
            parentId = KEY_NOTIFICATION_CENTER,
            sections = listOf(
                keySection(
                    R.string.ntf_ext_pinned_list,
                    NotificationExtraKeys.PINNED_APPS_ENABLED,
                    NotificationExtraKeys.PINNED_APPS_RULES,
                ),
            ),
        )
    )
}
