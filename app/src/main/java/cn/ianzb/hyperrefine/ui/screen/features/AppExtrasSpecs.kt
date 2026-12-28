package cn.ianzb.hyperrefine.ui.screen.features

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.aivision.AiVisionKeys
import cn.ianzb.hyperrefine.hook.analytics.AnalyticsKeys
import cn.ianzb.hyperrefine.hook.barrage.BarrageKeys
import cn.ianzb.hyperrefine.hook.calendar.CalendarKeys
import cn.ianzb.hyperrefine.hook.contacts.ContactsKeys
import cn.ianzb.hyperrefine.hook.downloads.DownloadsKeys
import cn.ianzb.hyperrefine.hook.downloadsui.DownloadsUiKeys
import cn.ianzb.hyperrefine.hook.fileexplorer.FileExplorerKeys
import cn.ianzb.hyperrefine.hook.gms.GmsUnlockKeys
import cn.ianzb.hyperrefine.hook.incallui.InCallKeys
import cn.ianzb.hyperrefine.hook.mms.MmsKeys
import cn.ianzb.hyperrefine.hook.music.MusicKeys
import cn.ianzb.hyperrefine.hook.packageinstaller.PackageInstallerAdditionalKeys
import cn.ianzb.hyperrefine.hook.packageinstaller.PackageInstallerKeys
import cn.ianzb.hyperrefine.hook.quicksearch.QuickSearchKeys
import cn.ianzb.hyperrefine.hook.soundrecorder.SoundRecorderKeys
import cn.ianzb.hyperrefine.hook.voicetrigger.VoiceTriggerKeys
import cn.ianzb.hyperrefine.hook.wallet.WalletKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType
import cn.ianzb.hyperrefine.ui.component.pref.HookSection

internal object AppExtrasSpecs {
    fun soundRecorderSpecs(): List<OptionSpec> = listOf(
        switchSpec(SoundRecorderKeys.UNLOCK_RECORDING_SCENE, R.string.soundrecorder_unlock_recording_scene, R.string.soundrecorder_unlock_recording_scene_summary, SoundRecorderKeys.TARGET_PACKAGE),
    )

    fun fileExplorerSpecs(): List<OptionSpec> = listOf(
        switchSpec(FileExplorerKeys.NAME_SELECTABLE, R.string.fileexplorer_name_selectable, R.string.fileexplorer_name_selectable_summary, FileExplorerKeys.TARGET_PACKAGE),
        switchSpec(FileExplorerKeys.NAME_SINGLE_LINE, R.string.fileexplorer_name_single_line, R.string.fileexplorer_name_single_line_summary, FileExplorerKeys.TARGET_PACKAGE),
    )

    fun inCallSpecs(): List<OptionSpec> = listOf(
        switchSpec(InCallKeys.HIDE_VIDEO_CRBT, R.string.incallui_hide_video_crbt, R.string.incallui_hide_video_crbt_summary, InCallKeys.TARGET_PACKAGE),
        switchSpec(InCallKeys.ANSWER_IN_HEAD_UP, R.string.incallui_answer_in_head_up, R.string.incallui_answer_in_head_up_summary, InCallKeys.TARGET_PACKAGE),
    )

    fun calendarSpecs(): List<OptionSpec> = listOf(
        switchSpec(CalendarKeys.UNLOCK_SUBSCRIPTION, R.string.calendar_unlock_subscription, R.string.calendar_unlock_subscription_summary, CalendarKeys.TARGET_PACKAGE),
    )

    fun walletSpecs(): List<OptionSpec> = listOf(
        switchSpec(WalletKeys.DISABLE_SPLASH_AD, R.string.wallet_disable_splash_ad, R.string.wallet_disable_splash_ad_summary, WalletKeys.TARGET_PACKAGE),
    )

    fun gmsSpecs(): List<OptionSpec> = listOf(
        switchSpec(GmsUnlockKeys.UNLOCK_FEATURES, R.string.app_gms_unlock_features, R.string.app_gms_unlock_features_summary, GmsUnlockKeys.TARGET_PACKAGE),
    )

