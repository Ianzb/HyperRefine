package cn.ianzb.hyperrefine.ui.screen.features

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.aod.AodKeys
import cn.ianzb.hyperrefine.hook.assistant.AssistantWidgetKeys
import cn.ianzb.hyperrefine.hook.assistant.AssistantKeys
import cn.ianzb.hyperrefine.hook.browser.BrowserEnhancementKeys
import cn.ianzb.hyperrefine.hook.browser.BrowserKeys
import cn.ianzb.hyperrefine.hook.home.HomeKeys
import cn.ianzb.hyperrefine.hook.intentresolver.IntentResolverKeys
import cn.ianzb.hyperrefine.hook.systemui.DeviceCenterOneRowHook
import cn.ianzb.hyperrefine.hook.systemui.notification.NotificationExtraKeys
import cn.ianzb.hyperrefine.hook.connect.BluetoothHighestSampleRateHook
import cn.ianzb.hyperrefine.hook.connect.BluetoothAudioLoad
import cn.ianzb.hyperrefine.hook.connect.ConnectKeys
import cn.ianzb.hyperrefine.hook.connect.MirrorKeys
import cn.ianzb.hyperrefine.hook.device.DeviceType
import cn.ianzb.hyperrefine.hook.miuix.MiuixAppLoad
import cn.ianzb.hyperrefine.hook.miwallpaper.MiWallpaperKeys
import cn.ianzb.hyperrefine.hook.miuix.TopBarKeys
import cn.ianzb.hyperrefine.hook.misound.AppVolumeKeys
import cn.ianzb.hyperrefine.hook.passkey.PasskeyKeys
import cn.ianzb.hyperrefine.hook.phrase.PhraseLimitKeys
import cn.ianzb.hyperrefine.hook.phrase.PhraseReorderKeys
import cn.ianzb.hyperrefine.hook.systemserver.DarkModeScheduleKeys
import cn.ianzb.hyperrefine.hook.systemui.AodBatteryStyleHook
import cn.ianzb.hyperrefine.hook.systemui.AodBottomIconsHook
import cn.ianzb.hyperrefine.hook.systemui.AodFullScreenKeepHook
import cn.ianzb.hyperrefine.hook.systemui.CcTileTiltHook
import cn.ianzb.hyperrefine.hook.systemui.FiveGSwitchHook
import cn.ianzb.hyperrefine.hook.systemui.controlcenter.ControlCenterExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.glass.CcGlassKeys
import cn.ianzb.hyperrefine.hook.systemui.SplitScreenKeys
import cn.ianzb.hyperrefine.hook.systemui.wallpaper.WallpaperDimKeys
import cn.ianzb.hyperrefine.hook.sogou.SogouImeKeys
import cn.ianzb.hyperrefine.hook.voiceassist.ScreenRecognitionRadiusHook
import cn.ianzb.hyperrefine.hook.voiceassist.VoiceAssistScreenTranslationKeys
import cn.ianzb.hyperrefine.hook.voiceassist.VoiceAssistImeKeys
import cn.ianzb.hyperrefine.hook.voiceassist.VoiceAssistKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType

// 功能配置项统一声明：标题 / 默认值 / 目标包 / 状态声明由目录页面复用。
const val KEY_STATUS_BAR_ROOT = "feature_status_bar_root"
const val KEY_CONTROL_CENTER = "feature_control_center"
const val KEY_NOTIFICATION_CENTER = "feature_notification_center"
const val KEY_APPEARANCE = "feature_appearance"
const val KEY_DISPLAY_SCREEN = "feature_display_screen"
const val KEY_SYSTEM_UPDATER = "feature_system_updater"
const val KEY_BACKUP_POWER = "feature_backup_power"
const val KEY_GAME_PERFORMANCE = "feature_game_performance"
const val KEY_NETWORK_COMMUNICATION = "feature_network_communication"
const val KEY_SECURITY_PRIVACY = "feature_security_privacy"
const val KEY_VOLUME_SOUND = "feature_volume_sound"
const val KEY_MULTITASK_HOME = "feature_multitask_home"
internal const val KEY_HOME_LONG_PRESS = "feature_home_long_press"
const val KEY_SYSTEM_FRAMEWORK = "feature_system_framework"
const val KEY_SYSTEM_UI = "feature_system_ui_root"
const val KEY_VOLUME_PANEL = "feature_volume_panel"
const val KEY_APP_MANAGEMENT = "feature_app_management"
const val KEY_AOD_DISPLAY = "feature_aod_display"
const val KEY_CROSS_DEVICE = "feature_cross_device"
const val KEY_MIRROR = "feature_mirror"
const val KEY_CARLINK = "feature_carlink"
const val KEY_APP_FONT = "feature_app_font"
const val KEY_TOP_BAR_BLUR = "feature_top_bar_blur"
const val KEY_VOICE_TRIGGER = "feature_voice_trigger"
const val KEY_IME = "feature_ime"
const val KEY_KEYBOARD_ASSISTANT = "feature_keyboard_assistant"
const val KEY_WINDOW_MANAGER = "feature_window_manager"
const val KEY_GLASS = "feature_glass"
const val KEY_VOLUME_BAR_LAYOUT = "feature_volume_bar_layout"
const val KEY_DEVICE_CENTER = "feature_device_center"
const val KEY_APP_VOLUME = "feature_app_volume"
const val KEY_BARRAGE = "feature_barrage"
const val KEY_DEVICE_CENTER_HIDE_MORE = "device_center_hide_more"
const val KEY_DEVICE_CENTER_FAST_LOAD = "device_center_fast_load"
const val KEY_DEVICE_CENTER_LANDSCAPE_RIGHT = "device_center_landscape_right"
const val KEY_DEVICE_CENTER_SHRINK_HIT_AREA = "device_center_shrink_hit_area"
const val KEY_DEVICE_CENTER_CARD_GLASS = "device_center_card_glass"
const val KEY_DEVICE_CENTER_ONE_ROW = DeviceCenterOneRowHook.KEY
const val KEY_SHARE_TARGET_RULES = "feature_share_target_rules"
const val KEY_PINNED_NOTIFICATION_RULES = "feature_pinned_notification_rules"
const val KEY_SECURITY_CENTER = "feature_security_center"
const val KEY_DEVICE_CONNECT = "feature_device_connect"
const val KEY_PASSKEY = "feature_passkey"
const val KEY_BROWSER = "feature_browser"
const val KEY_AOD = "feature_aod"
const val KEY_WALLPAPER = "feature_wallpaper"
const val KEY_DARK_MODE_SCHEDULE = DarkModeScheduleKeys.IMMEDIATE
const val KEY_FIVE_G = FiveGSwitchHook.KEY
const val KEY_AOD_BATTERY = AodBatteryStyleHook.KEY
const val KEY_AOD_FULL = AodFullScreenKeepHook.KEY
const val KEY_AOD_BOTTOM_ICONS = AodBottomIconsHook.KEY
const val KEY_WALLPAPER_DIM = WallpaperDimKeys.ENABLED
const val KEY_WALLPAPER_DIM_AMOUNT = WallpaperDimKeys.AMOUNT
const val KEY_WALLPAPER_DIM_LOCK_AMOUNT = WallpaperDimKeys.LOCK_AMOUNT
const val KEY_WALLPAPER_DIM_GLASS = WallpaperDimKeys.GLASS_ENABLED
const val KEY_CLIPBOARD_SYNC_BOOST = ConnectKeys.CLIPBOARD_SYNC_BOOST
const val KEY_SR_ANIMATION_RADIUS = ScreenRecognitionRadiusHook.KEY
const val KEY_LONG_PRESS_HOME_INTENT_BALL = VoiceAssistKeys.LONG_PRESS_HOME_INTENT_BALL
const val KEY_DOUBLE_CLICK_CHAT_FULL_EFFECT = VoiceAssistKeys.DOUBLE_CLICK_CHAT_FULL_EFFECT
const val KEY_VOICE_ASSIST_IME_GLOBAL_MATERIAL = VoiceAssistImeKeys.GLOBAL_MATERIAL
const val KEY_VOICE_ASSIST_IME_MATERIAL_OPACITY = VoiceAssistImeKeys.MATERIAL_OPACITY
const val KEY_SOGOU_IME_GLASS = SogouImeKeys.GLASS
const val KEY_SOGOU_IME_BLUR_RADIUS = SogouImeKeys.BLUR_RADIUS
const val KEY_SOGOU_IME_CORNER_RADIUS = SogouImeKeys.CORNER_RADIUS
const val KEY_SOGOU_IME_PHRASE_POPUP_OFFSET = SogouImeKeys.PHRASE_POPUP_OFFSET_FIX
const val KEY_PHRASE_REORDER = PhraseReorderKeys.ENABLED
const val KEY_PHRASE_UNLOCK_LIMIT = PhraseLimitKeys.UNLOCK_LIMIT
const val KEY_VOICE_ASSIST = "feature_voice_assist"
const val KEY_VOICE_ASSIST_PAGE = "app.voiceassist"
const val KEY_ASSISTANT = "feature_assistant"
const val KEY_CC_RADIUS = "feature_cc_radius"
const val KEY_PACKAGE_INSTALLER = "feature_packageinstaller"
const val KEY_PACKAGE_SERVICE = "feature_package_service"
const val KEY_TOOLBOX_SIDEBAR_GLASS = "security_center_toolbox_sidebar_glass"
const val KEY_FAST_CHARGE_ENTER = "security_center_fast_charge_enter_notify"
const val KEY_FAST_CHARGE_EXIT = "security_center_fast_charge_exit_notify"
const val SIDE_INSIDE_KEY = "side_volume_inside"
const val SIDE_LONGPRESS_KEY = AppVolumeKeys.SIDE_LONGPRESS

