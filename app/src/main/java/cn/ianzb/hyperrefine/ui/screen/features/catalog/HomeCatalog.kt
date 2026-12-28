package cn.ianzb.hyperrefine.ui.screen.features.catalog

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.ui.screen.features.CatalogAppRow
import cn.ianzb.hyperrefine.ui.screen.features.CatalogHomeGroup
import cn.ianzb.hyperrefine.ui.screen.features.KEY_APP_FONT
import cn.ianzb.hyperrefine.ui.screen.features.KEY_AOD_DISPLAY
import cn.ianzb.hyperrefine.ui.screen.features.KEY_ASSISTANT
import cn.ianzb.hyperrefine.ui.screen.features.KEY_BACKUP_POWER
import cn.ianzb.hyperrefine.ui.screen.features.KEY_BROWSER
import cn.ianzb.hyperrefine.ui.screen.features.KEY_DEVICE_CENTER
import cn.ianzb.hyperrefine.ui.screen.features.KEY_DEVICE_CONNECT
import cn.ianzb.hyperrefine.ui.screen.features.KEY_GAME_PERFORMANCE
import cn.ianzb.hyperrefine.ui.screen.features.KEY_IME
import cn.ianzb.hyperrefine.ui.screen.features.KEY_MULTITASK_HOME
import cn.ianzb.hyperrefine.ui.screen.features.KEY_PACKAGE_INSTALLER
import cn.ianzb.hyperrefine.ui.screen.features.KEY_SYSTEM_FRAMEWORK
import cn.ianzb.hyperrefine.ui.screen.features.KEY_SYSTEM_UI
import cn.ianzb.hyperrefine.ui.screen.features.KEY_SYSTEM_UPDATER
import cn.ianzb.hyperrefine.ui.screen.features.KEY_TOP_BAR_BLUR
import cn.ianzb.hyperrefine.ui.screen.features.KEY_VOICE_TRIGGER
import cn.ianzb.hyperrefine.ui.screen.features.KEY_BARRAGE