    fun contactsSpecs(): List<OptionSpec> = listOf(
        switchSpec(ContactsKeys.BLOCK_BUSINESS_HALL_ADS, R.string.contacts_block_business_hall_ads, R.string.contacts_block_business_hall_ads_summary, ContactsKeys.TARGET_PACKAGE),
    )

    fun quickSearchSpecs(): List<OptionSpec> = listOf(
        switchSpec(QuickSearchKeys.OPEN_IN_DEFAULT_BROWSER, R.string.quicksearch_open_in_default_browser, R.string.quicksearch_open_in_default_browser_summary, QuickSearchKeys.TARGET_PACKAGE),
    )

    fun barrageSpecs(): List<OptionSpec> = listOf(
        switchSpec(BarrageKeys.ALLOW_ALL_APPS, R.string.barrage_allow_all_apps, R.string.barrage_allow_all_apps_summary, BarrageKeys.TARGET_PACKAGE),
        switchSpec(BarrageKeys.GLOBAL_ENABLE, R.string.barrage_global_enable, R.string.barrage_global_enable_summary, BarrageKeys.TARGET_PACKAGE),
        switchSpec(BarrageKeys.NOT_TOUCHABLE, R.string.barrage_not_touchable, R.string.barrage_not_touchable_summary, BarrageKeys.TARGET_PACKAGE),
        OptionSpec(
            key = BarrageKeys.CUSTOM_LENGTH,
            type = OptionType.SLIDER,
            titleRes = R.string.barrage_custom_barrage_length,
            summaryRes = R.string.barrage_custom_barrage_length_summary,
            sliderValueLabelRes = R.string.barrage_custom_barrage_length,
            defaultFloat = BarrageKeys.DEFAULT_LENGTH.toFloat(),
            sliderMin = BarrageKeys.MIN_LENGTH.toFloat(),
            sliderMax = BarrageKeys.MAX_LENGTH.toFloat(),
            sliderStep = 1f,
            sliderDecimals = 0,
            targetPackages = listOf(BarrageKeys.TARGET_PACKAGE),
        ),
    )

    fun downloadsSpecs(): List<OptionSpec> = listOf(
        switchSpec(DownloadsKeys.BLOCK_XL_DOWNLOAD, R.string.downloads_block_xldownload, R.string.downloads_block_xldownload_summary, DownloadsKeys.TARGET_PACKAGE),
        switchSpec(DownloadsUiKeys.SHOW_FULL_LINK, R.string.downloads_show_full_link, R.string.downloads_show_full_link_summary, DownloadsUiKeys.TARGET_PACKAGE),
        switchSpec(DownloadsUiKeys.HIDE_XL, R.string.downloads_hide_xl, R.string.downloads_hide_xl_summary, DownloadsUiKeys.TARGET_PACKAGE),
    )

    fun musicSpecs(): List<OptionSpec> = listOf(
        switchSpec(MusicKeys.AD_BLOCKER, R.string.app_music_disable_ads, R.string.app_music_disable_ads_summary, MusicKeys.TARGET_PACKAGE),
        switchSpec(MusicKeys.SKIP_SPLASH, R.string.app_music_skip_splash, R.string.app_music_skip_splash_summary, MusicKeys.TARGET_PACKAGE),
        switchSpec(MusicKeys.BLOCK_UPDATE, R.string.app_music_block_update, R.string.app_music_block_update_summary, MusicKeys.TARGET_PACKAGE),
        switchSpec(MusicKeys.HIDE_TAB_LONG_AUDIO, R.string.app_music_hide_tab_long_audio, R.string.app_music_hide_tab_long_audio_summary, MusicKeys.TARGET_PACKAGE),
        switchSpec(MusicKeys.HIDE_TAB_QUICK_PLAY, R.string.app_music_hide_tab_quick_play, R.string.app_music_hide_tab_quick_play_summary, MusicKeys.TARGET_PACKAGE),
        switchSpec(MusicKeys.HIDE_TAB_FREE_MODE, R.string.app_music_hide_tab_free_mode, R.string.app_music_hide_tab_free_mode_summary, MusicKeys.TARGET_PACKAGE),
        switchSpec(MusicKeys.HIDE_MY_BANNER, R.string.app_music_hide_my_banner, R.string.app_music_hide_my_banner_summary, MusicKeys.TARGET_PACKAGE),
        switchSpec(MusicKeys.HIDE_MY_REC_PLAYLIST, R.string.app_music_hide_my_rec_playlist, R.string.app_music_hide_my_rec_playlist_summary, MusicKeys.TARGET_PACKAGE),
        switchSpec(MusicKeys.HIDE_FAV_NUM, R.string.app_music_hide_fav_num, R.string.app_music_hide_fav_num_summary, MusicKeys.TARGET_PACKAGE),
        switchSpec(MusicKeys.HIDE_LISTEN_COUNT, R.string.app_music_hide_listen_count, R.string.app_music_hide_listen_count_summary, MusicKeys.TARGET_PACKAGE),
    )

