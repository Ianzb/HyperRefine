package cn.ianzb.hyperrefine.ui.screen.features.catalog

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.ui.screen.features.*

internal class CatalogSectionFactory(
    private val specsByKey: Map<String, OptionSpec>,
) {
    val ccBrightnessArrow: String = PercentLocation.entryKey(PercentLocation.CC_BRIGHTNESS)
    val ccVolumeArrow: String = PercentLocation.entryKey(PercentLocation.CC_VOLUME)
    val sideVolumeArrow: String = PercentLocation.entryKey(PercentLocation.SIDE_VOLUME)

    fun spec(key: String): OptionSpec =
        specsByKey[key] ?: error("FeatureCatalog missing spec: $key")

    fun canonical(source: List<OptionSpec>): List<OptionSpec> = source.map { spec(it.key) }

    fun keySection(
        titleRes: Int,
        vararg keys: String,
        isRelatedJump: Boolean = false,
    ): CatalogSection = CatalogSection(titleRes, keys.map(::spec), isRelatedJump = isRelatedJump)

    fun componentSection(
        componentPackage: String,
        titleRes: Int,
        vararg keys: String,
    ): CatalogSection = CatalogSection(titleRes, keys.map(::spec), componentPackage)

    fun specSection(
        titleRes: Int,
        source: List<OptionSpec>,
        componentPackage: String? = null,
    ): CatalogSection = CatalogSection(titleRes, canonical(source), componentPackage)

    fun appSections(page: AppSpecPage): List<CatalogSection> =
        AppSpecs.sections(page).map { specSection(it.titleRes, it.specs) }

    fun percentDisplaySection(location: String): CatalogSection =
        keySection(
            R.string.percent_display_section,
            PercentLocation.masterKey(location),
            "${location}_font_size",
            "${location}_font_weight",
            "${location}_follow_icon",
            PercentLocation.positionKey(location),
        )

    fun systemAppGroups(): List<CatalogAppGroup> = listOf(
        CatalogAppGroup(
            R.string.system_apps_group_media,
            listOf(
                CatalogAppRow("app.camera", R.string.app_camera_title, "com.android.camera"),
                CatalogAppRow("app.mediaeditor", R.string.app_page_mediaeditor_title, "com.miui.mediaeditor"),
                CatalogAppRow("app.creation", R.string.app_creation_title, "com.miui.creation"),
                CatalogAppRow("app.screenshot", R.string.app_page_screenshot_title, "com.miui.screenshot"),
                CatalogAppRow("app.screenrecorder", R.string.app_page_screenrecorder_title, "com.miui.screenrecorder"),
            ),
        ),
        CatalogAppGroup(
            R.string.system_apps_group_tools,
            listOf(
                CatalogAppRow("app.fileexplorer", R.string.builtin_fileexplorer_title, "com.android.fileexplorer"),
                CatalogAppRow("app.downloads", R.string.extra_downloads_title, "com.android.providers.downloads.ui"),
                CatalogAppRow("app.soundrecorder", R.string.builtin_soundrecorder_title, "com.android.soundrecorder"),
                CatalogAppRow("app.calendar", R.string.builtin_calendar_title, "com.android.calendar"),
                CatalogAppRow("app.remotecontroller", R.string.app_remote_controller_title, "com.duokan.phone.remotecontroller"),
                CatalogAppRow("app.portal", R.string.app_content_extension_title, "com.miui.contentextension"),
            ),
        ),
        CatalogAppGroup(
            R.string.system_apps_group_comm,
            listOf(
                CatalogAppRow("app.phone", R.string.builtin_incall_title, "com.android.phone"),
                CatalogAppRow("app.contacts", R.string.builtin_contacts_title, "com.android.contacts"),
                CatalogAppRow("app.mms", R.string.app_page_mms_title, "com.android.mms"),
            ),
        ),
        CatalogAppGroup(
            R.string.system_apps_group_services,
            listOf(
                CatalogAppRow("app.voiceassist", R.string.app_voice_assist_title, "com.miui.voiceassist"),
                CatalogAppRow("app.aitranslation", R.string.extra_ai_translation_title, "com.xiaomi.aiasst.vision"),
                CatalogAppRow("app.quicksearch", R.string.extra_quicksearch_title, "com.android.quicksearchbox"),
            ),
        ),
        CatalogAppGroup(
            R.string.system_apps_group_life,
            listOf(
                CatalogAppRow("app.browser", R.string.app_browser_title, "com.android.browser"),
                CatalogAppRow("app.themewallpaper", R.string.app_theme_wallpaper_title, "com.android.thememanager"),
                CatalogAppRow("app.wallet", R.string.app_wallet_title, "com.mipay.wallet"),
                CatalogAppRow("app.health", R.string.app_health_title, "com.mi.health"),
                CatalogAppRow("app.community", R.string.app_community_title, "com.xiaomi.vipaccount"),
            ),
        ),
        CatalogAppGroup(
            R.string.system_apps_group_games,
            listOf(
                CatalogAppRow("app.market", R.string.app_page_market_title, "com.xiaomi.market"),
                CatalogAppRow("app.gamecenter", R.string.app_game_center_title, "com.miui.securityadd"),
                CatalogAppRow(KEY_BARRAGE, R.string.extra_barrage_title, "com.xiaomi.barrage"),
            ),
        ),
        CatalogAppGroup(
            R.string.system_apps_group_backup,
            listOf(
                CatalogAppRow("app.backup", R.string.app_backup_title, "com.miui.backup"),
                CatalogAppRow("app.cloudservice", R.string.app_cloudservice_title, "com.miui.cloudservice"),
                CatalogAppRow("app.huanji", R.string.app_huanji_title, "com.miui.huanji"),
            ),
        ),
        CatalogAppGroup(
            R.string.system_apps_group_components,
            listOf(
                CatalogAppRow("app.securitycenter", R.string.app_security_center_title, "com.miui.securitycenter"),
                CatalogAppRow("app.guardprovider", R.string.app_page_guardprovider_title, "com.miui.guardprovider"),
                CatalogAppRow("app.trustservice", R.string.app_trustservice_title, "com.xiaomi.trustservice"),
                CatalogAppRow("app.analytics", R.string.extra_analytics_title, "com.miui.analytics"),
                CatalogAppRow("app.settings", R.string.tab_settings, "com.android.settings"),
            ),
        ),
    )

}