internal fun homeCatalogGroups(): List<CatalogHomeGroup> = listOf(
    CatalogHomeGroup(
        titleRes = R.string.feature_group_core_system,
        rows = listOf(
            CatalogAppRow(
                pageId = KEY_SYSTEM_FRAMEWORK,
                titleRes = R.string.feature_system_framework_title,
                iconPackage = "android",
                summaryRes = R.string.home_entry_summary_framework,
                scopePackages = listOf("system"),
            ),
            CatalogAppRow(
                pageId = KEY_SYSTEM_UI,
                titleRes = R.string.feature_system_ui,
                iconPackage = "com.android.systemui",
                summaryRes = R.string.home_entry_summary_systemui,
                scopePackages = listOf("com.android.systemui"),
            ),
            CatalogAppRow(
                pageId = KEY_MULTITASK_HOME,
                titleRes = R.string.feature_system_home_title,
                iconPackage = "com.miui.home",
                summaryRes = R.string.home_entry_summary_home,
                scopePackages = listOf("com.miui.home"),
            ),
            CatalogAppRow(
                pageId = "app.settings",
                titleRes = R.string.tab_settings,
                iconPackage = "com.android.settings",
                summaryRes = R.string.home_entry_summary_settings,
                scopePackages = listOf("com.android.settings"),
            ),
            CatalogAppRow(
                pageId = "app.securitycenter",
                titleRes = R.string.app_security_center_manager_title,
                iconPackage = "com.miui.securitycenter",
                summaryRes = R.string.home_entry_summary_securitycenter,
                scopePackages = listOf("com.miui.securitycenter"),
            ),
            CatalogAppRow(
                pageId = KEY_BACKUP_POWER,
                titleRes = R.string.feature_battery_performance_title,
                iconPackage = "com.miui.powerkeeper",
                scopePackages = listOf("com.miui.powerkeeper"),
            ),
        ),
    ),
    CatalogHomeGroup(
        titleRes = R.string.feature_group_system_components,
        rows = listOf(
            CatalogAppRow(KEY_PACKAGE_INSTALLER, R.string.package_installer_app_title, "com.miui.packageinstaller"),
            CatalogAppRow(KEY_AOD_DISPLAY, R.string.feature_aod_display_title, "com.miui.aod"),
            CatalogAppRow(KEY_SYSTEM_UPDATER, R.string.section_system_updater, "com.android.updater"),
            CatalogAppRow("app.screenshot", R.string.app_page_screenshot_title, "com.miui.screenshot"),
            CatalogAppRow("app.screenrecorder", R.string.app_screenrecorder_page_title, "com.miui.screenrecorder"),
            CatalogAppRow("app.bluetooth", R.string.app_bluetooth_title, "com.android.bluetooth"),
            CatalogAppRow("app.nfc", R.string.app_nfc_title, "com.android.nfc"),
            CatalogAppRow(KEY_VOICE_TRIGGER, R.string.extra_voicetrigger_title, "com.miui.voicetrigger"),
            CatalogAppRow(KEY_GAME_PERFORMANCE, R.string.section_joyose, "com.xiaomi.joyose"),
        ),
    ),
    CatalogHomeGroup(
        titleRes = R.string.feature_group_connectivity_comm,
        rows = listOf(
            CatalogAppRow(KEY_DEVICE_CONNECT, R.string.device_connect, "com.milink.service"),
            CatalogAppRow("app.mishare", R.string.app_mishare_title, "com.miui.mishare.connectivity"),
            CatalogAppRow(KEY_DEVICE_CENTER, R.string.section_device_center, "com.milink.service"),
            CatalogAppRow("app.phone_service", R.string.feature_phone_service_title, "com.android.phone"),
            CatalogAppRow("app.phone", R.string.phone_section_incall_ui, "com.android.incallui"),
            CatalogAppRow("app.mms", R.string.app_page_mms_title, "com.android.mms"),
        ),
    ),
    CatalogHomeGroup(
        titleRes = R.string.feature_system_apps,
        rows = listOf(
            CatalogAppRow("app.camera", R.string.app_camera_title, "com.android.camera"),
            CatalogAppRow("app.mediaeditor", R.string.app_page_mediaeditor_title, "com.miui.mediaeditor"),
            CatalogAppRow("app.creation", R.string.app_creation_title, "com.miui.creation"),
            CatalogAppRow("app.themewallpaper", R.string.app_theme_wallpaper_title, "com.android.thememanager"),
            CatalogAppRow("app.browser", R.string.app_browser_mi_title, "com.android.browser"),
            CatalogAppRow("app.fileexplorer", R.string.builtin_fileexplorer_title, "com.android.fileexplorer"),
            CatalogAppRow("app.downloads", R.string.extra_downloads_title, "com.android.providers.downloads.ui"),
            CatalogAppRow("app.music", R.string.extra_music_title, "com.miui.player"),
            CatalogAppRow("app.quicksearch", R.string.extra_quicksearch_title, "com.android.quicksearchbox"),
            CatalogAppRow("app.portal", R.string.app_content_extension_title, "com.miui.contentextension"),
            CatalogAppRow("app.voiceassist", R.string.app_voice_assist_title, "com.miui.voiceassist"),
            CatalogAppRow("app.aitranslation", R.string.extra_ai_translation_title, "com.xiaomi.aiasst.vision"),
            CatalogAppRow(KEY_IME, R.string.ime_title, "com.sohu.inputmethod.sogou.xiaomi"),
            CatalogAppRow("app.contacts", R.string.builtin_contacts_title, "com.android.contacts"),
            CatalogAppRow("app.calendar", R.string.builtin_calendar_title, "com.android.calendar"),
            CatalogAppRow("app.soundrecorder", R.string.builtin_soundrecorder_title, "com.android.soundrecorder"),
            CatalogAppRow("app.remotecontroller", R.string.app_remote_controller_title, "com.duokan.phone.remotecontroller"),
            CatalogAppRow("app.market", R.string.app_page_market_title, "com.xiaomi.market"),
            CatalogAppRow("app.gamecenter", R.string.app_game_center_title, "com.miui.securityadd"),
            CatalogAppRow("app.wallet", R.string.app_wallet_title, "com.mipay.wallet"),
            CatalogAppRow("app.health", R.string.app_health_title, "com.mi.health"),
            CatalogAppRow("app.gms", R.string.app_gms_title, "com.google.android.gms"),
            CatalogAppRow("app.community", R.string.app_community_title, "com.xiaomi.vipaccount"),
            CatalogAppRow("app.backup", R.string.app_backup_title, "com.miui.backup"),
            CatalogAppRow("app.cloudservice", R.string.app_cloudservice_title, "com.miui.cloudservice"),
            CatalogAppRow("app.huanji", R.string.app_huanji_title, "com.miui.huanji"),
            CatalogAppRow("app.guardprovider", R.string.app_page_guardprovider_title, "com.miui.guardprovider"),
            CatalogAppRow("app.trustservice", R.string.app_trustservice_title, "com.xiaomi.trustservice"),
            CatalogAppRow("app.analytics", R.string.extra_analytics_title, "com.miui.analytics"),
        ),
    ),
    CatalogHomeGroup(
        titleRes = R.string.feature_group_general_enhancements,
        rows = listOf(
            CatalogAppRow(
                pageId = KEY_APP_FONT,
                titleRes = R.string.feature_app_font,
                iconPackage = "com.android.thememanager",
                summaryRes = R.string.app_font_entry_summary,
            ),
            CatalogAppRow(KEY_TOP_BAR_BLUR, R.string.feature_top_bar_blur_short, "com.android.settings"),
            CatalogAppRow(KEY_BROWSER, R.string.link_routing_page_title, "com.android.browser"),
            CatalogAppRow("feature_system_menu", R.string.ext_page_system_menu, "android"),
        ),
    ),
    CatalogHomeGroup(
        titleRes = R.string.feature_group_experimental,
        rows = listOf(
            CatalogAppRow(KEY_ASSISTANT, R.string.feature_assistant, "com.miui.personalassistant"),
        ),
    ),
)

/** 非首页平铺、但需要保留应用详情卡与图标/包名搜索的应用入口行。 */
internal fun extraCatalogAppRows(): List<CatalogAppRow> = listOf(
    CatalogAppRow(KEY_BARRAGE, R.string.extra_barrage_title, "com.xiaomi.barrage"),
)
