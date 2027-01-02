package cn.ianzb.hyperrefine.ui.screen.features.catalog

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.browser.BrowserEnhancementKeys
import cn.ianzb.hyperrefine.hook.downloads.DownloadsKeys
import cn.ianzb.hyperrefine.hook.downloadsui.DownloadsUiKeys
import cn.ianzb.hyperrefine.hook.incallui.InCallKeys
import cn.ianzb.hyperrefine.hook.lbe.LbeKeys
import cn.ianzb.hyperrefine.hook.music.MusicKeys
import cn.ianzb.hyperrefine.hook.screenshot.ScreenshotKeys
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.securitycenter.sidebar.SidebarKeys
import cn.ianzb.hyperrefine.hook.settings.SettingsExtraKeys
import cn.ianzb.hyperrefine.hook.systemserver.SystemServerExtraKeys
import cn.ianzb.hyperrefine.hook.voiceassist.VoiceAssistKeys
import cn.ianzb.hyperrefine.hook.voiceassist.VoiceAssistScreenTranslationKeys
import cn.ianzb.hyperrefine.ui.screen.features.*

internal fun systemAppsPages(f: CatalogSectionFactory): List<CatalogPage> = with(f) {
    listOf(
        CatalogPage(
            id = "app.camera",
            titleRes = R.string.app_camera_title,
            sections = appSections(AppSpecPage.Camera),
            aliases = listOf(R.string.app_alias_camera),
        ),
        CatalogPage(
            id = "app.mediaeditor",
            titleRes = R.string.app_page_mediaeditor_title,
            sections = appSections(AppSpecPage.MediaEditor),
            aliases = listOf(R.string.app_alias_mediaeditor_gallery),
        ),
        CatalogPage(
            id = "app.creation",
            titleRes = R.string.app_creation_title,
            sections = appSections(AppSpecPage.Creation),
        ),
        CatalogPage(
            id = "app.screenshot",
            titleRes = R.string.app_page_screenshot_title,
            sections = listOf(
                keySection(
                    R.string.app_section_screenshot_behavior,
                    ScreenshotKeys.UNLOCK_CLIPBOARD_COPY,
                    ScreenshotKeys.KEEP_ORIGINAL_ON_EDIT,
                    SystemServerExtraKeys.SCREENSHOT_CHORD_NO_DELAY,
                ),
                keySection(
                    R.string.app_section_screenshot_edit,
                    ScreenshotKeys.REMOVE_CROP_MIN_LIMIT,
                    ScreenshotKeys.UNLOCK_PRIVACY_MARKING,
                ),
                keySection(
                    R.string.app_section_screenshot_save,
                    ScreenshotKeys.SAVE_TO_PICTURES,
                    ScreenshotKeys.SHELL_DEVICE_CODE,
                ),
            ),
            aliases = listOf(R.string.app_alias_screenshot_capture),
        ),
        CatalogPage(
            id = "app.screenrecorder",
            titleRes = R.string.app_screenrecorder_page_title,
            sections = appSections(AppSpecPage.ScreenRecorder),
            aliases = listOf(R.string.app_alias_screenrecorder_record, R.string.app_page_screenrecorder_title),
        ),
        CatalogPage(
            id = "app.fileexplorer",
            titleRes = R.string.builtin_fileexplorer_title,
            sections = listOf(specSection(R.string.fileexplorer_section_name, AppExtrasSpecs.fileExplorerSpecs())),
        ),
        CatalogPage(
            id = "app.downloads",
            titleRes = R.string.extra_downloads_title,
            sections = listOf(
                keySection(
                    0,
                    DownloadsKeys.BLOCK_XL_DOWNLOAD,
                    DownloadsUiKeys.SHOW_FULL_LINK,
                    DownloadsUiKeys.HIDE_XL,
                ),
            ),
            appPackages = listOf("com.android.providers.downloads", "com.android.providers.downloads.ui"),
            aliases = listOf(R.string.app_alias_downloads_download),
        ),
        CatalogPage(
            id = "app.music",
            titleRes = R.string.extra_music_title,
            sections = listOf(
                keySection(
                    R.string.music_section_startup_promo,
                    MusicKeys.AD_BLOCKER,
                    MusicKeys.SKIP_SPLASH,
                    MusicKeys.HIDE_TAB_FREE_MODE,
                    MusicKeys.BLOCK_UPDATE,
                ),
                keySection(
                    R.string.music_section_tabs,
                    MusicKeys.HIDE_TAB_LONG_AUDIO,
                    MusicKeys.HIDE_TAB_QUICK_PLAY,
                ),
                keySection(
                    R.string.music_section_my,
                    MusicKeys.HIDE_MY_BANNER,
                    MusicKeys.HIDE_MY_REC_PLAYLIST,
                ),
                keySection(
                    R.string.music_section_song_info,
                    MusicKeys.HIDE_FAV_NUM,
                    MusicKeys.HIDE_LISTEN_COUNT,
                ),
            ),
            aliases = listOf(R.string.app_alias_music),
        ),
        CatalogPage(
            id = "app.soundrecorder",
            titleRes = R.string.builtin_soundrecorder_title,
            sections = listOf(specSection(0, AppExtrasSpecs.soundRecorderSpecs())),
        ),
        CatalogPage(
            id = "app.calendar",
            titleRes = R.string.builtin_calendar_title,
            sections = listOf(specSection(0, AppExtrasSpecs.calendarSpecs())),
        ),
        CatalogPage(
            id = "app.remotecontroller",
            titleRes = R.string.app_remote_controller_title,
            sections = appSections(AppSpecPage.RemoteController),
            aliases = listOf(R.string.app_alias_remote_controller),
        ),
        CatalogPage(
            id = "app.portal",
            titleRes = R.string.app_content_extension_title,
            sections = appSections(AppSpecPage.Portal),
            aliases = listOf(R.string.app_alias_portal),
        ),
        CatalogPage(
            id = "app.phone",
            titleRes = R.string.phone_section_incall_ui,
            sections = listOf(
                componentSection(
                    InCallKeys.TARGET_PACKAGE,
                    R.string.phone_section_incall_ui,
                    InCallKeys.HIDE_VIDEO_CRBT,
                    InCallKeys.ANSWER_IN_HEAD_UP,
                ),
            ),
            appPackages = listOf("com.android.incallui"),
            aliases = listOf(R.string.app_alias_phone_dialer, R.string.builtin_incall_title),
        ),
        CatalogPage(
            id = "app.contacts",
            titleRes = R.string.builtin_contacts_title,
            sections = listOf(specSection(0, AppExtrasSpecs.contactsSpecs())),
        ),
        CatalogPage(
            id = "app.mms",
            titleRes = R.string.app_page_mms_title,
            sections = appSections(AppSpecPage.Mms),
            aliases = listOf(R.string.app_alias_mms_messages),
        ),
        CatalogPage(
            id = "app.voiceassist",
            titleRes = R.string.app_voice_assist_title,
            sections = listOf(
                keySection(R.string.voice_assist_section_screen_recognition, KEY_SR_ANIMATION_RADIUS),
                keySection(R.string.voice_assist_section_wakeup, KEY_LONG_PRESS_HOME_INTENT_BALL),
                keySection(R.string.voice_assist_section_chat_light, KEY_DOUBLE_CLICK_CHAT_FULL_EFFECT),
                keySection(
                    R.string.voice_assist_section_search,
                    VoiceAssistKeys.BROWSER_SEARCH,
                    VoiceAssistKeys.BROWSER_SEARCH_ENGINE,
                    VoiceAssistKeys.BROWSER_SEARCH_CUSTOM_URL,
                ),
                keySection(
                    R.string.voice_assist_section_screen_translation,
                    VoiceAssistScreenTranslationKeys.REMOVE_SCREEN_TRANSLATION_AI_MARK,
                    VoiceAssistScreenTranslationKeys.UNLOCK_SCREEN_TRANSLATION_BLACKLIST,
                ),
                keySection(
                    R.string.voice_assist_section_storage,
                    VoiceAssistKeys.AIVS_REDIRECT,
                ),
            ),
            appPackages = listOf("com.miui.voiceassist"),
            aliases = listOf(R.string.app_alias_voice_assist),
        ),
        CatalogPage(
            id = "app.aitranslation",
            titleRes = R.string.extra_ai_translation_title,
            sections = listOf(specSection(0, AppExtrasSpecs.aiTranslationSpecs())),
        ),
        CatalogPage(
            id = "app.quicksearch",
            titleRes = R.string.extra_quicksearch_title,
            sections = listOf(specSection(0, AppExtrasSpecs.quickSearchSpecs())),
        ),
        CatalogPage(
            id = "app.browser",
            titleRes = R.string.app_browser_mi_title,
            sections = listOf(
                keySection(
                    R.string.browser_section_ads,
                    BrowserEnhancementKeys.AD_BLOCKER,
                    BrowserEnhancementKeys.SKIP_SPLASH,
                    BrowserEnhancementKeys.BLOCK_DIALOG,
                ),
                keySection(
                    R.string.browser_section_home_search,
                    BrowserEnhancementKeys.HIDE_HOMEPAGE_TOP_BAR,
                    BrowserEnhancementKeys.HIDE_VOICE_BUTTON,
                    BrowserEnhancementKeys.SHOW_SUG_SWITCH_ENTRY,
                ),
                keySection(
                    R.string.browser_section_browsing,
                    BrowserEnhancementKeys.SYNC_USER_AGENT_METADATA,
                    BrowserEnhancementKeys.DISABLE_URL_BLACKLIST,
                ),
                keySection(
                    R.string.browser_section_update_dev,
                    BrowserEnhancementKeys.BLOCK_UPDATE,
                    BrowserEnhancementKeys.UNLOCK_DEVELOPER_OPTIONS,
                    BrowserEnhancementKeys.ENABLE_STAGING,
                ),
            ),
            aliases = listOf(R.string.app_alias_browser_mi, R.string.app_browser_title),
        ),
        CatalogPage(
            id = "app.themewallpaper",
            titleRes = R.string.app_theme_wallpaper_title,
            sections = appSections(AppSpecPage.ThemeManager),
            aliases = listOf(R.string.app_alias_theme),
        ),
        CatalogPage(
            id = "app.wallet",
            titleRes = R.string.app_wallet_title,
            sections = listOf(specSection(0, AppExtrasSpecs.walletSpecs())),
        ),
        CatalogPage(
            id = "app.health",
            titleRes = R.string.app_health_title,
            sections = appSections(AppSpecPage.Health),
            aliases = listOf(R.string.app_alias_health_watch_notify, R.string.app_alias_health_band_notify),
        ),
        CatalogPage(
            id = "app.gms",
            titleRes = R.string.app_gms_title,
            sections = listOf(specSection(0, AppExtrasSpecs.gmsSpecs())),
            aliases = listOf(R.string.app_alias_gms),
        ),
        CatalogPage(
            id = "app.community",
            titleRes = R.string.app_community_title,
            sections = appSections(AppSpecPage.Community),
        ),
        CatalogPage(
            id = "app.market",
            titleRes = R.string.app_page_market_title,
            sections = appSections(AppSpecPage.MarketAds) +
                appSections(AppSpecPage.MarketNotification) +
                appSections(AppSpecPage.MarketTabs) +
                appSections(AppSpecPage.MarketPrivacy) +
                appSections(AppSpecPage.MarketSecurity) +
                appSections(AppSpecPage.MarketDevice),
            aliases = listOf(R.string.app_alias_market_store),
        ),
        CatalogPage(
            id = "app.gamecenter",
            titleRes = R.string.app_game_center_title,
            sections = appSections(AppSpecPage.SecurityAdd),
        ),
        CatalogPage(
            id = "app.backup",
            titleRes = R.string.app_backup_title,
            sections = appSections(AppSpecPage.Backup),
        ),
        CatalogPage(
            id = "app.cloudservice",
            titleRes = R.string.app_cloudservice_title,
            sections = appSections(AppSpecPage.CloudService),
            aliases = listOf(R.string.app_alias_cloudservice),
        ),
        CatalogPage(
            id = "app.huanji",
            titleRes = R.string.app_huanji_title,
            sections = appSections(AppSpecPage.Huanji),
            aliases = listOf(R.string.app_alias_huanji),
        ),
        CatalogPage(
            id = "app.securitycenter",
            titleRes = R.string.app_security_center_manager_title,
            appPackages = listOf("com.miui.securitycenter"),
            sections = listOf(
                keySection(
                    R.string.sc_nav_general,
                    "app.sc.home",
                    "app.sc.app_list",
                    "app.sc.tips",
                    "app.sc.sec_settings",
                ),
                keySection(
                    R.string.ext_sc_nav_battery,
                    "app.sc.battery_info",
                    "app.sc.charge",
                ),
                keySection(
                    R.string.ext_sc_nav_features,
                    "app.sc.game",
                    "app.sc.video",
                    "app.sc.beauty",
                    "app.sc.car",
                    "app.sc.sidebar",
                ),
            ),
            aliases = listOf(R.string.app_security_center_title),
        ),
        CatalogPage(
            id = "app.guardprovider",
            titleRes = R.string.app_page_guardprovider_title,
            sections = appSections(AppSpecPage.GuardProvider),
        ),
        CatalogPage(
            id = "app.trustservice",
            titleRes = R.string.app_trustservice_title,
            sections = appSections(AppSpecPage.TrustService),
        ),
        CatalogPage(
            id = "app.analytics",
            titleRes = R.string.extra_analytics_title,
            sections = listOf(specSection(0, AppExtrasSpecs.analyticsSpecs())),
            aliases = listOf(R.string.app_alias_analytics),
        ),
        CatalogPage(
            id = "app.settings",
            titleRes = R.string.tab_settings,
            appPackages = listOf("com.android.settings"),
            sections = listOf(
                keySection(
                    R.string.settings_section_feature_entries,
                    SettingsExtraKeys.GOOGLE_HEADER_SHOW,
                    SettingsExtraKeys.ENTRY_HYPER_AI,
                    SettingsExtraKeys.ENTRY_AUTO_UI_MODE,
                    SettingsExtraKeys.ENTRY_NOVELTY_HAPTIC,
                ),
                keySection(
                    R.string.settings_section_dev_tools,
                    SettingsExtraKeys.DEV_FREEZER_SHOW,
                    SettingsExtraKeys.DEV_SPEED_MODE_SHOW,
                    SettingsExtraKeys.DEV_PEAK_FPS_SHOW,
                ),
                keySection(
                    R.string.display_screen_title,
                    SettingsExtraKeys.NEVER_SCREEN_TIMEOUT,
                    SettingsExtraKeys.DISPLAY_ENHANCE_AI,
                    SettingsExtraKeys.DISPLAY_ENHANCE_MEMC,
                    SettingsExtraKeys.DISPLAY_ENHANCE_SR,
                ),
            ),
            aliases = listOf(R.string.ext_sec_settings_home_inner),
        ),
        CatalogPage(
            id = "app.sc.home",
            titleRes = R.string.ext_sc_page_home,
            parentId = "app.securitycenter",
            sections = listOf(
                keySection(
                    R.string.ext_sc_sec_home,
                    SecurityCenterExtraKeys.HOME_SIMPLIFY,
                    SecurityCenterExtraKeys.SC_HIDE_HOME_COMMON,
                    SecurityCenterExtraKeys.SC_HIDE_HOME_RED_DOT,
                ),
                keySection(
                    R.string.ext_sc_sec_startup_appearance,
                    SecurityCenterExtraKeys.SC_SKIP_SPLASH,
                    KEY_TOOLBOX_SIDEBAR_GLASS,
                ),
            ),
        ),
        CatalogPage(
            id = "app.sc.app_list",
            titleRes = R.string.sc_page_apps_title,
            parentId = "app.securitycenter",
            appPackages = listOf("com.miui.securitycenter"),
            sections = listOf(
                keySection(
                    R.string.ext_sc_sec_list_manage,
                    SecurityCenterExtraKeys.APP_RESTRICT_RELAX,
                    SecurityCenterExtraKeys.APP_DEFAULT_SORT,
                    LbeKeys.BLOCK_REMOVE_AUTO_STARTUP,
                ),
                keySection(
                    R.string.ext_sc_sec_app_info_items,
                    SecurityCenterExtraKeys.APP_MORE_DETAILS,
                    SecurityCenterExtraKeys.AOSP_APP_INFO_ENTRY,
                    SecurityCenterExtraKeys.APP_DISABLE_MENU_ENTRY,
                    SecurityCenterExtraKeys.SC_CLICK_ICON_OPEN,
                    SecurityCenterExtraKeys.SC_REMOVE_REPORT,
                ),
            ),
            aliases = listOf(R.string.ext_sc_page_app_info),
        ),
        CatalogPage(
            id = "app.sc.battery_info",
            titleRes = R.string.ext_sc_page_battery_info,
            parentId = "app.securitycenter",
            sections = listOf(
                keySection(
                    R.string.ext_sc_sec_battery_params,
                    SecurityCenterExtraKeys.BATTERY_HEALTH,
                    SecurityCenterExtraKeys.BATTERY_MORE_INFO,
                    SecurityCenterExtraKeys.POWER_DETAIL_DATA,
                    SecurityCenterExtraKeys.POWER_DETAIL_SHOW_SYSTEM,
                ),
            ),
        ),
        CatalogPage(
            id = "app.sc.charge",
            titleRes = R.string.ext_sc_page_charge,
            parentId = "app.securitycenter",
            sections = listOf(
                keySection(
                    R.string.ext_sc_sec_charge_unlock,
                    SecurityCenterExtraKeys.BATTERY_LOW_TEMP_ENDURANCE,
                    SecurityCenterExtraKeys.BATTERY_SMART_CHARGE_UNLOCK,
                    SecurityCenterExtraKeys.BATTERY_SUPER_WIRELESS,
                    SecurityCenterExtraKeys.BATTERY_SAVER_HAPTIC,
                    SecurityCenterExtraKeys.BATTERY_SAVER_LOCK_FPS,
                ),
                keySection(
                    R.string.security_center_section_fast_charge,
                    KEY_FAST_CHARGE_ENTER,
                    KEY_FAST_CHARGE_EXIT,
                ),
            ),
        ),
        CatalogPage(
            id = "app.sc.tips",
            titleRes = R.string.ext_sc_page_tips,
            parentId = "app.securitycenter",
            appPackages = listOf("com.miui.securitycenter"),
            sections = listOf(
                keySection(
                    R.string.ext_sc_sec_prompt_dialogs,
                    SecurityCenterExtraKeys.SC_LOW_BATTERY_DIALOG_HIDE,
                    SecurityCenterExtraKeys.SC_PRIVACY_BLUR_LOCK,
                    SecurityCenterExtraKeys.SC_PERMISSION_USE_TIP_HIDE,
                    SecurityCenterExtraKeys.SC_LINK_START_AUTO_APPROVE,
                    LbeKeys.TOAST_CLIPBOARD_USAGE,
                ),
            ),
        ),
        CatalogPage(
            id = "app.sc.sec_settings",
            titleRes = R.string.ext_sc_page_sec_settings,
            parentId = "app.securitycenter",
            sections = listOf(
                keySection(
                    R.string.ext_sc_sec_checks,
                    SecurityCenterExtraKeys.SC_ROOT_CHECK_DISABLE,
                    SecurityCenterExtraKeys.SC_ROOTED_ENV_CHECK_DISABLE,
                    SecurityCenterExtraKeys.LOCK_HUNDRED_SCORE,
                    SecurityCenterExtraKeys.SAFEPAY_AUTO_SCAN_DISABLE,
                    SecurityCenterExtraKeys.SC_DISABLE_RISK_SCAN,
                    SecurityCenterExtraKeys.SC_MALICIOUS_APP_NOTIFY_BLOCK,
                ),
                keySection(
                    R.string.ext_sc_sec_sim_confirm,
                    SecurityCenterExtraKeys.SC_SIMLOCK_SUCCESS_FINISH,
                    SecurityCenterExtraKeys.SIMLOCK_MI_ACCOUNT_BYPASS,
                    SecurityCenterExtraKeys.SC_SKIP_COUNTDOWN,
                    SecurityCenterExtraKeys.SC_SKIP_WARNING_DIRECT,
                ),
                keySection(
                    R.string.ext_sc_sec_usb,
                    SecurityCenterExtraKeys.USB_INSTALL_BYPASS_VERIFY,
                    SecurityCenterExtraKeys.USB_INSTALL_DISABLE_INTERCEPT,
                ),
            ),
        ),
        CatalogPage(
            id = "app.sc.game",
            titleRes = R.string.ext_sc_page_game,
            parentId = "app.securitycenter",
            sections = listOf(
                keySection(
                    R.string.ext_sc_sec_game_features,
                    SecurityCenterExtraKeys.SC_GAME_TOAST_REMOVE,
                    SecurityCenterExtraKeys.SC_GAME_WILD_MODE,
                    SecurityCenterExtraKeys.SC_MACRO_BLACKLIST_REMOVE,
                    SecurityCenterExtraKeys.SC_GAME_CROSSHAIR,
                    SecurityCenterExtraKeys.SC_SCREEN_HOLD_ON,
                ),
            ),
        ),
        CatalogPage(
            id = "app.sc.video",
            titleRes = R.string.ext_sc_page_video,
            parentId = "app.securitycenter",
            sections = listOf(
                keySection(
                    R.string.ext_sc_sec_video_quality,
                    SecurityCenterExtraKeys.SC_VIDEO_NEW_TOOLBOX,
                    SecurityCenterExtraKeys.SC_VIDEO_MEMC,
                    SecurityCenterExtraKeys.SC_VIDEO_CONTOUR,
                    SecurityCenterExtraKeys.SC_VIDEO_ULTRA_CLEAR,
                    SecurityCenterExtraKeys.VIDEO_DOLBY_DIALOG_CLOSE,
                ),
                keySection(
                    0,
                    SecurityCenterExtraKeys.VIDEO_TEMP_LIMIT_REMOVE,
                    SecurityCenterExtraKeys.REDIRECT_BGM_COMPONENT,
                ),
            ),
        ),
        CatalogPage(
            id = "app.sc.beauty",
            titleRes = R.string.ext_sc_page_beauty,
            parentId = "app.securitycenter",
            sections = listOf(
                keySection(
                    R.string.ext_sc_sec_beauty_camera,
                    SecurityCenterExtraKeys.BEAUTY_FACE,
                    SecurityCenterExtraKeys.BEAUTY_PRIVACY,
                    SecurityCenterExtraKeys.BEAUTY_PC,
                    SecurityCenterExtraKeys.BEAUTY_LIGHT,
                ),
            ),
        ),
        CatalogPage(
            id = "app.sc.car",
            titleRes = R.string.ext_sc_page_car,
            parentId = "app.securitycenter",
            sections = listOf(
                keySection(
                    R.string.ext_sc_sec_car_relief,
                    SecurityCenterExtraKeys.CAR_SICKNESS_SETTINGS,
                    SecurityCenterExtraKeys.CAR_SICKNESS_TILE,
                ),
            ),
        ),
        CatalogPage(
            id = "app.sc.sidebar",
            titleRes = R.string.ext_sc_page_sidebar,
            parentId = "app.securitycenter",
            sections = listOf(
                keySection(
                    R.string.sc_sidebar_section_apps,
                    SidebarKeys.ICON_COUNT_MODE,
                    SidebarKeys.ICON_COUNT_CUSTOM,
                    SidebarKeys.RECENT_COUNT,
                ),
                keySection(
                    R.string.sc_sidebar_section_layout,
                    SidebarKeys.DUAL_ROW,
                    SidebarKeys.COLUMN_SPACING,
                ),
                keySection(
                    R.string.sc_sidebar_section_size,
                    SidebarKeys.HEIGHT_SCALE,
                    SidebarKeys.WIDTH_SCALE,
                    SidebarKeys.ICON_SCALE,
                ),
                keySection(
                    R.string.sc_sidebar_section_appearance,
                    SidebarKeys.CARD_RADIUS,
                    SidebarKeys.CAPSULE_BUTTON,
                    SidebarKeys.CAPSULE_ADVANCED_MATERIAL,
                ),
            ),
        ),
    )
}