    fun aiTranslationSpecs(): List<OptionSpec> = listOf(
        switchSpec(AiVisionKeys.FORCE_CAPTIONS, R.string.ai_vision_force_captions, R.string.ai_vision_force_captions_summary, AiVisionKeys.TARGET_PACKAGE),
        switchSpec(AiVisionKeys.UNLOCK_SPLIT_TRANSLATION, R.string.ai_vision_unlock_split_translation, R.string.ai_vision_unlock_split_translation_summary, AiVisionKeys.TARGET_PACKAGE),
    )

    fun voiceTriggerSpecs(): List<OptionSpec> = listOf(
        switchSpec(VoiceTriggerKeys.BYPASS_LEGAL_CHECK, R.string.voicetrigger_bypass_legal_check, R.string.voicetrigger_bypass_legal_check_summary, VoiceTriggerKeys.TARGET_PACKAGE),
        OptionSpec(
            key = VoiceTriggerKeys.ACCURACY_PERCENT,
            type = OptionType.SLIDER,
            titleRes = R.string.voicetrigger_accuracy_percent,
            summaryRes = R.string.voicetrigger_accuracy_percent_summary,
            sliderValueLabelRes = R.string.voicetrigger_accuracy_percent,
            defaultFloat = VoiceTriggerKeys.DEFAULT_ACCURACY.toFloat(),
            sliderMin = VoiceTriggerKeys.MIN_ACCURACY.toFloat(),
            sliderMax = VoiceTriggerKeys.MAX_ACCURACY.toFloat(),
            sliderStep = 1f,
            sliderDecimals = 0,
            targetPackages = listOf(VoiceTriggerKeys.TARGET_PACKAGE),
            dependsOn = VoiceTriggerKeys.BYPASS_LEGAL_CHECK,
        ),
    )

    fun analyticsSpecs(): List<OptionSpec> = listOf(
        switchSpec(AnalyticsKeys.BLOCK_UPLOAD, R.string.analytics_block_upload, R.string.analytics_block_upload_summary, AnalyticsKeys.TARGET_PACKAGE),
    )