/** 位置标识：与配置键前缀一致。 */
object PercentLocation {
    const val CC_VOLUME = "cc_volume"
    const val CC_BRIGHTNESS = "cc_brightness"
    const val SIDE_VOLUME = "side_volume"

    fun all(): List<String> = listOf(CC_VOLUME, CC_BRIGHTNESS, SIDE_VOLUME)

    fun masterKey(location: String): String = "${location}_percent"

    fun positionKey(location: String): String = "${location}_position"

    fun entryKey(location: String): String = "appearance_$location"
}

internal fun specByKey(specs: List<OptionSpec>, key: String): OptionSpec =
    specs.first { it.key == key }

internal val glassScenes = linkedMapOf(
    CcGlassKeys.BRIGHTNESS to R.string.cc_glass_brightness,
    CcGlassKeys.NETWORK to R.string.cc_glass_network,
    CcGlassKeys.MEDIA to R.string.cc_glass_media,
    CcGlassKeys.NOTIFICATION_MEDIA to R.string.cc_glass_notification_media,
    CcGlassKeys.CC_VOLUME to R.string.cc_glass_cc_volume,
    CcGlassKeys.SIDE_VOLUME to R.string.cc_glass_side_volume,
    CcGlassKeys.DEVICE_CENTER to R.string.cc_glass_device_center,
    CcGlassKeys.DEVICE_CARD to R.string.cc_glass_device_card,
)

private fun assistantFeatureSpecs(): List<OptionSpec> = listOf(
    OptionSpec(
        key = KEY_ASSISTANT,
        type = OptionType.ARROW,
        titleRes = R.string.feature_assistant,
        experimental = true,
    ),
    OptionSpec(
        key = AssistantKeys.OPEN_ANIM, type = OptionType.SWITCH,
        titleRes = R.string.assistant_open_anim,
        summaryRes = R.string.assistant_open_anim_summary,
        defaultBoolean = false,
        targetPackages = listOf(AssistantKeys.TARGET_PACKAGE, AssistantKeys.TARGET_SYSTEM, AssistantKeys.TARGET_SYSTEMUI),
        showStatus = true,
    ),
    OptionSpec(
        key = AssistantKeys.RETURN_FLIGHT, type = OptionType.SWITCH,
        titleRes = R.string.assistant_return_flight,
        summaryRes = R.string.assistant_return_flight_summary,
        defaultBoolean = false,
        targetPackages = listOf(AssistantKeys.TARGET_PACKAGE, AssistantKeys.TARGET_SYSTEM, AssistantKeys.TARGET_SYSTEMUI),
        dependsOn = AssistantKeys.OPEN_ANIM, showStatus = true,
    ),
    OptionSpec(
        key = AssistantKeys.TRAVEL_GLASS, type = OptionType.SWITCH,
        titleRes = R.string.assistant_travel_glass,
        summaryRes = R.string.assistant_travel_glass_summary,
        defaultBoolean = false, targetPackages = listOf(AssistantKeys.TARGET_PACKAGE), showStatus = true,
    ),
    OptionSpec(
        key = AssistantWidgetKeys.UNLOCK_WIDGET_LIMIT, type = OptionType.SWITCH,
        titleRes = R.string.assistant_unlock_widget_limit,
        summaryRes = R.string.assistant_unlock_widget_limit_summary,
        defaultBoolean = false, targetPackages = listOf(AssistantWidgetKeys.TARGET_PACKAGE), showStatus = true,
    ),
)

/** 按键取功能配置项（供各功能子页复用同一份声明）。 */
fun featureSpec(key: String): OptionSpec =
    featureSpecs().first { it.key == key }

/** 功能页的全部配置项（App 启动时注册，供全局搜索与作用域申请使用）。 */
internal fun featureSpecs(): List<OptionSpec> = declarations

// Only the static declarations are shared. Availability and option values remain live.
private val declarations by lazy { java.util.Collections.unmodifiableList(buildFeatureSpecs()) }

private fun hiddenShortcut(key: String, title: Int, alsoWidgets: Boolean = false) = OptionSpec(
    key = key,
    type = OptionType.SWITCH,
    titleRes = title,
    summaryRes = if (alsoWidgets) R.string.home_shortcut_also_widgets else 0,
    defaultBoolean = false,
    targetPackages = listOf(HomeKeys.TARGET_PACKAGE),
    showStatus = true,
)

