package cn.ianzb.hyperrefine.ui.screen.features.catalog

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.browser.BrowserEnhancementKeys
import cn.ianzb.hyperrefine.hook.downloads.DownloadsKeys
import cn.ianzb.hyperrefine.hook.downloadsui.DownloadsUiKeys
import cn.ianzb.hyperrefine.hook.incallui.InCallKeys
import cn.ianzb.hyperrefine.hook.phone.PhoneKeys
import cn.ianzb.hyperrefine.hook.screenshot.ScreenshotKeys
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.settings.SettingsExtraKeys
import cn.ianzb.hyperrefine.hook.systemserver.SystemServerExtraKeys
import cn.ianzb.hyperrefine.hook.voiceassist.VoiceAssistScreenTranslationKeys
import cn.ianzb.hyperrefine.ui.screen.features.*

internal fun systemAppsPages(f: CatalogSectionFactory): List<CatalogPage> = with(f) {
    listOf(
        CatalogPage(
            id = KEY_SYSTEM_APPS,
            titleRes = R.string.feature_system_apps,
            kind = CatalogPageKind.SYSTEM_APPS,
            appGroups = systemAppGroups(),
        ),
        CatalogPage(
            id = "app.camera",
            titleRes = R.string.app_camera_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.Camera),
            aliases = listOf(R.string.app_alias_camera),
        ),
        CatalogPage(
            id = "app.mediaeditor",
            titleRes = R.string.app_page_mediaeditor_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.MediaEditor),
            aliases = listOf(R.string.app_alias_mediaeditor_gallery),
        ),
        CatalogPage(
            id = "app.creation",
            titleRes = R.string.app_creation_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.Creation),
        ),
        CatalogPage(
            id = "app.screenshot",
            titleRes = R.string.app_page_screenshot_title,
            parentId = KEY_SYSTEM_APPS,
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
            titleRes = R.string.app_page_screenrecorder_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.ScreenRecorder),
            aliases = listOf(R.string.app_alias_screenrecorder_record),
        ),
        CatalogPage(
            id = "app.fileexplorer",
            titleRes = R.string.builtin_fileexplorer_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(specSection(R.string.fileexplorer_section_name, AppExtrasSpecs.fileExplorerSpecs())),
        ),
        CatalogPage(
            id = "app.downloads",
            titleRes = R.string.extra_downloads_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(
                keySection(R.string.downloads_section_behavior, DownloadsKeys.BLOCK_XL_DOWNLOAD),
                keySection(R.string.downloads_section_link, DownloadsUiKeys.SHOW_FULL_LINK),
            ),
            appPackages = listOf("com.android.providers.downloads", "com.android.providers.downloads.ui"),
            aliases = listOf(R.string.app_alias_downloads_download),
        ),
        CatalogPage(
            id = "app.soundrecorder",
            titleRes = R.string.builtin_soundrecorder_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(specSection(0, AppExtrasSpecs.soundRecorderSpecs())),
        ),
        CatalogPage(
            id = "app.calendar",
            titleRes = R.string.builtin_calendar_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(specSection(0, AppExtrasSpecs.calendarSpecs())),
        ),
        CatalogPage(
            id = "app.remotecontroller",
            titleRes = R.string.app_remote_controller_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.RemoteController),
            aliases = listOf(R.string.app_alias_remote_controller),
        ),
        CatalogPage(
            id = "app.portal",
            titleRes = R.string.app_content_extension_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.Portal),
            aliases = listOf(R.string.app_alias_portal),
        ),
        CatalogPage(
            id = "app.phone",
            titleRes = R.string.builtin_incall_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(
                componentSection(
                    InCallKeys.TARGET_PACKAGE,
                    R.string.phone_section_incall_ui,
                    InCallKeys.HIDE_VIDEO_CRBT,
                    InCallKeys.ANSWER_IN_HEAD_UP,
                ),
                componentSection(
                    PhoneKeys.TARGET_PACKAGE,
                    R.string.phone_section_call_service,
                    PhoneKeys.UNLOCK_VOICE_LINK,
                ),
            ),
            appPackages = listOf("com.android.phone", "com.android.incallui"),
            aliases = listOf(R.string.app_alias_phone_dialer),
        ),
        CatalogPage(
            id = "app.contacts",
            titleRes = R.string.builtin_contacts_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(specSection(0, AppExtrasSpecs.contactsSpecs())),
        ),
        CatalogPage(
            id = "app.mms",
            titleRes = R.string.app_page_mms_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.Mms),
            aliases = listOf(R.string.app_alias_mms_messages),
        ),
        CatalogPage(
            id = "app.voiceassist",
            titleRes = R.string.app_voice_assist_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(
                keySection(R.string.voice_assist_section_screen_recognition, KEY_SR_ANIMATION_RADIUS),
                keySection(R.string.voice_assist_section_wakeup, KEY_LONG_PRESS_HOME_INTENT_BALL),
                keySection(R.string.voice_assist_section_chat_light, KEY_DOUBLE_CLICK_CHAT_FULL_EFFECT),
                keySection(
                    R.string.voice_assist_section_screen_translation,
                    VoiceAssistScreenTranslationKeys.REMOVE_SCREEN_TRANSLATION_AI_MARK,
                    VoiceAssistScreenTranslationKeys.UNLOCK_SCREEN_TRANSLATION_BLACKLIST,
                ),
            ),
            aliases = listOf(R.string.app_alias_voice_assist),
        ),
        CatalogPage(
            id = "app.aitranslation",
            titleRes = R.string.extra_ai_translation_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(specSection(0, AppExtrasSpecs.aiTranslationSpecs())),
        ),
        CatalogPage(
            id = "app.quicksearch",
            titleRes = R.string.extra_quicksearch_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(specSection(0, AppExtrasSpecs.quickSearchSpecs())),
        ),
        CatalogPage(
            id = "app.browser",
            titleRes = R.string.app_browser_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(
                keySection(
                    0,
                    BrowserEnhancementKeys.UNLOCK_DEVELOPER_OPTIONS,
                    BrowserEnhancementKeys.ENABLE_STAGING,
                    BrowserEnhancementKeys.DISABLE_URL_BLACKLIST,
                ),
            ),
            aliases = listOf(R.string.app_alias_browser_mi),
        ),
        CatalogPage(
            id = "app.themewallpaper",
            titleRes = R.string.app_theme_wallpaper_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.ThemeManager),
            aliases = listOf(R.string.app_alias_theme),
        ),
        CatalogPage(
            id = "app.wallet",
            titleRes = R.string.app_wallet_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(specSection(0, AppExtrasSpecs.walletSpecs())),
        ),
        CatalogPage(
            id = "app.health",
            titleRes = R.string.app_health_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.Health),
            aliases = listOf(R.string.app_alias_health_watch_notify, R.string.app_alias_health_band_notify),
        ),
        CatalogPage(
            id = "app.community",
            titleRes = R.string.app_community_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.Community),
        ),
        CatalogPage(
            id = "app.market",
            titleRes = R.string.app_page_market_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.MarketAds) +
                appSections(AppSpecPage.MarketNotification) +
                appSections(AppSpecPage.MarketPrivacy) +
                appSections(AppSpecPage.MarketAdvanced),
            aliases = listOf(R.string.app_alias_market_store),
        ),
        CatalogPage(
            id = "app.gamecenter",
            titleRes = R.string.app_game_center_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.SecurityAdd),
        ),
        CatalogPage(
            id = "app.backup",
            titleRes = R.string.app_backup_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.Backup),
        ),
        CatalogPage(
            id = "app.cloudservice",
            titleRes = R.string.app_cloudservice_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.CloudService),
            aliases = listOf(R.string.app_alias_cloudservice),
        ),
        CatalogPage(
            id = "app.huanji",
            titleRes = R.string.app_huanji_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.Huanji),
            aliases = listOf(R.string.app_alias_huanji),
        ),
        CatalogPage(
            id = "app.securitycenter",
            titleRes = R.string.app_security_center_title,
            parentId = KEY_SYSTEM_APPS,
            appPackages = listOf("com.miui.securitycenter"),
            sections = listOf(
                keySection(R.string.security_center_section_fast_charge, KEY_FAST_CHARGE_ENTER, KEY_FAST_CHARGE_EXIT),
                keySection(R.string.security_center_section_toolbox, KEY_TOOLBOX_SIDEBAR_GLASS),
                keySection(
                    R.string.ext_sec_settings_home_inner,
                    SecurityCenterExtraKeys.HOME_SIMPLIFY,
                ),
                keySection(
                    R.string.ext_sc_nav_apps,
                    "app.sc.app_list",
                    "app.sc.app_info",
                ),
                keySection(
                    R.string.ext_sc_nav_battery,
                    "app.sc.battery_info",
                    "app.sc.charge",
                ),
                keySection(
                    R.string.ext_sc_nav_security,
                    "app.sc.tips",
                    "app.sc.sec_settings",
                ),
                keySection(
                    R.string.ext_sc_nav_features,
                    "app.sc.game",
                    "app.sc.video",
                    "app.sc.beauty",
                    "app.sc.car",
                ),
            ),
        ),
        CatalogPage(
            id = "app.guardprovider",
            titleRes = R.string.app_page_guardprovider_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.GuardProvider),
        ),
        CatalogPage(
            id = "app.trustservice",
            titleRes = R.string.app_trustservice_title,
            parentId = KEY_SYSTEM_APPS,
            sections = appSections(AppSpecPage.TrustService),
        ),
        CatalogPage(
            id = "app.analytics",
            titleRes = R.string.extra_analytics_title,
            parentId = KEY_SYSTEM_APPS,
            sections = listOf(specSection(0, AppExtrasSpecs.analyticsSpecs())),
            aliases = listOf(R.string.app_alias_analytics),
        ),
        CatalogPage(
            id = "app.settings",
            titleRes = R.string.tab_settings,
            parentId = KEY_SYSTEM_APPS,
            appPackages = listOf("com.android.settings"),
            sections = listOf(
                keySection(
                    R.string.ext_sec_settings_home_inner,
                    SettingsExtraKeys.GOOGLE_HEADER_SHOW,
                ),
            ),
        ),
        CatalogPage(
            id = "app.sc.app_list",
            titleRes = R.string.ext_sc_page_app_list,
            parentId = "app.securitycenter",
            sections = listOf(
                keySection(
                    R.string.ext_sc_sec_list_manage,
                    SecurityCenterExtraKeys.APP_RESTRICT_RELAX,
                    SecurityCenterExtraKeys.APP_DEFAULT_SORT,
                ),
            ),
        ),
        CatalogPage(
            id = "app.sc.app_info",
            titleRes = R.string.ext_sc_page_app_info,
            parentId = "app.securitycenter",
            sections = listOf(
                keySection(
                    R.string.ext_sc_sec_app_info_items,
                    SecurityCenterExtraKeys.APP_MORE_DETAILS,
                    SecurityCenterExtraKeys.AOSP_APP_INFO_ENTRY,
                    SecurityCenterExtraKeys.APP_DISABLE_MENU_ENTRY,
                ),
            ),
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
            ),
        ),
        CatalogPage(
            id = "app.sc.tips",
            titleRes = R.string.ext_sc_page_tips,
            parentId = "app.securitycenter",
            sections = listOf(
                keySection(
                    R.string.ext_sc_sec_prompt_dialogs,
                    SecurityCenterExtraKeys.SC_LOW_BATTERY_DIALOG_HIDE,
                    SecurityCenterExtraKeys.SC_PRIVACY_BLUR_LOCK,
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
                    SecurityCenterExtraKeys.VIDEO_TEMP_LIMIT_REMOVE,
                ),
                keySection(
                    R.string.ext_sc_sec_music_redirect,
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
    )
}