    fun installerSections(): List<HookSection> = listOf(
        HookSection(
            titleRes = R.string.installer_section_interface,
            specs = listOf(
                installerSwitch(PackageInstallerAdditionalKeys.MORE_APK_INFO, R.string.app_packageinstaller_more_apk_info, R.string.app_packageinstaller_more_apk_info_summary),
                installerSwitch(PackageInstallerAdditionalKeys.REMOVE_ELEMENT, R.string.app_packageinstaller_remove_element, R.string.app_packageinstaller_remove_element_summary),
                installerSwitch(PackageInstallerKeys.DISABLE_ADS, R.string.packageinstaller_disable_ads, R.string.packageinstaller_disable_ads_summary),
                installerSwitch(PackageInstallerAdditionalKeys.HIDE_STORE_REVIEW, R.string.app_packageinstaller_hide_store_review, R.string.app_packageinstaller_hide_store_review_summary),
                installerSwitch(PackageInstallerAdditionalKeys.DISABLE_ICP_HINT, R.string.app_packageinstaller_disable_icp_hint, R.string.app_packageinstaller_disable_icp_hint_summary),
            ),
        ),
        HookSection(
            titleRes = R.string.installer_section_behavior,
            specs = listOf(
                installerSwitch(PackageInstallerKeys.DISABLE_RISK, R.string.packageinstaller_disable_risk, R.string.packageinstaller_disable_risk_summary),
                installerSwitch(PackageInstallerKeys.DISABLE_FREQUENT_CHECK, R.string.packageinstaller_disable_frequent_check, R.string.packageinstaller_disable_frequent_check_summary),
                installerSwitch(PackageInstallerAdditionalKeys.DISGUISE_NO_NETWORK, R.string.app_packageinstaller_disguise_no_network, R.string.app_packageinstaller_disguise_no_network_summary),
                installerSwitch(PackageInstallerAdditionalKeys.ALLOW_SYSTEM_APP, R.string.app_packageinstaller_allow_system_app, R.string.app_packageinstaller_allow_system_app_summary),
            ),
        ),
        HookSection(
            titleRes = R.string.installer_section_privacy,
            specs = listOf(
                installerSwitch(PackageInstallerKeys.BLOCK_CLOUD, R.string.packageinstaller_block_cloud, R.string.packageinstaller_block_cloud_summary),
                installerSwitch(PackageInstallerKeys.DISABLE_GUARD, R.string.packageinstaller_disable_guard, R.string.packageinstaller_disable_guard_summary),
                installerSwitch(PackageInstallerKeys.BLOCK_UPLOAD, R.string.packageinstaller_block_upload, R.string.packageinstaller_block_upload_summary),
            ),
        ),
        HookSection(
            titleRes = R.string.installer_section_source,
            specs = listOf(
                OptionSpec(
                    key = PackageInstallerAdditionalKeys.CUSTOM_INSTALL_SOURCE,
                    type = OptionType.DROPDOWN,
                    titleRes = R.string.app_packageinstaller_custom_install_source,
                    summaryRes = R.string.app_packageinstaller_custom_install_source_summary,
                    defaultString = "0",
                    entryResIds = listOf(
                        R.string.app_packageinstaller_install_source_opt_0,
                        R.string.app_packageinstaller_install_source_opt_1,
                        R.string.app_packageinstaller_install_source_opt_2,
                        R.string.app_packageinstaller_install_source_opt_3,
                    ),
                    entryValues = listOf("0", "1", "2", "3"),
                    targetPackages = listOf(PackageInstallerKeys.PACKAGE_NAME),
                    showStatus = true,
                ),
                OptionSpec(
                    key = PackageInstallerAdditionalKeys.INSTALL_SOURCE_PKG,
                    type = OptionType.TEXT,
                    titleRes = R.string.app_packageinstaller_install_source_pkg,
                    summaryRes = R.string.app_packageinstaller_install_source_pkg_summary,
                    targetPackages = listOf(PackageInstallerKeys.PACKAGE_NAME),
                    dependsOn = PackageInstallerAdditionalKeys.CUSTOM_INSTALL_SOURCE,
                    dependsOnValues = setOf("3"),
                ),
            ),
        ),
    )

    fun installerSpecs(): List<OptionSpec> = installerSections().flatMap { it.specs }

    private fun switchSpec(key: String, titleRes: Int, summaryRes: Int, targetPackage: String): OptionSpec = OptionSpec(
        key = key,
        type = OptionType.SWITCH,
        titleRes = titleRes,
        summaryRes = summaryRes,
        defaultBoolean = false,
        targetPackages = listOf(targetPackage),
        showStatus = true,
    )

    private fun installerSwitch(key: String, titleRes: Int, summaryRes: Int): OptionSpec = OptionSpec(
        key = key,
        type = OptionType.SWITCH,
        titleRes = titleRes,
        summaryRes = summaryRes,
        defaultBoolean = false,
        targetPackages = listOf(PackageInstallerKeys.PACKAGE_NAME),
        showStatus = true,
    )
}