private fun buildFeatureSpecs(): List<OptionSpec> {
    val systemUi = listOf("com.android.systemui")
    val securityCenter = listOf("com.miui.securitycenter")
    // 设备互联三项目标包：任一功能开启都同时申请 MiLink 与小米互联，避免 mirror 未授权导致流转/竖屏失效。
    val connect = listOf("com.milink.service", "com.xiaomi.mirror")
    // 妙享桌面增强只作用于小米互联。
    val mirror = listOf("com.xiaomi.mirror")
    // 顶栏渐变作用于设置 / 短信 / 联系人等 MIUIX 应用。
    val miuixApps = MiuixAppLoad.MIUIX_PACKAGES
    // 密码：设置 / 安全中心 / 扫描器（system_server 部分随设备重启生效，不在此申请）。
    val passkeyTargets = listOf(
        PasskeyKeys.TARGET_SETTINGS,
        PasskeyKeys.TARGET_SECURITY_CENTER,
        PasskeyKeys.TARGET_SCANNER,
    )
    // 浏览器：小米互传 / AI 引擎 / 超级小爱 / 设置 / 应用商店 / 内容捕手 / AI 视觉助手。
    val browserTargets = listOf(
        BrowserKeys.PKG_MISHARE,
        BrowserKeys.PKG_AI_ENGINE,
        BrowserKeys.PKG_VOICE_ASSIST,
        BrowserKeys.PKG_SETTINGS,
        BrowserKeys.PKG_MARKET,
        BrowserKeys.PKG_CONTENT_CATCHER,
        BrowserKeys.PKG_AI_VISION,
    )
    val specs = mutableListOf(
        OptionSpec(
            key = KEY_STATUS_BAR_ROOT,
            type = OptionType.ARROW,
            titleRes = R.string.section_status_bar,
        ),
        OptionSpec(
            key = KEY_CONTROL_CENTER,
            type = OptionType.ARROW,
            titleRes = R.string.feature_control_center,
        ),
        OptionSpec(
            key = KEY_NOTIFICATION_CENTER,
            type = OptionType.ARROW,
            titleRes = R.string.notification_center_title,
        ),
        OptionSpec(
            key = KEY_VOLUME_SOUND,
            type = OptionType.ARROW,
            titleRes = R.string.feature_volume_audio_title,
        ),
        OptionSpec(
            key = KEY_MULTITASK_HOME,
            type = OptionType.ARROW,
            titleRes = R.string.feature_system_home_title,
        ),
        OptionSpec(
            key = KEY_APPEARANCE,
            type = OptionType.ARROW,
            titleRes = R.string.section_appearance_root,
        ),
        OptionSpec(
            key = KEY_DISPLAY_SCREEN,
            type = OptionType.ARROW,
            titleRes = R.string.display_screen_title,
        ),
        OptionSpec(
            key = KEY_SYSTEM_UPDATER,
            type = OptionType.ARROW,
            titleRes = R.string.section_system_updater,
        ),
        OptionSpec(
            key = KEY_BACKUP_POWER,
            type = OptionType.ARROW,
            titleRes = R.string.feature_battery_performance_title,
        ),
        OptionSpec(
            key = KEY_GAME_PERFORMANCE,
            type = OptionType.ARROW,
            titleRes = R.string.section_joyose,
        ),
        OptionSpec(
            key = KEY_NETWORK_COMMUNICATION,
            type = OptionType.ARROW,
            titleRes = R.string.feature_network_connection_title,
        ),
        OptionSpec(
            key = KEY_DEVICE_CONNECT,
            type = OptionType.ARROW,
            titleRes = R.string.device_connect,
        ),
        OptionSpec(
            key = KEY_SECURITY_PRIVACY,
            type = OptionType.ARROW,
            titleRes = R.string.feature_permission_privacy_title,
        ),
        OptionSpec(
            key = KEY_KEYBOARD_ASSISTANT,
            type = OptionType.ARROW,
            titleRes = R.string.keyboard_assistant_title,
        ),
        OptionSpec(
            key = KEY_VOLUME_PANEL,
            type = OptionType.ARROW,
            titleRes = R.string.feature_volume_panel_title,
        ),
        OptionSpec(
            key = KEY_APP_MANAGEMENT,
            type = OptionType.ARROW,
            titleRes = R.string.feature_app_management_title,
        ),
        OptionSpec(
            key = KEY_CROSS_DEVICE,
            type = OptionType.ARROW,
            titleRes = R.string.section_connect_features,
        ),
        OptionSpec(
            key = KEY_MIRROR,
            type = OptionType.ARROW,
            titleRes = R.string.mirror_page_title,
        ),
        OptionSpec(
            key = KEY_CARLINK,
            type = OptionType.ARROW,
            titleRes = R.string.section_carlink,
        ),
        OptionSpec(
            key = KEY_BARRAGE,
            type = OptionType.ARROW,
            titleRes = R.string.extra_barrage_title,
        ),
        OptionSpec(
            key = KEY_SHARE_TARGET_RULES,
            type = OptionType.ARROW,
            titleRes = R.string.share_target_rerank_rules,
            summaryRes = R.string.share_target_rerank_rules_summary,
            dependsOn = IntentResolverKeys.RERANK_TARGETS,
            dependsOnValues = setOf(
                IntentResolverKeys.RERANK_SIMPLE,
                IntentResolverKeys.RERANK_ENHANCED,
            ),
        ),
        OptionSpec(
            key = KEY_PINNED_NOTIFICATION_RULES,
            type = OptionType.ARROW,
            titleRes = R.string.ntf_ext_notif_pinned_apps,
            summaryRes = R.string.ntf_ext_notif_pinned_apps_summary,
        ),
        OptionSpec(
            key = KEY_VOICE_ASSIST_PAGE,
            type = OptionType.ARROW,
            titleRes = R.string.app_voice_assist_title,
        ),
        OptionSpec(
            key = HomeKeys.HIDE_RECENTS_WORLD_CIRCULATE,
            type = OptionType.SWITCH,
            titleRes = R.string.home_hide_recents_world_circulate,
            summaryRes = R.string.home_hide_recents_world_circulate_summary,
            defaultBoolean = false,
            targetPackages = listOf(HomeKeys.TARGET_PACKAGE),
            showStatus = true,
        ),
        OptionSpec(
            key = HomeKeys.SHOW_DRAWER_TITLES_IN_NO_WORD,
            type = OptionType.SWITCH,
            titleRes = R.string.home_show_drawer_titles_in_no_word,
            summaryRes = R.string.home_show_drawer_titles_in_no_word_summary,
            defaultBoolean = false,
            targetPackages = listOf(HomeKeys.TARGET_PACKAGE),
            showStatus = true,
        ),
        OptionSpec(
            key = HomeKeys.HIDE_REPORT_TEXT,
            type = OptionType.SWITCH,
            titleRes = R.string.hme_ext_hide_report,
            summaryRes = R.string.hme_ext_hide_report_summary,
            defaultBoolean = false,
            targetPackages = listOf(HomeKeys.TARGET_PACKAGE),
            showStatus = true,
        ),
        OptionSpec(
            key = HomeKeys.LONG_PRESS_SHARE_APP,
            type = OptionType.SWITCH,
            titleRes = R.string.home_long_press_share_app,
            summaryRes = R.string.home_long_press_share_app_summary,
            defaultBoolean = false,
            targetPackages = listOf(HomeKeys.TARGET_PACKAGE),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_HOME_LONG_PRESS,
            type = OptionType.ARROW,
            titleRes = R.string.home_section_long_press_menu,
            summaryRes = R.string.home_long_press_entry_summary,
        ),
        hiddenShortcut(HomeKeys.SHORTCUT_HIDE_APP_DETAILS, R.string.home_shortcut_hide_app_details),
        hiddenShortcut(HomeKeys.SHORTCUT_HIDE_UNINSTALL, R.string.home_shortcut_hide_uninstall),
        hiddenShortcut(HomeKeys.SHORTCUT_HIDE_SMALL_WINDOW, R.string.home_shortcut_hide_small_window),
        hiddenShortcut(HomeKeys.SHORTCUT_HIDE_SPLIT_SCREEN, R.string.home_shortcut_hide_split_screen),
        hiddenShortcut(HomeKeys.SHORTCUT_HIDE_ICON_SIZE, R.string.home_shortcut_hide_icon_size),
        hiddenShortcut(HomeKeys.SHORTCUT_HIDE_EDIT, R.string.home_shortcut_hide_edit, alsoWidgets = true),
        hiddenShortcut(HomeKeys.SHORTCUT_HIDE_DELETE, R.string.home_shortcut_hide_delete, alsoWidgets = true),
        OptionSpec(
            key = HomeKeys.SHORTCUT_MENU_SOFT_GLASS,
            type = OptionType.SWITCH,
            titleRes = R.string.home_shortcut_menu_soft_glass,
            summaryRes = R.string.home_shortcut_menu_soft_glass_summary,
            defaultBoolean = false,
            targetPackages = listOf(HomeKeys.TARGET_PACKAGE),
            showStatus = true,
        ),
        OptionSpec(
            key = HomeKeys.TABLET_DOCK_UNLOCK_APPS,
            type = OptionType.SWITCH,
            titleRes = R.string.home_tablet_dock_unlock_apps,
            summaryRes = R.string.home_tablet_dock_unlock_apps_summary,
            defaultBoolean = false,
            targetPackages = listOf(HomeKeys.TARGET_PACKAGE),
            deviceScope = setOf(DeviceType.PAD),
            showStatus = true,
        ),
        OptionSpec(
            key = HomeKeys.TABLET_DOCK_UNLOCK_RECENTS,
            type = OptionType.SWITCH,
            titleRes = R.string.home_tablet_dock_unlock_recents,
            summaryRes = R.string.home_tablet_dock_unlock_recents_summary,
            defaultBoolean = false,
            targetPackages = listOf(HomeKeys.TARGET_PACKAGE),
            deviceScope = setOf(DeviceType.PAD),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_APP_FONT,
            type = OptionType.ARROW,
            titleRes = R.string.feature_app_font,
        ),
        OptionSpec(
            key = KEY_TOP_BAR_BLUR,
            type = OptionType.ARROW,
            titleRes = R.string.feature_top_bar_blur_short,
        ),
        OptionSpec(
            key = KEY_VOICE_TRIGGER,
            type = OptionType.ARROW,
            titleRes = R.string.extra_voicetrigger_title,
        ),
        OptionSpec(
            key = KEY_IME,
            type = OptionType.ARROW,
            titleRes = R.string.ime_title,
        ),
        OptionSpec(
            key = KEY_WINDOW_MANAGER,
            type = OptionType.ARROW,
            titleRes = R.string.feature_window_multitask_title,
        ),
        OptionSpec(
            key = KEY_GLASS,
            type = OptionType.ARROW,
            titleRes = R.string.feature_glass,
        ),
        OptionSpec(
            key = KEY_VOLUME_BAR_LAYOUT,
            type = OptionType.ARROW,
            titleRes = R.string.volume_bar_layout_title,
        ),
        OptionSpec(
            key = KEY_DEVICE_CENTER,
            type = OptionType.ARROW,
            titleRes = R.string.section_device_center,
        ),
        OptionSpec(
            key = KEY_APP_VOLUME,
            type = OptionType.ARROW,
            titleRes = R.string.app_volume_section,
        ),
        OptionSpec(
            key = SplitScreenKeys.UNLOCK_DIRECTION,
            type = OptionType.SWITCH,
            titleRes = R.string.sosc_unlock_split_direction,
            summaryRes = R.string.sosc_unlock_split_direction_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            showStatus = true,
        ),
        OptionSpec(
            key = SplitScreenKeys.MULTIPLE_SPLIT_CUSTOM,
            type = OptionType.SWITCH,
            titleRes = R.string.multiple_split_stages_custom,
            summaryRes = R.string.multiple_split_stages_custom_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            showStatus = true,
        ),
        OptionSpec(
            key = SplitScreenKeys.MULTIPLE_SPLIT_MAX_STAGES,
            type = OptionType.SLIDER,
            titleRes = R.string.multiple_split_max_stages,
            sliderValueLabelRes = R.string.multiple_split_max_stages,
            defaultFloat = SplitScreenKeys.DEFAULT_STAGES.toFloat(),
            sliderMin = SplitScreenKeys.MIN_STAGES.toFloat(),
            sliderMax = SplitScreenKeys.MAX_STAGES.toFloat(),
            sliderStep = 1f,
            sliderDecimals = 0,
            targetPackages = systemUi,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            dependsOn = SplitScreenKeys.MULTIPLE_SPLIT_CUSTOM,
        ),
        OptionSpec(
            key = SplitScreenKeys.MULTIPLE_SPLIT_FREE_RATIO,
            type = OptionType.SWITCH,
            titleRes = R.string.multiple_split_free_ratio,
            summaryRes = R.string.multiple_split_free_ratio_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            showStatus = true,
        ),
        OptionSpec(
            key = SplitScreenKeys.SINGLE_SPLIT_FREE_RATIO,
            type = OptionType.SWITCH,
            titleRes = R.string.sosc_single_split_free_ratio,
            summaryRes = R.string.sosc_single_split_free_ratio_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            showStatus = true,
        ),
        OptionSpec(
            key = SplitScreenKeys.SPLIT_FREE_RATIO_GLOBAL,
            type = OptionType.SWITCH,
            titleRes = R.string.sosc_split_free_ratio_global,
            summaryRes = R.string.sosc_split_free_ratio_global_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            showStatus = true,
        ),
        OptionSpec(
            key = SplitScreenKeys.SPLIT_RATIO_MEMORY,
            type = OptionType.SWITCH,
            titleRes = R.string.sosc_split_ratio_memory,
            summaryRes = R.string.sosc_split_ratio_memory_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            showStatus = true,
        ),
        OptionSpec(
            key = SplitScreenKeys.SPLIT_PEEK_TRANSITION,
            type = OptionType.SWITCH,
            titleRes = R.string.sosc_split_peek_transition,
            summaryRes = R.string.sosc_split_peek_transition_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            showStatus = true,
        ),
        OptionSpec(
            key = SplitScreenKeys.CAPTION_BOTH_DIRECTIONS,
            type = OptionType.SWITCH,
            titleRes = R.string.mulwin_caption_both_directions,
            summaryRes = R.string.mulwin_caption_both_directions_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            dependsOn = SplitScreenKeys.UNLOCK_DIRECTION,
            showStatus = true,
        ),
        OptionSpec(
            key = SplitScreenKeys.DISABLE_CORNER_FREEFORM,
            type = OptionType.SWITCH,
            titleRes = R.string.sosc_disable_corner_freeform,
            summaryRes = R.string.sosc_disable_corner_freeform_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            showStatus = true,
        ),
        OptionSpec(
            key = SplitScreenKeys.FREEFORM_FREE_RATIO,
            type = OptionType.SWITCH,
            titleRes = R.string.freeform_free_ratio,
            summaryRes = R.string.freeform_free_ratio_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_DEVICE_CENTER_HIDE_MORE,
            type = OptionType.SWITCH,
            titleRes = R.string.device_center_hide_more,
            summaryRes = R.string.device_center_hide_more_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_DEVICE_CENTER_FAST_LOAD,
            type = OptionType.SWITCH,
            titleRes = R.string.device_center_fast_load,
            summaryRes = R.string.device_center_fast_load_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_DEVICE_CENTER_LANDSCAPE_RIGHT,
            type = OptionType.SWITCH,
            titleRes = R.string.device_center_landscape_right,
            summaryRes = R.string.device_center_landscape_right_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            deviceScope = setOf(DeviceType.PHONE),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_DEVICE_CENTER_SHRINK_HIT_AREA,
            type = OptionType.SWITCH,
            titleRes = R.string.device_center_shrink_hit_area,
            summaryRes = R.string.device_center_shrink_hit_area_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_DEVICE_CENTER_ONE_ROW,
            type = OptionType.SWITCH,
            titleRes = R.string.device_center_one_row,
            summaryRes = R.string.device_center_one_row_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_DEVICE_CENTER_CARD_GLASS,
            type = OptionType.SWITCH,
            titleRes = R.string.device_center_card_glass,
            summaryRes = R.string.device_center_card_glass_summary,
            defaultBoolean = false,
            targetPackages = listOf("com.milink.service"),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_WALLPAPER,
            type = OptionType.ARROW,
            titleRes = R.string.wallpaper_page_title,
        ),
        OptionSpec(
            key = KEY_WALLPAPER_DIM,
            type = OptionType.SWITCH,
            titleRes = R.string.wallpaper_dark_dim,
            summaryRes = R.string.wallpaper_dark_dim_summary,
            defaultBoolean = false,
            targetPackages = listOf("com.android.systemui", "system"),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_WALLPAPER_DIM_AMOUNT,
            type = OptionType.SLIDER,
            titleRes = R.string.wallpaper_dark_dim_amount,
            sliderValueLabelRes = R.string.wallpaper_dark_dim_amount,
            defaultFloat = WallpaperDimKeys.DEFAULT_AMOUNT,
            sliderMin = 0f,
            sliderMax = 100f,
            sliderStep = 1f,
            sliderDecimals = 0,
            targetPackages = listOf("com.android.systemui", "system"),
            dependsOn = KEY_WALLPAPER_DIM,
        ),
        OptionSpec(
            key = KEY_WALLPAPER_DIM_LOCK_AMOUNT,
            type = OptionType.SLIDER,
            titleRes = R.string.wallpaper_dark_dim_lock_amount,
            sliderValueLabelRes = R.string.wallpaper_dark_dim_lock_amount,
            defaultFloat = WallpaperDimKeys.DEFAULT_AMOUNT,
            sliderMin = 0f,
            sliderMax = 100f,
            sliderStep = 1f,
            sliderDecimals = 0,
            targetPackages = listOf("com.android.systemui", "system"),
            dependsOn = KEY_WALLPAPER_DIM,
        ),
        OptionSpec(
            key = KEY_WALLPAPER_DIM_GLASS,
            type = OptionType.SWITCH,
            titleRes = R.string.wallpaper_dark_dim_glass,
            summaryRes = R.string.wallpaper_dark_dim_glass_summary,
            defaultBoolean = false,
            targetPackages = listOf("com.android.systemui", "system"),
            dependsOn = KEY_WALLPAPER_DIM,
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_DARK_MODE_SCHEDULE,
            type = OptionType.SWITCH,
            titleRes = R.string.dark_mode_schedule_immediate,
            summaryRes = R.string.dark_mode_schedule_immediate_summary,
            defaultBoolean = false,
            targetPackages = listOf(DarkModeScheduleKeys.TARGET),
            showStatus = true,
        ),
        OptionSpec(
            key = BluetoothHighestSampleRateHook.KEY,
            type = OptionType.SWITCH,
            titleRes = R.string.bluetooth_highest_sample_rate,
            summaryRes = R.string.bluetooth_highest_sample_rate_summary,
            targetPackages = listOf(BluetoothAudioLoad.TARGET),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_FIVE_G,
            type = OptionType.SWITCH,
            titleRes = R.string.five_g_switch,
            summaryRes = R.string.five_g_switch_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_AOD_BATTERY,
            type = OptionType.SWITCH,
            titleRes = R.string.aod_battery_style_keep,
            summaryRes = R.string.aod_battery_style_keep_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_AOD_FULL,
            type = OptionType.SWITCH,
            titleRes = R.string.aod_full_screen_keep,
            summaryRes = R.string.aod_full_screen_keep_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_AOD_BOTTOM_ICONS,
            type = OptionType.SWITCH,
            titleRes = R.string.aod_keep_bottom_icons,
            summaryRes = R.string.aod_keep_bottom_icons_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_CLIPBOARD_SYNC_BOOST,
            type = OptionType.SWITCH,
            titleRes = R.string.connect_clipboard_sync_boost,
            summaryRes = R.string.connect_clipboard_sync_boost_summary,
            defaultBoolean = false,
            targetPackages = listOf("com.milink.service"),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_SR_ANIMATION_RADIUS,
            type = OptionType.SWITCH,
            titleRes = R.string.sr_animation_radius,
            summaryRes = R.string.sr_animation_radius_summary,
            defaultBoolean = false,
            targetPackages = listOf("com.miui.voiceassist"),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_LONG_PRESS_HOME_INTENT_BALL,
            type = OptionType.SWITCH,
            titleRes = R.string.voice_assist_long_press_intent_ball,
            summaryRes = R.string.voice_assist_long_press_intent_ball_summary,
            defaultBoolean = false,
            targetPackages = listOf("com.miui.voiceassist", "com.android.systemui"),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_DOUBLE_CLICK_CHAT_FULL_EFFECT,
            type = OptionType.SWITCH,
            titleRes = R.string.voice_assist_double_click_chat_full_effect,
            summaryRes = R.string.voice_assist_double_click_chat_full_effect_summary,
            defaultBoolean = true,
            targetPackages = listOf("com.miui.voiceassist"),
            showStatus = true,
        ),
        OptionSpec(
            key = VoiceAssistKeys.BROWSER_SEARCH,
            type = OptionType.SWITCH,
            titleRes = R.string.voice_assist_browser_search,
            summaryRes = R.string.voice_assist_browser_search_summary,
            defaultBoolean = false,
            targetPackages = listOf("com.miui.voiceassist"),
            showStatus = true,
        ),
        browserSearchEngineOption(
            key = VoiceAssistKeys.BROWSER_SEARCH_ENGINE,
            targetPackages = listOf("com.miui.voiceassist"),
            dependsOn = VoiceAssistKeys.BROWSER_SEARCH,
        ),
        browserSearchCustomUrlOption(
            key = VoiceAssistKeys.BROWSER_SEARCH_CUSTOM_URL,
            targetPackages = listOf("com.miui.voiceassist"),
            dependsOn = VoiceAssistKeys.BROWSER_SEARCH_ENGINE,
        ),
        OptionSpec(
            key = VoiceAssistKeys.AIVS_REDIRECT,
            type = OptionType.SWITCH,
            titleRes = R.string.voice_assist_aivs_redirect,
            summaryRes = R.string.voice_assist_aivs_redirect_summary,
            defaultBoolean = false,
            targetPackages = listOf("com.miui.voiceassist", "com.xiaomi.finddevice"),
            showStatus = true,
        ),
        OptionSpec(
            key = VoiceAssistScreenTranslationKeys.REMOVE_SCREEN_TRANSLATION_AI_MARK,
            type = OptionType.SWITCH,
            titleRes = R.string.voice_assist_remove_ai_mark,
            summaryRes = R.string.voice_assist_remove_ai_mark_summary,
            defaultBoolean = false,
            targetPackages = listOf(VoiceAssistScreenTranslationKeys.TARGET_PACKAGE),
            showStatus = true,
        ),
        OptionSpec(
            key = VoiceAssistScreenTranslationKeys.UNLOCK_SCREEN_TRANSLATION_BLACKLIST,
            type = OptionType.SWITCH,
            titleRes = R.string.voice_assist_unlock_blacklist,
            summaryRes = R.string.voice_assist_unlock_blacklist_summary,
            defaultBoolean = false,
            targetPackages = listOf(VoiceAssistScreenTranslationKeys.TARGET_PACKAGE),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_VOICE_ASSIST_IME_GLOBAL_MATERIAL,
            type = OptionType.SWITCH,
            titleRes = R.string.voice_assist_ime_global_material,
            summaryRes = R.string.voice_assist_ime_global_material_summary,
            defaultBoolean = false,
            targetPackages = listOf(VoiceAssistImeKeys.PKG_VOICE_ASSIST_IME),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_VOICE_ASSIST_IME_MATERIAL_OPACITY,
            type = OptionType.SLIDER,
            titleRes = R.string.voice_assist_ime_material_opacity,
            summaryRes = R.string.voice_assist_ime_material_opacity_summary,
            sliderValueLabelRes = R.string.voice_assist_ime_material_opacity,
            defaultFloat = VoiceAssistImeKeys.DEFAULT_MATERIAL_OPACITY,
            sliderMin = 0f,
            sliderMax = 100f,
            sliderStep = 5f,
            sliderDecimals = 0,
            targetPackages = listOf(VoiceAssistImeKeys.PKG_VOICE_ASSIST_IME),
            dependsOn = KEY_VOICE_ASSIST_IME_GLOBAL_MATERIAL,
        ),
        OptionSpec(
            key = KEY_SOGOU_IME_GLASS,
            type = OptionType.SWITCH,
            titleRes = R.string.sogou_ime_glass,
            summaryRes = R.string.sogou_ime_glass_summary,
            defaultBoolean = false,
            targetPackages = listOf(SogouImeKeys.PKG_SOGOU_IME),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_SOGOU_IME_BLUR_RADIUS,
            type = OptionType.SLIDER,
            titleRes = R.string.sogou_ime_blur_radius,
            summaryRes = R.string.sogou_ime_blur_radius_summary,
            sliderValueLabelRes = R.string.sogou_ime_blur_radius,
            defaultFloat = SogouImeKeys.DEFAULT_BLUR_RADIUS,
            sliderMin = 0f,
            sliderMax = 60f,
            sliderStep = 1f,
            sliderDecimals = 0,
            targetPackages = listOf(SogouImeKeys.PKG_SOGOU_IME),
            dependsOn = KEY_SOGOU_IME_GLASS,
        ),
        OptionSpec(
            key = KEY_SOGOU_IME_CORNER_RADIUS,
            type = OptionType.SLIDER,
            titleRes = R.string.sogou_ime_corner_radius,
            summaryRes = R.string.sogou_ime_corner_radius_summary,
            sliderValueLabelRes = R.string.sogou_ime_corner_radius,
            defaultFloat = SogouImeKeys.DEFAULT_CORNER_RADIUS,
            sliderMin = 0f,
            sliderMax = 48f,
            sliderStep = 1f,
            sliderDecimals = 0,
            targetPackages = listOf(SogouImeKeys.PKG_SOGOU_IME),
            dependsOn = KEY_SOGOU_IME_GLASS,
        ),
        OptionSpec(
            key = KEY_SOGOU_IME_PHRASE_POPUP_OFFSET,
            type = OptionType.SWITCH,
            titleRes = R.string.sogou_ime_phrase_popup_offset,
            summaryRes = R.string.sogou_ime_phrase_popup_offset_summary,
            defaultBoolean = false,
            targetPackages = listOf(SogouImeKeys.PKG_SOGOU_IME),
            deviceScope = setOf(DeviceType.PAD),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_PHRASE_REORDER,
            type = OptionType.SWITCH,
            titleRes = R.string.phrase_reorder_enabled,
            summaryRes = R.string.phrase_reorder_enabled_summary,
            defaultBoolean = false,
            targetPackages = listOf(PhraseReorderKeys.PKG_SOGOU_IME),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_PHRASE_UNLOCK_LIMIT,
            type = OptionType.SWITCH,
            titleRes = R.string.phrase_unlock_limit,
            summaryRes = R.string.phrase_unlock_limit_summary,
            defaultBoolean = false,
            targetPackages = listOf(PhraseLimitKeys.TARGET_PACKAGE),
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_TOOLBOX_SIDEBAR_GLASS,
            type = OptionType.SWITCH,
            titleRes = R.string.toolbox_sidebar_glass,
            summaryRes = R.string.toolbox_sidebar_glass_summary,
            defaultBoolean = false,
            targetPackages = securityCenter,
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_FAST_CHARGE_ENTER,
            type = OptionType.SWITCH,
            titleRes = R.string.fast_charge_notify_enter,
            summaryRes = R.string.fast_charge_notify_enter_summary,
            defaultBoolean = false,
            targetPackages = securityCenter,
            showStatus = true,
        ),
        OptionSpec(
            key = KEY_FAST_CHARGE_EXIT,
            type = OptionType.SWITCH,
            titleRes = R.string.fast_charge_notify_exit,
            summaryRes = R.string.fast_charge_notify_exit_summary,
            defaultBoolean = false,
            targetPackages = securityCenter,
            showStatus = true,
        ),
        OptionSpec(
            key = ConnectKeys.CROSS_DEVICE_NOTIFICATION,
            type = OptionType.SWITCH,
            titleRes = R.string.connect_cross_device_notification,
            summaryRes = R.string.connect_cross_device_notification_summary,
            defaultBoolean = false,
            targetPackages = connect,
            deviceScope = setOf(DeviceType.PAD),
            showStatus = true,
        ),
        OptionSpec(
            key = ConnectKeys.PORTRAIT_STREAMING,
            type = OptionType.SWITCH,
            titleRes = R.string.connect_portrait_streaming,
            summaryRes = R.string.connect_portrait_streaming_summary,
            defaultBoolean = false,
            targetPackages = connect,
            deviceScope = setOf(DeviceType.PAD),
            showStatus = true,
        ),
        OptionSpec(
            key = ConnectKeys.MILINK_MULTI_CHANNEL,
            type = OptionType.SWITCH,
            titleRes = R.string.connect_milink_multi_channel,
            summaryRes = R.string.connect_milink_multi_channel_summary,
            defaultBoolean = false,
            targetPackages = connect,
            showStatus = true,
        ),
        OptionSpec(
            key = ConnectKeys.DISCOVERY_FREQUENCY,
            type = OptionType.SWITCH,
            titleRes = R.string.connect_discovery_frequency,
            summaryRes = R.string.connect_discovery_frequency_summary,
            defaultBoolean = false,
            targetPackages = connect,
            showStatus = true,
        ),
        OptionSpec(
            key = MirrorKeys.FLOATING_WINDOW,
            type = OptionType.SWITCH,
            titleRes = R.string.mirror_floating_window,
            summaryRes = R.string.mirror_floating_window_summary,
            defaultBoolean = false,
            targetPackages = mirror,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            showStatus = true,
        ),
        OptionSpec(
            key = MirrorKeys.FLOATING_RADIUS,
            type = OptionType.SLIDER,
            titleRes = R.string.mirror_floating_radius,
            summaryRes = R.string.mirror_floating_radius_summary,
            defaultFloat = MirrorKeys.FLOATING_RADIUS_DEFAULT.toFloat(),
            sliderMin = 0f,
            sliderMax = 60f,
            sliderStep = 1f,
            sliderDecimals = 0,
            sliderUnitRes = R.string.cc_radius_unit,
            sliderValueLabelRes = R.string.mirror_floating_radius,
            targetPackages = mirror,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            dependsOn = MirrorKeys.FLOATING_WINDOW,
        ),
        OptionSpec(
            key = MirrorKeys.HIDE_POLE,
            type = OptionType.SWITCH,
            titleRes = R.string.mirror_hide_pole,
            summaryRes = R.string.mirror_hide_pole_summary,
            defaultBoolean = false,
            targetPackages = mirror,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            dependsOn = MirrorKeys.FLOATING_WINDOW,
        ),
        OptionSpec(
            key = MirrorKeys.MINIMIZE_ON_SHADE,
            type = OptionType.SWITCH,
            titleRes = R.string.mirror_minimize_on_shade,
            summaryRes = R.string.mirror_minimize_on_shade_summary,
            defaultBoolean = false,
            targetPackages = mirror,
            deviceScope = setOf(DeviceType.PAD, DeviceType.FOLD),
            dependsOn = MirrorKeys.FLOATING_WINDOW,
        ),
        OptionSpec(
            key = MirrorKeys.REFRESH_RATE,
            type = OptionType.SWITCH,
            titleRes = R.string.mirror_refresh_rate,
            summaryRes = R.string.mirror_refresh_rate_summary,
            defaultBoolean = false,
            targetPackages = mirror,
            showStatus = true,
        ),
        OptionSpec(
            key = MirrorKeys.REFRESH_RATE_VALUE,
            type = OptionType.DROPDOWN,
            titleRes = R.string.mirror_refresh_rate_value,
            summaryRes = R.string.mirror_refresh_rate_value_summary,
            defaultString = "120",
            entryResIds = listOf(
                R.string.mirror_refresh_rate_60,
                R.string.mirror_refresh_rate_90,
                R.string.mirror_refresh_rate_120,
            ),
            entryValues = listOf("60", "90", "120"),
            targetPackages = mirror,
            dependsOn = MirrorKeys.REFRESH_RATE,
        ),
        OptionSpec(
            key = TopBarKeys.KEY,
            type = OptionType.SWITCH,
            titleRes = R.string.top_bar_gradient,
            summaryRes = R.string.top_bar_gradient_summary,
            defaultBoolean = false,
            targetPackages = miuixApps,
            showStatus = true,
        ),
        OptionSpec(
            key = TopBarKeys.STRENGTH,
            type = OptionType.SLIDER,
            titleRes = R.string.top_bar_gradient_strength,
            summaryRes = R.string.top_bar_gradient_strength_summary,
            defaultFloat = 10f,
            sliderMin = 0f,
            sliderMax = 100f,
            sliderStep = 1f,
            sliderDecimals = 0,
            sliderUnitRes = R.string.dp_unit,
            sliderValueLabelRes = R.string.top_bar_gradient_strength,
            targetPackages = miuixApps,
            dependsOn = TopBarKeys.KEY,
        ),
        OptionSpec(
            key = TopBarKeys.OPACITY,
            type = OptionType.SLIDER,
            titleRes = R.string.top_bar_gradient_opacity,
            summaryRes = R.string.top_bar_gradient_opacity_summary,
            defaultFloat = 100f,
            sliderMin = 0f,
            sliderMax = 100f,
            sliderStep = 1f,
            sliderDecimals = 0,
            sliderUnitRes = R.string.percent_unit,
            sliderValueLabelRes = R.string.top_bar_gradient_opacity,
            targetPackages = miuixApps,
            dependsOn = TopBarKeys.KEY,
        ),
        OptionSpec(
            key = TopBarKeys.MULTI_BLUR,
            type = OptionType.SWITCH,
            titleRes = R.string.top_bar_multi_blur,
            summaryRes = R.string.top_bar_multi_blur_summary,
            defaultBoolean = false,
            targetPackages = miuixApps,
            dependsOn = TopBarKeys.KEY,
        ),
        OptionSpec(
            key = TopBarKeys.MULTI_BLUR_FALLBACK,
            type = OptionType.DROPDOWN,
            titleRes = R.string.top_bar_multi_blur_fallback,
            summaryRes = R.string.top_bar_multi_blur_fallback_summary,
            defaultString = TopBarKeys.FALLBACK_MASK,
            entryResIds = listOf(
                R.string.top_bar_multi_blur_fallback_mask,
                R.string.top_bar_multi_blur_fallback_none,
            ),
            entryValues = listOf(TopBarKeys.FALLBACK_MASK, TopBarKeys.FALLBACK_NONE),
            targetPackages = miuixApps,
            dependsOn = TopBarKeys.MULTI_BLUR,
            dependsOnValue = false,
        ),
        OptionSpec(
            key = TopBarKeys.ADVANCED,
            type = OptionType.SWITCH,
            titleRes = R.string.top_bar_advanced,
            summaryRes = R.string.top_bar_advanced_summary,
            defaultBoolean = true,
            targetPackages = listOf("com.miui.notes", "com.miui.calculator"),
            dependsOn = TopBarKeys.KEY,
        ),
        OptionSpec(
            key = TopBarKeys.ADVANCED_NOTES,
            type = OptionType.SWITCH,
            titleRes = R.string.top_bar_advanced_notes,
            summaryRes = R.string.top_bar_advanced_notes_summary,
            defaultBoolean = true,
            targetPackages = listOf("com.miui.notes"),
            dependsOn = TopBarKeys.ADVANCED,
        ),
        OptionSpec(
            key = TopBarKeys.ADVANCED_SOUND_RECORDER,
            type = OptionType.SWITCH,
            titleRes = R.string.top_bar_advanced_sound_recorder,
            summaryRes = R.string.top_bar_advanced_sound_recorder_summary,
            defaultBoolean = true,
            targetPackages = listOf("com.android.soundrecorder"),
            dependsOn = TopBarKeys.ADVANCED,
        ),
        OptionSpec(
            key = TopBarKeys.ADVANCED_CALCULATOR,
            type = OptionType.SWITCH,
            titleRes = R.string.top_bar_advanced_calculator,
            summaryRes = R.string.top_bar_advanced_calculator_summary,
            defaultBoolean = true,
            targetPackages = listOf("com.miui.calculator"),
            dependsOn = TopBarKeys.ADVANCED,
        ),
        OptionSpec(
            key = TopBarKeys.ADVANCED_FILE_EXPLORER,
            type = OptionType.SWITCH,
            titleRes = R.string.top_bar_advanced_file_explorer,
            summaryRes = R.string.top_bar_advanced_file_explorer_summary,
            defaultBoolean = true,
            targetPackages = listOf("com.android.fileexplorer"),
            dependsOn = TopBarKeys.ADVANCED,
        ),
    )
    specs += passkeyFeatureSpecs(passkeyTargets)
    specs += browserFeatureSpecs(browserTargets)
    specs += assistantFeatureSpecs()
    specs += OptionSpec(
        key = CcGlassKeys.MASTER,
        type = OptionType.SWITCH,
        titleRes = R.string.cc_glass_master,
        summaryRes = R.string.cc_glass_master_summary,
        defaultBoolean = false,
        targetPackages = systemUi,
        showStatus = true,
    )
    specs += OptionSpec(
        key = MiWallpaperKeys.UNLOCK_SUPER_WALLPAPER,
        type = OptionType.SWITCH,
        titleRes = R.string.app_miwallpaper_unlock_super_wallpaper,
        summaryRes = R.string.app_miwallpaper_unlock_super_wallpaper_summary,
        defaultBoolean = false,
        targetPackages = listOf(MiWallpaperKeys.TARGET_PACKAGE),
        showStatus = true,
    )
    specs += OptionSpec(
        key = AodKeys.UNLOCK_AI_WALLPAPER,
        type = OptionType.SWITCH,
        titleRes = R.string.app_aod_unlock_ai_wallpaper,
        summaryRes = R.string.app_aod_unlock_ai_wallpaper_summary,
        defaultBoolean = false,
        targetPackages = listOf(AodKeys.TARGET_PACKAGE),
        showStatus = true,
    )
    specs += OptionSpec(
        key = ConnectKeys.SMART_HOME_CARD_ANIMATION,
        type = OptionType.SWITCH,
        titleRes = R.string.device_center_smart_home_card_animation,
        summaryRes = R.string.device_center_smart_home_card_animation_summary,
        defaultBoolean = false,
        targetPackages = listOf("com.xiaomi.smarthome"),
        showStatus = true,
    )
    glassScenes.forEach { (key, title) ->
        specs += OptionSpec(
            key = key,
            type = OptionType.SWITCH,
            titleRes = title,
            summaryRes = when (key) {
                CcGlassKeys.MEDIA, CcGlassKeys.NOTIFICATION_MEDIA -> R.string.cc_glass_media_summary
                CcGlassKeys.DEVICE_CENTER -> R.string.cc_glass_device_center_summary
                CcGlassKeys.DEVICE_CARD -> R.string.cc_glass_device_card_summary
                else -> 0
            },
            defaultBoolean = true,
            targetPackages = if (key == CcGlassKeys.DEVICE_CARD) {
                listOf("com.milink.service", "com.xiaomi.smarthome")
            } else systemUi,
            dependsOn = CcGlassKeys.MASTER,
            showStatus = key == CcGlassKeys.DEVICE_CARD,
        )
    }
    specs += OptionSpec(
        key = CcGlassKeys.CARD_PRESS_LIGHT,
        type = OptionType.SWITCH,
        titleRes = R.string.cc_glass_card_press_light,
        summaryRes = R.string.cc_glass_card_press_light_summary,
        defaultBoolean = false,
        targetPackages = systemUi,
        dependsOn = CcGlassKeys.MASTER,
        showStatus = true,
    )
    specs += OptionSpec(
        key = CcGlassKeys.THEME_MATERIAL,
        type = OptionType.SWITCH,
        titleRes = R.string.cc_glass_theme_material,
        summaryRes = R.string.cc_glass_theme_material_summary,
        defaultBoolean = false,
        targetPackages = systemUi,
        showStatus = true,
    )
    specs += OptionSpec(
        key = CcTileTiltHook.KEY,
        type = OptionType.SWITCH,
        titleRes = R.string.cc_tile_tilt,
        summaryRes = R.string.cc_tile_tilt_summary,
        defaultBoolean = false,
        targetPackages = systemUi,
        showStatus = true,
    )
    specs += OptionSpec(
        key = ControlCenterExtraKeys.EXTRA_DIM_ICON_FIX,
        type = OptionType.SWITCH,
        titleRes = R.string.cc_ext_cc_extra_dim_icon,
        summaryRes = R.string.cc_ext_cc_extra_dim_icon_summary,
        defaultBoolean = false,
        targetPackages = systemUi,
        showStatus = true,
    )
    PercentLocation.all().forEach { location ->
        val titleRes = when (location) {
            PercentLocation.CC_VOLUME -> R.string.appearance_cc_volume
            PercentLocation.CC_BRIGHTNESS -> R.string.appearance_cc_brightness
            else -> R.string.appearance_side_volume
        }
        val followSummaryRes = if (location == PercentLocation.CC_BRIGHTNESS) {
            R.string.brightness_follow_icon_summary
        } else {
            R.string.volume_follow_icon_summary
        }
        // 入口卡片用「音量条 / 亮度条」；开关标题保留「百分比」字样。
        val switchTitleRes = when (location) {
            PercentLocation.CC_VOLUME -> R.string.percent_volume_title
            PercentLocation.CC_BRIGHTNESS -> R.string.percent_brightness_title
            else -> R.string.percent_side_volume_title
        }
        specs += OptionSpec(
            key = PercentLocation.entryKey(location),
            type = OptionType.ARROW,
            titleRes = titleRes,
        )
        specs += OptionSpec(
            key = PercentLocation.masterKey(location),
            type = OptionType.SWITCH,
            titleRes = switchTitleRes,
            summaryRes = R.string.percent_switch_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            showStatus = true,
        )
        // 百分比样式子配置项（由所属开关控制启用 / 禁用；始终显示，不隐藏）。
        specs += OptionSpec(
            key = "${location}_font_size",
            type = OptionType.SLIDER,
            titleRes = R.string.percent_font_size,
            summaryRes = R.string.percent_font_size_summary,
            defaultFloat = 13f,
            sliderMin = 8f,
            sliderMax = 24f,
            sliderStep = 0.5f,
            sliderDecimals = 1,
            sliderUnitRes = R.string.percent_font_size_unit,
            sliderValueLabelRes = R.string.percent_font_size_label,
            targetPackages = systemUi,
            dependsOn = PercentLocation.masterKey(location),
        )
        specs += OptionSpec(
            key = "${location}_font_weight",
            type = OptionType.SLIDER,
            titleRes = R.string.percent_font_weight,
            summaryRes = R.string.percent_font_weight_summary,
            defaultFloat = 400f,
            sliderMin = 100f,
            sliderMax = 900f,
            sliderStep = 10f,
            sliderDecimals = 0,
            sliderValueLabelRes = R.string.percent_font_weight,
            targetPackages = systemUi,
            dependsOn = PercentLocation.masterKey(location),
        )
        specs += OptionSpec(
            key = "${location}_follow_icon",
            type = OptionType.SWITCH,
            titleRes = R.string.percent_follow_icon,
            summaryRes = followSummaryRes,
            defaultBoolean = true,
            targetPackages = systemUi,
            dependsOn = PercentLocation.masterKey(location),
        )
        specs += OptionSpec(
            key = PercentLocation.positionKey(location),
            type = OptionType.SLIDER,
            titleRes = R.string.percent_position,
            summaryRes = R.string.percent_position_summary,
            defaultFloat = 90f,
            sliderMin = 0f,
            sliderMax = 100f,
            sliderStep = 1f,
            sliderDecimals = 0,
            sliderUnitRes = R.string.percent_unit,
            sliderValueLabelRes = R.string.percent_position,
            targetPackages = systemUi,
            dependsOn = PercentLocation.masterKey(location),
        )
        if (location == PercentLocation.SIDE_VOLUME) {
            specs += OptionSpec(
                key = SIDE_INSIDE_KEY,
                type = OptionType.SWITCH,
                titleRes = R.string.side_volume_inside,
                summaryRes = R.string.side_volume_inside_summary,
                defaultBoolean = false,
                targetPackages = systemUi,
                dependsOn = PercentLocation.masterKey(PercentLocation.SIDE_VOLUME),
            )
            specs += OptionSpec(
                key = SIDE_LONGPRESS_KEY,
                type = OptionType.DROPDOWN,
                titleRes = R.string.side_volume_longpress,
                summaryRes = R.string.side_volume_longpress_summary,
                defaultString = AppVolumeKeys.SIDE_MODE_OFF,
                entryResIds = listOf(
                    R.string.side_volume_longpress_off,
                    R.string.side_volume_longpress_hide,
                    R.string.side_volume_longpress_long_press,
                ),
                entryValues = listOf(
                    AppVolumeKeys.SIDE_MODE_OFF,
                    AppVolumeKeys.SIDE_MODE_HIDE,
                    AppVolumeKeys.SIDE_MODE_LONG_PRESS,
                ),
                targetPackages = systemUi,
            )
        }
    }
    specs += buildAppVolumeSpecs(systemUi)
        specs += buildVolumeBarSpecs(systemUi)
        specs += buildSidePosSpecs(systemUi)
        specs += buildL2PosSpecs(systemUi)
        specs += buildAutoBalanceSpecs(systemUi)
    specs += ccRadiusSpecs(systemUi)
    specs += notificationFeatureSpecs()
    specs += statusBarFeatureSpecs()
    specs += capsuleFeatureSpecs()
    specs += OptionSpec(
        key = KEY_PACKAGE_INSTALLER,
        type = OptionType.ARROW,
        titleRes = R.string.package_installer_app_title,
    )
    specs += OptionSpec(
        key = KEY_PACKAGE_SERVICE,
        type = OptionType.ARROW,
        titleRes = R.string.package_service_title,
    )
    specs += AppExtrasSpecs.installerSpecs()
    specs += AppExtrasSpecs.soundRecorderSpecs()
    specs += AppExtrasSpecs.fileExplorerSpecs()
    specs += AppExtrasSpecs.inCallSpecs()
    specs += AppExtrasSpecs.calendarSpecs()
    specs += AppExtrasSpecs.walletSpecs()
    specs += AppExtrasSpecs.gmsSpecs()
    specs += AppExtrasSpecs.contactsSpecs()
    specs += AppExtrasSpecs.quickSearchSpecs()
    specs += AppExtrasSpecs.barrageSpecs()
    specs += AppExtrasSpecs.downloadsSpecs()
    specs += AppExtrasSpecs.musicSpecs()
    specs += AppExtrasSpecs.aiTranslationSpecs()
    specs += AppExtrasSpecs.voiceTriggerSpecs()
    specs += AppExtrasSpecs.analyticsSpecs()
    specs += AppSpecs.allSpecs()
    specs += DomainExtraSpecs.all()
    return specs
}

