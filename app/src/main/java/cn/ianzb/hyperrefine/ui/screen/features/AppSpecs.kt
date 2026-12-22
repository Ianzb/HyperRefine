package cn.ianzb.hyperrefine.ui.screen.features

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.aivision.AiVisionKeys
import cn.ianzb.hyperrefine.hook.analytics.AnalyticsKeys
import cn.ianzb.hyperrefine.hook.aod.AodKeys
import cn.ianzb.hyperrefine.hook.backup.BackupKeys
import cn.ianzb.hyperrefine.hook.barrage.BarrageKeys
import cn.ianzb.hyperrefine.hook.calendar.CalendarKeys
import cn.ianzb.hyperrefine.hook.camera.CameraKeys
import cn.ianzb.hyperrefine.hook.carlink.CarLinkKeys
import cn.ianzb.hyperrefine.hook.cloudservice.CloudServiceKeys
import cn.ianzb.hyperrefine.hook.community.CommunityKeys
import cn.ianzb.hyperrefine.hook.contacts.ContactsKeys
import cn.ianzb.hyperrefine.hook.contentextension.ContentExtensionKeys
import cn.ianzb.hyperrefine.hook.creation.CreationKeys
import cn.ianzb.hyperrefine.hook.downloads.DownloadsKeys
import cn.ianzb.hyperrefine.hook.downloadsui.DownloadsUiKeys
import cn.ianzb.hyperrefine.hook.fido.FidoKeys
import cn.ianzb.hyperrefine.hook.fileexplorer.FileExplorerKeys
import cn.ianzb.hyperrefine.hook.guardprovider.GuardProviderKeys
import cn.ianzb.hyperrefine.hook.health.HealthKeys
import cn.ianzb.hyperrefine.hook.huanji.HuanjiKeys
import cn.ianzb.hyperrefine.hook.incallui.InCallKeys
import cn.ianzb.hyperrefine.hook.joyose.JoyoseKeys
import cn.ianzb.hyperrefine.hook.market.MarketKeys
import cn.ianzb.hyperrefine.hook.mediaeditor.MediaEditorKeys
import cn.ianzb.hyperrefine.hook.milink.MiLinkKeys
import cn.ianzb.hyperrefine.hook.mishare.MiShareKeys
import cn.ianzb.hyperrefine.hook.miwallpaper.MiWallpaperKeys
import cn.ianzb.hyperrefine.hook.mms.MmsKeys
import cn.ianzb.hyperrefine.hook.nfc.NfcKeys
import cn.ianzb.hyperrefine.hook.packageinstaller.B3PackageInstallerKeys
import cn.ianzb.hyperrefine.hook.packageinstaller.PackageInstallerKeys
import cn.ianzb.hyperrefine.hook.passwords.PasswordsKeys
import cn.ianzb.hyperrefine.hook.phone.PhoneKeys
import cn.ianzb.hyperrefine.hook.powerkeeper.PowerKeeperKeys
import cn.ianzb.hyperrefine.hook.quicksearch.QuickSearchKeys
import cn.ianzb.hyperrefine.hook.remotecontroller.RemoteControllerKeys
import cn.ianzb.hyperrefine.hook.screenrecorder.ScreenRecorderKeys
import cn.ianzb.hyperrefine.hook.screenshot.ScreenshotKeys
import cn.ianzb.hyperrefine.hook.securityadd.SecurityAddKeys
import cn.ianzb.hyperrefine.hook.soundrecorder.SoundRecorderKeys
import cn.ianzb.hyperrefine.hook.thememanager.ThemeManagerKeys
import cn.ianzb.hyperrefine.hook.trustservice.TrustServiceKeys
import cn.ianzb.hyperrefine.hook.updater.UpdaterKeys
import cn.ianzb.hyperrefine.hook.voicetrigger.VoiceTriggerKeys
import cn.ianzb.hyperrefine.hook.wallet.WalletKeys
import cn.ianzb.hyperrefine.hook.xmsf.XmsfKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType
import cn.ianzb.hyperrefine.ui.component.pref.HookSection

/** 配置项分组来源；页面归属与展示顺序由 [FeatureCatalog] 决定。 */
internal enum class AppSpecPage {
    Camera, MediaEditor, Screenshot, ScreenRecorder, ThemeWallpaper, CreationHealth,
    Mms, Phone, MiLink, CarLink, SharePortal, Nfc, Updater, Market, PowerKeeper,
    GuardProvider, GamePerformance, BackupCloud, SecurityAuth, RemoteCommunity,
}