/** 密码页配置项（通行密钥修复）。 */
private fun passkeyFeatureSpecs(targets: List<String>): List<OptionSpec> = listOf(
    OptionSpec(key = KEY_PASSKEY, type = OptionType.ARROW, titleRes = R.string.section_passkey),
    OptionSpec(
        key = PasskeyKeys.MASTER, type = OptionType.SWITCH,
        titleRes = R.string.passkey_master, summaryRes = R.string.passkey_master_summary,
        defaultBoolean = false, targetPackages = targets, showStatus = false,
    ),
    OptionSpec(
        key = PasskeyKeys.SYSTEM_SERVER, type = OptionType.SWITCH,
        titleRes = R.string.passkey_system_server, summaryRes = R.string.passkey_system_server_summary,
        defaultBoolean = true, targetPackages = listOf(PasskeyKeys.TARGET_SYSTEM), dependsOn = PasskeyKeys.MASTER, showStatus = true,
    ),
    OptionSpec(
        key = PasskeyKeys.SETTINGS, type = OptionType.SWITCH,
        titleRes = R.string.passkey_settings, summaryRes = R.string.passkey_settings_summary,
        defaultBoolean = true, targetPackages = listOf(PasskeyKeys.TARGET_SETTINGS), dependsOn = PasskeyKeys.MASTER, showStatus = true,
    ),
    OptionSpec(
        key = PasskeyKeys.BLOCK_SECURITY_CENTER, type = OptionType.SWITCH,
        titleRes = R.string.passkey_block_security_center,
        summaryRes = R.string.passkey_block_security_center_summary,
        defaultBoolean = true, targetPackages = listOf(PasskeyKeys.TARGET_SECURITY_CENTER), dependsOn = PasskeyKeys.MASTER, showStatus = true,
    ),
    OptionSpec(
        key = PasskeyKeys.SCANNER, type = OptionType.SWITCH,
        titleRes = R.string.passkey_scanner, summaryRes = R.string.passkey_scanner_summary,
        defaultBoolean = true, targetPackages = listOf(PasskeyKeys.TARGET_SCANNER), dependsOn = PasskeyKeys.MASTER, showStatus = true,
    ),
)

/** 浏览器页配置项。 */
private fun browserFeatureSpecs(targets: List<String>): List<OptionSpec> = listOf(
    OptionSpec(key = KEY_BROWSER, type = OptionType.ARROW, titleRes = R.string.link_routing_page_title),
    OptionSpec(
        key = BrowserKeys.MASTER, type = OptionType.SWITCH,
        titleRes = R.string.browser_master, summaryRes = R.string.browser_master_summary,
        defaultBoolean = false, targetPackages = targets, showStatus = false,
    ),
    OptionSpec(
        key = BrowserKeys.INTENT_INTERCEPT, type = OptionType.SWITCH,
        titleRes = R.string.browser_intent_intercept, summaryRes = R.string.browser_intent_intercept_summary,
        defaultBoolean = true, targetPackages = targets, dependsOn = BrowserKeys.MASTER, showStatus = true,
    ),
    OptionSpec(
        key = BrowserKeys.FAKE_INSTALLED, type = OptionType.SWITCH,
        titleRes = R.string.browser_fake_installed, summaryRes = R.string.browser_fake_installed_summary,
        defaultBoolean = true, targetPackages = targets, dependsOn = BrowserKeys.MASTER, showStatus = true,
    ),
    OptionSpec(
        key = BrowserKeys.PENDING_INTENT, type = OptionType.SWITCH,
        titleRes = R.string.browser_pending_intent, summaryRes = R.string.browser_pending_intent_summary,
        defaultBoolean = true, targetPackages = targets, dependsOn = BrowserKeys.MASTER, showStatus = true,
    ),
    OptionSpec(
        key = BrowserKeys.NOTIFICATION_ICON, type = OptionType.SWITCH,
        titleRes = R.string.browser_notification_icon, summaryRes = R.string.browser_notification_icon_summary,
        defaultBoolean = true, targetPackages = targets, dependsOn = BrowserKeys.MASTER, showStatus = true,
    ),
    OptionSpec(
        key = BrowserKeys.MISHARE, type = OptionType.SWITCH,
        titleRes = R.string.browser_mishare, summaryRes = R.string.browser_mishare_summary,
        defaultBoolean = true, targetPackages = targets, dependsOn = BrowserKeys.MASTER, showStatus = true,
    ),
    OptionSpec(
        key = BrowserKeys.VOICE_ASSIST, type = OptionType.SWITCH,
        titleRes = R.string.browser_voice_assist, summaryRes = R.string.browser_voice_assist_summary,
        defaultBoolean = true, targetPackages = targets, dependsOn = BrowserKeys.MASTER, showStatus = true,
    ),
    OptionSpec(
        key = BrowserKeys.COPY_DIRECT, type = OptionType.SWITCH,
        titleRes = R.string.browser_copy_direct, summaryRes = R.string.browser_copy_direct_summary,
        defaultBoolean = true, targetPackages = targets, dependsOn = BrowserKeys.MASTER, showStatus = true,
    ),
    OptionSpec(
        key = BrowserKeys.ROUTER_SETTINGS, type = OptionType.SWITCH,
        titleRes = R.string.browser_router_settings, summaryRes = R.string.browser_router_settings_summary,
        defaultBoolean = true, targetPackages = targets, dependsOn = BrowserKeys.INTENT_INTERCEPT, showStatus = true,
    ),
    OptionSpec(
        key = BrowserEnhancementKeys.UNLOCK_DEVELOPER_OPTIONS, type = OptionType.SWITCH,
        titleRes = R.string.browser_unlock_developer_options,
        summaryRes = R.string.browser_unlock_developer_options_summary,
        defaultBoolean = false, targetPackages = listOf(BrowserEnhancementKeys.TARGET_PACKAGE), showStatus = true,
    ),
    OptionSpec(
        key = BrowserEnhancementKeys.ENABLE_STAGING, type = OptionType.SWITCH,
        titleRes = R.string.browser_enable_staging,
        summaryRes = R.string.browser_enable_staging_summary,
        defaultBoolean = false, targetPackages = listOf(BrowserEnhancementKeys.TARGET_PACKAGE), showStatus = true,
    ),
    OptionSpec(
        key = BrowserEnhancementKeys.DISABLE_URL_BLACKLIST, type = OptionType.SWITCH,
        titleRes = R.string.browser_disable_url_blacklist,
        summaryRes = R.string.browser_disable_url_blacklist_summary,
        defaultBoolean = false, targetPackages = listOf(BrowserEnhancementKeys.TARGET_PACKAGE), showStatus = true,
    ),
    OptionSpec(
        key = BrowserEnhancementKeys.AD_BLOCKER, type = OptionType.SWITCH,
        titleRes = R.string.browser_ad_blocker,
        summaryRes = R.string.browser_ad_blocker_summary,
        defaultBoolean = false, targetPackages = listOf(BrowserEnhancementKeys.TARGET_PACKAGE), showStatus = true,
    ),
    OptionSpec(
        key = BrowserEnhancementKeys.SKIP_SPLASH, type = OptionType.SWITCH,
        titleRes = R.string.browser_skip_splash,
        summaryRes = R.string.browser_skip_splash_summary,
        defaultBoolean = false, targetPackages = listOf(BrowserEnhancementKeys.TARGET_PACKAGE), showStatus = true,
    ),
    OptionSpec(
        key = BrowserEnhancementKeys.SYNC_USER_AGENT_METADATA, type = OptionType.SWITCH,
        titleRes = R.string.browser_sync_user_agent_metadata,
        summaryRes = R.string.browser_sync_user_agent_metadata_summary,
        defaultBoolean = false, targetPackages = listOf(BrowserEnhancementKeys.TARGET_PACKAGE), showStatus = true,
    ),
    OptionSpec(
        key = BrowserEnhancementKeys.SHOW_SUG_SWITCH_ENTRY, type = OptionType.SWITCH,
        titleRes = R.string.browser_show_sug_switch_entry,
        summaryRes = R.string.browser_show_sug_switch_entry_summary,
        defaultBoolean = false, targetPackages = listOf(BrowserEnhancementKeys.TARGET_PACKAGE), showStatus = true,
    ),
    OptionSpec(
        key = BrowserEnhancementKeys.HIDE_HOMEPAGE_TOP_BAR, type = OptionType.SWITCH,
        titleRes = R.string.browser_hide_homepage_top_bar,
        summaryRes = R.string.browser_hide_homepage_top_bar_summary,
        defaultBoolean = false, targetPackages = listOf(BrowserEnhancementKeys.TARGET_PACKAGE), showStatus = true,
    ),
    OptionSpec(
        key = BrowserEnhancementKeys.HIDE_VOICE_BUTTON, type = OptionType.SWITCH,
        titleRes = R.string.browser_hide_voice_button,
        summaryRes = R.string.browser_hide_voice_button_summary,
        defaultBoolean = false, targetPackages = listOf(BrowserEnhancementKeys.TARGET_PACKAGE), showStatus = true,
    ),
    OptionSpec(
        key = BrowserEnhancementKeys.BLOCK_DIALOG, type = OptionType.SWITCH,
        titleRes = R.string.browser_block_dialog,
        summaryRes = R.string.browser_block_dialog_summary,
        defaultBoolean = false, targetPackages = listOf(BrowserEnhancementKeys.TARGET_PACKAGE), showStatus = true,
    ),
    OptionSpec(
        key = BrowserEnhancementKeys.BLOCK_UPDATE, type = OptionType.SWITCH,
        titleRes = R.string.browser_block_update,
        summaryRes = R.string.browser_block_update_summary,
        defaultBoolean = false, targetPackages = listOf(BrowserEnhancementKeys.TARGET_PACKAGE), showStatus = true,
    ),
)