internal object AppSpecs {
    fun allSpecs(): List<OptionSpec> =
        AppSpecPage.entries.flatMap { page -> sections(page).flatMap { it.specs } }.distinctBy { it.key }

    private val packageListRegex = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

    fun sections(page: AppSpecPage): List<HookSection> = when (page) {
        AppSpecPage.Camera -> listOf(
            HookSection(
                titleRes = R.string.b3_section_camera_watermark,
                specs = listOf(
                    switchSpec(
                        CameraKeys.CUSTOM_WATERMARK_ENABLE,
                        R.string.b3_camera_custom_watermark_enable,
                        R.string.b3_camera_custom_watermark_enable_summary,
                        listOf(CameraKeys.TARGET_PACKAGE),
                    ),
                    textSpec(
                        CameraKeys.CUSTOM_WATERMARK_BRAND,
                        R.string.b3_camera_custom_watermark_brand,
                        R.string.b3_camera_custom_watermark_brand_summary,
                        CameraKeys.TARGET_PACKAGE,
                        CameraKeys.CUSTOM_WATERMARK_ENABLE,
                    ),
                    textSpec(
                        CameraKeys.CUSTOM_WATERMARK_MODEL,
                        R.string.b3_camera_custom_watermark_model,
                        R.string.b3_camera_custom_watermark_model_summary,
                        CameraKeys.TARGET_PACKAGE,
                        CameraKeys.CUSTOM_WATERMARK_ENABLE,
                    ),
                    switchSpec(
                        CameraKeys.FORCE_CLOUD_WATERMARK,
                        R.string.b3_camera_force_cloud_watermark,
                        R.string.b3_camera_force_cloud_watermark_summary,
                        listOf(CameraKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.b3_section_camera_quality,
                specs = listOf(
                    switchSpec(
                        CameraKeys.UNLOCK_ULTRA_QUALITY,
                        R.string.b3_camera_unlock_ultra_quality,
                        R.string.b3_camera_unlock_ultra_quality_summary,
                        listOf(CameraKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        CameraKeys.ENABLE_LAB,
                        R.string.b3_camera_enable_lab,
                        R.string.b3_camera_enable_lab_summary,
                        listOf(CameraKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        CameraKeys.UNLOCK_EYE_TRACKING,
                        R.string.b3_camera_unlock_eye_tracking,
                        R.string.b3_camera_unlock_eye_tracking_summary,
                        listOf(CameraKeys.TARGET_PACKAGE),
                        CameraKeys.ENABLE_LAB,
                    ),
                ),
            ),
        )
        AppSpecPage.MediaEditor -> listOf(
            HookSection(
                titleRes = R.string.b3_section_mediaeditor_editing,
                specs = listOf(
                    switchSpec(
                        MediaEditorKeys.UNLOCK_AIGC,
                        R.string.b3_mediaeditor_unlock_aigc,
                        R.string.b3_mediaeditor_unlock_aigc_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        MediaEditorKeys.UNLOCK_MIN_CROP,
                        R.string.b3_mediaeditor_unlock_min_crop,
                        R.string.b3_mediaeditor_unlock_min_crop_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.b3_section_mediaeditor_watermark,
                specs = listOf(
                    switchSpec(
                        MediaEditorKeys.CUSTOM_WATERMARK_ENABLE,
                        R.string.b3_mediaeditor_custom_watermark_enable,
                        R.string.b3_mediaeditor_custom_watermark_enable_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                    ),
                    textSpec(
                        MediaEditorKeys.CUSTOM_WATERMARK_BRAND,
                        R.string.b3_mediaeditor_custom_watermark_brand,
                        R.string.b3_mediaeditor_custom_watermark_brand_summary,
                        MediaEditorKeys.TARGET_PACKAGE,
                        MediaEditorKeys.CUSTOM_WATERMARK_ENABLE,
                    ),
                    textSpec(
                        MediaEditorKeys.CUSTOM_WATERMARK_MODEL,
                        R.string.b3_mediaeditor_custom_watermark_model,
                        R.string.b3_mediaeditor_custom_watermark_model_summary,
                        MediaEditorKeys.TARGET_PACKAGE,
                        MediaEditorKeys.CUSTOM_WATERMARK_ENABLE,
                    ),
                    switchSpec(
                        MediaEditorKeys.FORCE_CLOUD_WATERMARK,
                        R.string.b3_mediaeditor_force_cloud_watermark,
                        R.string.b3_mediaeditor_force_cloud_watermark_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.b3_section_mediaeditor_frames,
                specs = listOf(
                    switchSpec(
                        MediaEditorKeys.UNLOCK_CUSTOM_FRAMES,
                        R.string.b3_mediaeditor_unlock_custom_frames,
                        R.string.b3_mediaeditor_unlock_custom_frames_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        MediaEditorKeys.FRAME_LEICA,
                        R.string.b3_mediaeditor_frame_leica,
                        R.string.b3_mediaeditor_frame_leica_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                        MediaEditorKeys.UNLOCK_CUSTOM_FRAMES,
                    ),
                    switchSpec(
                        MediaEditorKeys.FRAME_REDMI,
                        R.string.b3_mediaeditor_frame_redmi,
                        R.string.b3_mediaeditor_frame_redmi_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                        MediaEditorKeys.UNLOCK_CUSTOM_FRAMES,
                    ),
                    switchSpec(
                        MediaEditorKeys.FRAME_POCO,
                        R.string.b3_mediaeditor_frame_poco,
                        R.string.b3_mediaeditor_frame_poco_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                        MediaEditorKeys.UNLOCK_CUSTOM_FRAMES,
                    ),
                    switchSpec(
                        MediaEditorKeys.FRAME_OTHER,
                        R.string.b3_mediaeditor_frame_other,
                        R.string.b3_mediaeditor_frame_other_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                        MediaEditorKeys.UNLOCK_CUSTOM_FRAMES,
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.b3_section_mediaeditor_disney,
                specs = listOf(
                    switchSpec(
                        MediaEditorKeys.UNLOCK_DISNEY,
                        R.string.b3_mediaeditor_unlock_disney,
                        R.string.b3_mediaeditor_unlock_disney_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        MediaEditorKeys.DISNEY_MICKEY,
                        R.string.b3_mediaeditor_disney_mickey,
                        R.string.b3_mediaeditor_disney_mickey_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                        MediaEditorKeys.UNLOCK_DISNEY,
                    ),
                    switchSpec(
                        MediaEditorKeys.DISNEY_LOTSO,
                        R.string.b3_mediaeditor_disney_lotso,
                        R.string.b3_mediaeditor_disney_lotso_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                        MediaEditorKeys.UNLOCK_DISNEY,
                    ),
                    switchSpec(
                        MediaEditorKeys.DISNEY_PRINCESS,
                        R.string.b3_mediaeditor_disney_princess,
                        R.string.b3_mediaeditor_disney_princess_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                        MediaEditorKeys.UNLOCK_DISNEY,
                    ),
                ),
            ),
        )
        AppSpecPage.Screenshot -> listOf(
            HookSection(
                titleRes = R.string.b3_section_screenshot_edit,
                specs = listOf(
                    switchSpec(
                        ScreenshotKeys.REMOVE_CROP_MIN_LIMIT,
                        R.string.b3_screenshot_remove_crop_min_limit,
                        R.string.b3_screenshot_remove_crop_min_limit_summary,
                        listOf(ScreenshotKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        ScreenshotKeys.UNLOCK_CLIPBOARD_COPY,
                        R.string.b3_screenshot_unlock_clipboard_copy,
                        R.string.b3_screenshot_unlock_clipboard_copy_summary,
                        listOf(ScreenshotKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        ScreenshotKeys.UNLOCK_PRIVACY_MARKING,
                        R.string.b3_screenshot_unlock_privacy_marking,
                        R.string.b3_screenshot_unlock_privacy_marking_summary,
                        listOf(ScreenshotKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        ScreenshotKeys.KEEP_ORIGINAL_ON_EDIT,
                        R.string.b3_screenshot_keep_original_on_edit,
                        R.string.b3_screenshot_keep_original_on_edit_summary,
                        listOf(ScreenshotKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.b3_section_screenshot_save,
                specs = listOf(
                    switchSpec(
                        ScreenshotKeys.SAVE_TO_PICTURES,
                        R.string.b3_screenshot_save_to_pictures,
                        R.string.b3_screenshot_save_to_pictures_summary,
                        listOf(ScreenshotKeys.TARGET_PACKAGE),
                    ),
                    textSpec(
                        ScreenshotKeys.SHELL_DEVICE_CODE,
                        R.string.b3_screenshot_shell_device_code,
                        R.string.b3_screenshot_shell_device_code_summary,
                        ScreenshotKeys.TARGET_PACKAGE,
                    ),
                ),
            ),
        )
        AppSpecPage.ScreenRecorder -> listOf(
            HookSection(
                titleRes = R.string.b3_section_screenrecorder_quality,
                specs = listOf(
                    switchSpec(
                        ScreenRecorderKeys.EXTENDED_FPS_BITRATE,
                        R.string.b3_screenrecorder_extended_fps_bitrate,
                        R.string.b3_screenrecorder_extended_fps_bitrate_summary,
                        listOf(ScreenRecorderKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        ScreenRecorderKeys.UNLOCK_AUDIO_SOURCES,
                        R.string.b3_screenrecorder_unlock_audio_sources,
                        R.string.b3_screenrecorder_unlock_audio_sources_summary,
                        listOf(ScreenRecorderKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        ScreenRecorderKeys.SAVE_TO_MOVIES,
                        R.string.b3_screenrecorder_save_to_movies,
                        R.string.b3_screenrecorder_save_to_movies_summary,
                        listOf(ScreenRecorderKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.ThemeWallpaper -> listOf(
            HookSection(
                titleRes = R.string.b3_section_theme_cleanup,
                specs = listOf(
                    switchSpec(
                        ThemeManagerKeys.DISABLE_ADS,
                        R.string.b3_thememanager_disable_ads,
                        R.string.b3_thememanager_disable_ads_summary,
                        listOf(ThemeManagerKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        ThemeManagerKeys.ALLOW_DOWNLOAD_MORE,
                        R.string.b3_thememanager_allow_download_more,
                        R.string.b3_thememanager_allow_download_more_summary,
                        listOf(ThemeManagerKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        ThemeManagerKeys.UNLOCK_AI_WALLPAPER,
                        R.string.b3_thememanager_unlock_ai_wallpaper,
                        R.string.b3_thememanager_unlock_ai_wallpaper_summary,
                        listOf(ThemeManagerKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        ThemeManagerKeys.FORCE_VIDEO_WALLPAPER_LOOP,
                        R.string.b3_thememanager_force_video_wallpaper_loop,
                        R.string.b3_thememanager_force_video_wallpaper_loop_summary,
                        listOf(ThemeManagerKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.b3_section_wallpaper_aod,
                specs = listOf(
                    switchSpec(
                        MiWallpaperKeys.UNLOCK_SUPER_WALLPAPER,
                        R.string.b3_miwallpaper_unlock_super_wallpaper,
                        R.string.b3_miwallpaper_unlock_super_wallpaper_summary,
                        listOf(MiWallpaperKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        AodKeys.UNLOCK_AI_WALLPAPER,
                        R.string.b3_aod_unlock_ai_wallpaper,
                        R.string.b3_aod_unlock_ai_wallpaper_summary,
                        listOf(AodKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.Mms -> listOf(
            HookSection(
                specs = listOf(
                    switchSpec(
                        MmsKeys.DISABLE_AD,
                        R.string.b3_mms_disable_ad,
                        R.string.b3_mms_disable_ad_summary,
                        listOf(MmsKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        MmsKeys.OLD_DEVICE,
                        R.string.b3_mms_old_device,
                        R.string.b3_mms_old_device_summary,
                        listOf(MmsKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        MmsKeys.AUTO_COPY_VERIFICATION_CODE,
                        R.string.b3_mms_auto_copy_verification_code,
                        R.string.b3_mms_auto_copy_verification_code_summary,
                        listOf(MmsKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.Phone -> listOf(
            HookSection(
                titleRes = R.string.b3_section_phone_network,
                specs = listOf(
                    switchSpec(
                        PhoneKeys.NETWORK_MODE_MENU,
                        R.string.b3_phone_network_mode_menu,
                        R.string.b3_phone_network_mode_menu_summary,
                        listOf(PhoneKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        PhoneKeys.SMART_DUAL_SIM,
                        R.string.b3_phone_smart_dual_sim,
                        R.string.b3_phone_smart_dual_sim_summary,
                        listOf(PhoneKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        PhoneKeys.VICE_SLOT_VOLTE_DATA,
                        R.string.b3_phone_vice_slot_volte_data,
                        R.string.b3_phone_vice_slot_volte_data_summary,
                        listOf(PhoneKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.b3_section_phone_call,
                specs = listOf(
                    switchSpec(
                        PhoneKeys.UNLOCK_VOICE_LINK,
                        R.string.b3_phone_unlock_voice_link,
                        R.string.b3_phone_unlock_voice_link_summary,
                        listOf(PhoneKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.MiLink -> listOf(
            HookSection(
                titleRes = R.string.b3_section_milink_cast,
                specs = listOf(
                    switchSpec(
                        MiLinkKeys.UNLOCK_SEND_APP,
                        R.string.b3_milink_unlock_send_app,
                        R.string.b3_milink_unlock_send_app_summary,
                        listOf(MiLinkKeys.TARGET_PACKAGE, MiLinkKeys.MIRROR_PACKAGE),
                    ),
                    switchSpec(
                        MiLinkKeys.DISABLE_PC_MANAGER_CLIPBOARD_REGION_CHECK,
                        R.string.b3_milink_disable_pc_manager_clipboard_region_check,
                        R.string.b3_milink_disable_pc_manager_clipboard_region_check_summary,
                        listOf(MiLinkKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.b3_section_milink_camera,
                specs = listOf(
                    switchSpec(
                        MiLinkKeys.ALLOW_CAMERA_DEVICES,
                        R.string.b3_milink_allow_camera_devices,
                        R.string.b3_milink_allow_camera_devices_summary,
                        listOf(MiLinkKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        MiLinkKeys.BLOCK_HPPLAY_FILES,
                        R.string.b3_milink_block_hpplay_files,
                        R.string.b3_milink_block_hpplay_files_summary,
                        listOf(MiLinkKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.CarLink -> listOf(
            HookSection(
                titleRes = R.string.b3_section_carlink_apps,
                specs = listOf(
                    switchSpec(
                        CarLinkKeys.EXPERIENCE_APPS_ENABLE,
                        R.string.b3_carlink_experience_apps_enable,
                        R.string.b3_carlink_experience_apps_enable_summary,
                        listOf(CarLinkKeys.TARGET_PACKAGE),
                    ),
                    packageListSpec(
                        CarLinkKeys.EXPERIENCE_APPS_MODE_4,
                        R.string.b3_carlink_experience_apps_mode_4,
                        R.string.b3_carlink_experience_apps_mode_4_summary,
                        CarLinkKeys.TARGET_PACKAGE,
                        CarLinkKeys.EXPERIENCE_APPS_ENABLE,
                    ),
                    packageListSpec(
                        CarLinkKeys.EXPERIENCE_APPS_MODE_6,
                        R.string.b3_carlink_experience_apps_mode_6,
                        R.string.b3_carlink_experience_apps_mode_6_summary,
                        CarLinkKeys.TARGET_PACKAGE,
                        CarLinkKeys.EXPERIENCE_APPS_ENABLE,
                    ),
                    packageListSpec(
                        CarLinkKeys.EXPERIENCE_APPS_MODE_7,
                        R.string.b3_carlink_experience_apps_mode_7,
                        R.string.b3_carlink_experience_apps_mode_7_summary,
                        CarLinkKeys.TARGET_PACKAGE,
                        CarLinkKeys.EXPERIENCE_APPS_ENABLE,
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.b3_section_carlink_map,
                specs = listOf(
                    switchSpec(
                        CarLinkKeys.PREFER_PHONE_MAP,
                        R.string.b3_carlink_prefer_phone_map,
                        R.string.b3_carlink_prefer_phone_map_summary,
                        listOf(CarLinkKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.SharePortal -> listOf(
            HookSection(
                specs = listOf(
                    switchSpec(
                        MiShareKeys.NO_AUTO_TURN_OFF,
                        R.string.b3_mishare_no_auto_turn_off,
                        R.string.b3_mishare_no_auto_turn_off_summary,
                        listOf(MiShareKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        ContentExtensionKeys.DOUBLE_PRESS,
                        R.string.b3_contentextension_double_press,
                        R.string.b3_contentextension_double_press_summary,
                        listOf(ContentExtensionKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.Nfc -> listOf(
            HookSection(
                specs = listOf(
                    switchSpec(
                        NfcKeys.DISABLE_SOUND,
                        R.string.b3_nfc_disable_sound,
                        R.string.b3_nfc_disable_sound_summary,
                        listOf(NfcKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.Updater -> listOf(
            HookSection(
                titleRes = R.string.b3_section_updater_dialogs,
                specs = listOf(
                    switchSpec(
                        UpdaterKeys.REMOVE_AUTO_UPDATE_DIALOG,
                        R.string.b3_updater_remove_auto_update_dialog,
                        R.string.b3_updater_remove_auto_update_dialog_summary,
                        listOf(UpdaterKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.b3_section_updater_expert,
                specs = listOf(
                    switchSpec(
                        UpdaterKeys.DISABLE_OTA_VALIDATION,
                        R.string.b3_updater_disable_ota_validation,
                        R.string.b3_updater_disable_ota_validation_summary,
                        listOf(UpdaterKeys.TARGET_PACKAGE),
                    ),
                    textSpec(
                        UpdaterKeys.BIG_VERSION,
                        R.string.b3_updater_big_version,
                        R.string.b3_updater_big_version_summary,
                        UpdaterKeys.TARGET_PACKAGE,
                    ),
                    textSpec(
                        UpdaterKeys.XMS_VERSION,
                        R.string.b3_updater_xms_version,
                        R.string.b3_updater_xms_version_summary,
                        UpdaterKeys.TARGET_PACKAGE,
                    ),
                    textSpec(
                        UpdaterKeys.MIUI_VERSION,
                        R.string.b3_updater_miui_version,
                        R.string.b3_updater_miui_version_summary,
                        UpdaterKeys.TARGET_PACKAGE,
                    ),
                    textSpec(
                        UpdaterKeys.ANDROID_VERSION,
                        R.string.b3_updater_android_version,
                        R.string.b3_updater_android_version_summary,
                        UpdaterKeys.TARGET_PACKAGE,
                    ),
                    textSpec(
                        UpdaterKeys.DEVICE,
                        R.string.b3_updater_device,
                        R.string.b3_updater_device_summary,
                        UpdaterKeys.TARGET_PACKAGE,
                    ),
                ),
            ),
        )
        AppSpecPage.Market -> listOf(
            HookSection(
                titleRes = R.string.b3_section_market_ads,
                specs = listOf(
                    switchSpec(
                        MarketKeys.DISABLE_ADS,
                        R.string.b3_market_disable_ads,
                        R.string.b3_market_disable_ads_summary,
                        listOf(MarketKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        MarketKeys.DISABLE_PUSH_DIALOG,
                        R.string.b3_market_disable_push_dialog,
                        R.string.b3_market_disable_push_dialog_summary,
                        listOf(MarketKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.b3_section_market_privacy,
                specs = listOf(
                    switchSpec(
                        MarketKeys.DISABLE_PACKAGE_MONITOR,
                        R.string.b3_market_disable_package_monitor,
                        R.string.b3_market_disable_package_monitor_summary,
                        listOf(MarketKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.b3_section_market_security,
                specs = listOf(
                    switchSpec(
                        MarketKeys.FORCE_SECURITY_EXCELLENT,
                        R.string.b3_market_force_security_excellent,
                        R.string.b3_market_force_security_excellent_summary,
                        listOf(MarketKeys.TARGET_PACKAGE),
                    ),
                    textSpec(
                        MarketKeys.SPOOF_DEVICE,
                        R.string.b3_market_spoof_device,
                        R.string.b3_market_spoof_device_summary,
                        MarketKeys.TARGET_PACKAGE,
                    ),
                    textSpec(
                        MarketKeys.SPOOF_MODEL,
                        R.string.b3_market_spoof_model,
                        R.string.b3_market_spoof_model_summary,
                        MarketKeys.TARGET_PACKAGE,
                    ),
                    textSpec(
                        MarketKeys.SPOOF_MANUFACTURER,
                        R.string.b3_market_spoof_manufacturer,
                        R.string.b3_market_spoof_manufacturer_summary,
                        MarketKeys.TARGET_PACKAGE,
                    ),
                ),
            ),
        )
        AppSpecPage.CreationHealth -> listOf(
            HookSection(
                titleRes = R.string.b3_section_creation,
                specs = listOf(
                    switchSpec(
                        CreationKeys.UNLOCK_PHONE,
                        R.string.b3_creation_unlock_phone,
                        R.string.b3_creation_unlock_phone_summary,
                        listOf(CreationKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.b3_section_health,
                specs = listOf(
                    switchSpec(
                        HealthKeys.DISABLE_SPLASH_AD,
                        R.string.b3_health_disable_splash_ad,
                        R.string.b3_health_disable_splash_ad_summary,
                        listOf(HealthKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        HealthKeys.FOCUS_NOTIFY_ALL_APPS,
                        R.string.b3_health_focus_notify_all_apps,
                        R.string.b3_health_focus_notify_all_apps_summary,
                        listOf(HealthKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.PowerKeeper -> listOf(
            HookSection(
                titleRes = R.string.b3_section_powerkeeper_refresh,
                specs = listOf(
                    switchSpec(
                        PowerKeeperKeys.CUSTOM_REFRESH_RATE,
                        R.string.b3_powerkeeper_custom_refresh_rate,
                        R.string.b3_powerkeeper_custom_refresh_rate_summary,
                        listOf(PowerKeeperKeys.TARGET_PACKAGE),
                    ),
                    packageListSpec(
                        PowerKeeperKeys.CUSTOM_REFRESH_RATE_APPS,
                        R.string.b3_powerkeeper_custom_refresh_rate_apps,
                        R.string.b3_powerkeeper_custom_refresh_rate_apps_summary,
                        PowerKeeperKeys.TARGET_PACKAGE,
                        PowerKeeperKeys.CUSTOM_REFRESH_RATE,
                    ),
                    switchSpec(
                        PowerKeeperKeys.LOCK_MAX_FPS,
                        R.string.b3_powerkeeper_lock_max_fps,
                        R.string.b3_powerkeeper_lock_max_fps_summary,
                        listOf(PowerKeeperKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        PowerKeeperKeys.DISABLE_GET_DISPLAY_CTRL_CODE,
                        R.string.b3_powerkeeper_disable_get_display_ctrl_code,
                        R.string.b3_powerkeeper_disable_get_display_ctrl_code_summary,
                        listOf(PowerKeeperKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.b3_section_powerkeeper_background,
                specs = listOf(
                    switchSpec(
                        PowerKeeperKeys.DONT_KILL_APPS,
                        R.string.b3_powerkeeper_dont_kill_apps,
                        R.string.b3_powerkeeper_dont_kill_apps_summary,
                        listOf(PowerKeeperKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        PowerKeeperKeys.PREVENT_BATTERY_WHITELIST,
                        R.string.b3_powerkeeper_prevent_battery_whitelist,
                        R.string.b3_powerkeeper_prevent_battery_whitelist_summary,
                        listOf(PowerKeeperKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.GuardProvider -> listOf(
            HookSection(
                specs = listOf(
                    switchSpec(
                        GuardProviderKeys.DISABLE_ENV_CHECK,
                        R.string.b3_guardprovider_disable_env_check,
                        R.string.b3_guardprovider_disable_env_check_summary,
                        listOf(GuardProviderKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        GuardProviderKeys.BLOCK_APP_LIST_UPLOAD,
                        R.string.b3_guardprovider_block_app_list_upload,
                        R.string.b3_guardprovider_block_app_list_upload_summary,
                        listOf(GuardProviderKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.GamePerformance -> listOf(
            HookSection(
                specs = listOf(
                    switchSpec(
                        JoyoseKeys.DISABLE_CLOUD_CONTROL,
                        R.string.b3_joyose_disable_cloud_control,
                        R.string.b3_joyose_disable_cloud_control_summary,
                        listOf(JoyoseKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        JoyoseKeys.ENABLE_GPU_TUNER,
                        R.string.b3_joyose_enable_gpu_tuner,
                        R.string.b3_joyose_enable_gpu_tuner_summary,
                        listOf(JoyoseKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.BackupCloud -> listOf(
            HookSection(
                titleRes = R.string.b3_section_backup_cloud,
                specs = listOf(
                    switchSpec(
                        BackupKeys.UNLOCK_BROKEN_SCREEN_BACKUP,
                        R.string.b3_backup_unlock_broken_screen_backup,
                        R.string.b3_backup_unlock_broken_screen_backup_summary,
                        listOf(BackupKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        CloudServiceKeys.COMPLETE_APP_DATA_SYNC,
                        R.string.b3_cloudservice_complete_app_data_sync,
                        R.string.b3_cloudservice_complete_app_data_sync_summary,
                        listOf(CloudServiceKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.b3_section_migration,
                specs = listOf(
                    switchSpec(
                        HuanjiKeys.ALLOW_MOVE_ALL_APPS,
                        R.string.b3_huanji_allow_move_all_apps,
                        R.string.b3_huanji_allow_move_all_apps_summary,
                        listOf(HuanjiKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.SecurityAuth -> listOf(
            HookSection(
                titleRes = R.string.b3_section_passwords,
                specs = listOf(
                    switchSpec(
                        PasswordsKeys.TOTP_SYNC,
                        R.string.b3_passwords_totp_sync,
                        R.string.b3_passwords_totp_sync_summary,
                        listOf(PasswordsKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.b3_section_fido,
                specs = listOf(
                    switchSpec(
                        FidoKeys.UNLOCK_PASSKEYS,
                        R.string.b3_fido_unlock_passkeys,
                        R.string.b3_fido_unlock_passkeys_summary,
                        listOf(FidoKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.b3_section_xmsf,
                specs = listOf(
                    switchSpec(
                        XmsfKeys.UNLOCK_FOCUS_AUTH_WHITELIST,
                        R.string.b3_xmsf_unlock_focus_auth_whitelist,
                        R.string.b3_xmsf_unlock_focus_auth_whitelist_summary,
                        listOf(XmsfKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.b3_section_trustservice,
                specs = listOf(
                    switchSpec(
                        TrustServiceKeys.DISABLE_MRM,
                        R.string.b3_trustservice_disable_mrm,
                        R.string.b3_trustservice_disable_mrm_summary,
                        listOf(TrustServiceKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.RemoteCommunity -> listOf(
            HookSection(
                titleRes = R.string.b3_section_remotecontroller,
                specs = listOf(
                    switchSpec(
                        RemoteControllerKeys.DISABLE_ADS,
                        R.string.b3_remotecontroller_disable_ads,
                        R.string.b3_remotecontroller_disable_ads_summary,
                        listOf(RemoteControllerKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.b3_section_community,
                specs = listOf(
                    textSpec(
                        CommunityKeys.SPOOF_MODEL,
                        R.string.b3_community_spoof_model,
                        R.string.b3_community_spoof_model_summary,
                        CommunityKeys.TARGET_PACKAGE,
                    ),
                    textSpec(
                        CommunityKeys.SPOOF_DEVICE,
                        R.string.b3_community_spoof_device,
                        R.string.b3_community_spoof_device_summary,
                        CommunityKeys.TARGET_PACKAGE,
                    ),
                    textSpec(
                        CommunityKeys.SPOOF_MANUFACTURER,
                        R.string.b3_community_spoof_manufacturer,
                        R.string.b3_community_spoof_manufacturer_summary,
                        CommunityKeys.TARGET_PACKAGE,
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.b3_section_securityadd,
                specs = listOf(
                    switchSpec(
                        SecurityAddKeys.DISABLE_GAME_ADS,
                        R.string.b3_securityadd_disable_game_ads,
                        R.string.b3_securityadd_disable_game_ads_summary,
                        listOf(SecurityAddKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        else -> emptyList()
    }


    private fun switchSpec(
        key: String,
        titleRes: Int,
        summaryRes: Int,
        targetPackages: List<String>,
        dependsOn: String? = null,
    ): OptionSpec = OptionSpec(
        key = key,
        type = OptionType.SWITCH,
        titleRes = titleRes,
        summaryRes = summaryRes,
        defaultBoolean = false,
        targetPackages = targetPackages,
        showStatus = true,
        dependsOn = dependsOn,
    )

    private fun textSpec(
        key: String,
        titleRes: Int,
        summaryRes: Int,
        targetPackage: String,
        dependsOn: String? = null,
    ): OptionSpec = OptionSpec(
        key = key,
        type = OptionType.TEXT,
        titleRes = titleRes,
        summaryRes = summaryRes,
        defaultString = "",
        targetPackages = listOf(targetPackage),
        dependsOn = dependsOn,
    )

    private fun packageListSpec(
        key: String,
        titleRes: Int,
        summaryRes: Int,
        targetPackage: String,
        dependsOn: String? = null,
    ): OptionSpec = OptionSpec(
        key = key,
        type = OptionType.PACKAGE_LIST,
        titleRes = titleRes,
        summaryRes = summaryRes,
        defaultString = "",
        targetPackages = listOf(targetPackage),
        showStatus = false,
        dependsOn = dependsOn,
        textValidator = ::isValidPackageList,
    )

    private fun isValidPackageList(value: String): Boolean {
        if (value.isBlank()) return true
        return value.split(Regex("[,\\s;，；]+"))
            .filter { it.isNotBlank() }
            .all { packageListRegex.matches(it) }
    }
}
