package cn.ianzb.hyperrefine.ui.screen.features

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.aivision.AiVisionKeys
import cn.ianzb.hyperrefine.hook.analytics.AnalyticsKeys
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
import cn.ianzb.hyperrefine.hook.mms.MmsKeys
import cn.ianzb.hyperrefine.hook.nfc.NfcKeys
import cn.ianzb.hyperrefine.hook.packageinstaller.PackageInstallerAdditionalKeys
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
import cn.ianzb.hyperrefine.hook.systemserver.SystemServerExtraKeys
import cn.ianzb.hyperrefine.hook.thememanager.ThemeManagerKeys
import cn.ianzb.hyperrefine.hook.trustservice.TrustServiceKeys
import cn.ianzb.hyperrefine.hook.updater.UpdaterKeys
import cn.ianzb.hyperrefine.hook.voiceassist.VoiceAssistKeys
import cn.ianzb.hyperrefine.hook.voicetrigger.VoiceTriggerKeys
import cn.ianzb.hyperrefine.hook.wallet.WalletKeys
import cn.ianzb.hyperrefine.hook.xmsf.XmsfKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType
import cn.ianzb.hyperrefine.ui.component.pref.HookSection

internal const val KEY_MARKET_HIDE_TABS = "market_hide_tabs_group"

/** 独立应用功能域；页面归属与展示顺序由 [FeatureCatalog] 决定。 */
internal enum class AppSpecPage {
    Camera, MediaEditor, Screenshot, ScreenRecorder,
    ThemeManager, Creation, Health, Mms,
    PhoneNetwork, DualSim, PhoneCall,
    MiLinkApp, MiLinkDevice, MiLinkClipboard,
    CarLink, MiShare, Portal, Nfc,
    UpdaterBasic, UpdaterAdvanced,
    MarketAds, MarketNotification, MarketTabs, MarketPrivacy, MarketSecurity, MarketDevice,
    PowerKeeperDisplay, PowerKeeperBackground,
    GuardProvider, GamePerformance,
    Backup, CloudService, Huanji,
    Passwords, Fido, Xmsf, TrustService,
    RemoteController, Community, SecurityAdd,
}

internal object AppSpecs {
    fun allSpecs(): List<OptionSpec> =
        AppSpecPage.entries.flatMap { page -> sections(page).flatMap { it.specs } }.distinctBy { it.key }

    private val packageListRegex = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

    fun sections(page: AppSpecPage): List<HookSection> = when (page) {
        AppSpecPage.Camera -> listOf(
            HookSection(
                titleRes = R.string.app_section_camera_palette,
                specs = listOf(
                    switchSpec(
                        CameraKeys.PALETTE_CAMERA,
                        R.string.app_camera_palette_camera,
                        R.string.app_camera_palette_camera_summary,
                        listOf(CameraKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.app_section_camera_leica,
                specs = listOf(
                    switchSpec(
                        CameraKeys.CAMERA_LEICA_UI,
                        R.string.app_camera_leica_ui,
                        R.string.app_camera_leica_ui_summary,
                        listOf(CameraKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        CameraKeys.CAMERA_LEICA_VIBRANT,
                        R.string.app_camera_leica_vibrant,
                        R.string.app_camera_leica_vibrant_summary,
                        listOf(CameraKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.app_section_camera_legendary,
                specs = listOf(
                    switchSpec(
                        CameraKeys.CAMERA_LEGENDARY_MOMENT,
                        R.string.app_camera_legendary_moment,
                        R.string.app_camera_legendary_moment_summary,
                        listOf(CameraKeys.TARGET_PACKAGE, MediaEditorKeys.TARGET_PACKAGE),
                    ),
                    OptionSpec(
                        key = CameraKeys.M10R_DOWNLOAD,
                        type = OptionType.ARROW,
                        titleRes = R.string.m10r_download,
                        summaryRes = R.string.m10r_download_desc,
                        targetPackages = listOf(CameraKeys.TARGET_PACKAGE),
                        dependsOn = CameraKeys.CAMERA_LEGENDARY_MOMENT,
                    ),
                    OptionSpec(
                        key = CameraKeys.M10R_UNINSTALL,
                        type = OptionType.ARROW,
                        titleRes = R.string.m10r_uninstall,
                        targetPackages = listOf(CameraKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.app_section_camera_watermark,
                specs = listOf(
                    switchSpec(
                        CameraKeys.CAMERA_WATERMARK_UNLOCK,
                        R.string.app_camera_watermark_unlock,
                        R.string.app_camera_watermark_unlock_summary,
                        listOf(CameraKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        CameraKeys.CUSTOM_WATERMARK_ENABLE,
                        R.string.app_camera_custom_watermark_enable,
                        R.string.app_camera_custom_watermark_enable_summary,
                        listOf(CameraKeys.TARGET_PACKAGE),
                    ),
                    textSpec(
                        CameraKeys.CUSTOM_WATERMARK_BRAND,
                        R.string.app_camera_custom_watermark_brand,
                        R.string.app_camera_custom_watermark_brand_summary,
                        CameraKeys.TARGET_PACKAGE,
                        CameraKeys.CUSTOM_WATERMARK_ENABLE,
                    ),
                    textSpec(
                        CameraKeys.CUSTOM_WATERMARK_MODEL,
                        R.string.app_camera_custom_watermark_model,
                        R.string.app_camera_custom_watermark_model_summary,
                        CameraKeys.TARGET_PACKAGE,
                        CameraKeys.CUSTOM_WATERMARK_ENABLE,
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.app_section_camera_enhance,
                specs = listOf(
                    switchSpec(
                        CameraKeys.CAMERA_HIDE_COMPOSITION_GUIDE,
                        R.string.app_camera_hide_composition_guide,
                        R.string.app_camera_hide_composition_guide_summary,
                        listOf(CameraKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        CameraKeys.CAMERA_MODE_EDIT_UNLOCK,
                        R.string.app_camera_mode_edit_unlock,
                        R.string.app_camera_mode_edit_unlock_summary,
                        listOf(CameraKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.app_section_camera_advanced,
                specs = listOf(
                    switchSpec(
                        CameraKeys.UNLOCK_ULTRA_QUALITY,
                        R.string.app_camera_unlock_ultra_quality,
                        R.string.app_camera_unlock_ultra_quality_summary,
                        listOf(CameraKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        CameraKeys.ENABLE_LAB,
                        R.string.app_camera_enable_lab,
                        R.string.app_camera_enable_lab_summary,
                        listOf(CameraKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        CameraKeys.UNLOCK_EYE_TRACKING,
                        R.string.app_camera_unlock_eye_tracking,
                        R.string.app_camera_unlock_eye_tracking_summary,
                        listOf(CameraKeys.TARGET_PACKAGE),
                        CameraKeys.ENABLE_LAB,
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.app_section_camera_hidden_mode,
                specs = listOf(
                    cameraModeSwitch(
                        CameraKeys.UNLOCK_MODE_AI_WATERMARK,
                        R.string.app_camera_unlock_mode_ai_watermark,
                        R.string.app_camera_unlock_mode_ai_watermark_summary,
                    ),
                    cameraModeSwitch(
                        CameraKeys.UNLOCK_MODE_NIGHT,
                        R.string.app_camera_unlock_mode_night,
                        R.string.app_camera_unlock_mode_night_summary,
                    ),
                    cameraModeSwitch(
                        CameraKeys.UNLOCK_MODE_MOON,
                        R.string.app_camera_unlock_mode_moon,
                        R.string.app_camera_unlock_mode_moon_summary,
                    ),
                    cameraModeSwitch(
                        CameraKeys.UNLOCK_MODE_STREET,
                        R.string.app_camera_unlock_mode_street,
                        R.string.app_camera_unlock_mode_street_summary,
                    ),
                    cameraModeSwitch(
                        CameraKeys.UNLOCK_MODE_CINEMATIC,
                        R.string.app_camera_unlock_mode_cinematic,
                        R.string.app_camera_unlock_mode_cinematic_summary,
                    ),
                    cameraModeSwitch(
                        CameraKeys.UNLOCK_MODE_POLAROID,
                        R.string.app_camera_unlock_mode_polaroid,
                        R.string.app_camera_unlock_mode_polaroid_summary,
                    ),
                    cameraModeSwitch(
                        CameraKeys.UNLOCK_MODE_PIXEL,
                        R.string.app_camera_unlock_mode_pixel,
                        R.string.app_camera_unlock_mode_pixel_summary,
                    ),
                    cameraModeSwitch(
                        CameraKeys.UNLOCK_MODE_DOC,
                        R.string.app_camera_unlock_mode_doc,
                        R.string.app_camera_unlock_mode_doc_summary,
                    ),
                    cameraModeSwitch(
                        CameraKeys.UNLOCK_MODE_CLONE,
                        R.string.app_camera_unlock_mode_clone,
                        R.string.app_camera_unlock_mode_clone_summary,
                    ),
                    cameraModeSwitch(
                        CameraKeys.UNLOCK_MODE_ID_PHOTO,
                        R.string.app_camera_unlock_mode_id_photo,
                        R.string.app_camera_unlock_mode_id_photo_summary,
                    ),
                ),
            ),
        )
        AppSpecPage.MediaEditor -> listOf(
            HookSection(
                titleRes = R.string.app_section_mediaeditor_palette,
                specs = listOf(
                    switchSpec(
                        MediaEditorKeys.PALETTE_EDITOR,
                        R.string.app_mediaeditor_palette_editor,
                        R.string.app_mediaeditor_palette_editor_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.app_section_mediaeditor_m3,
                specs = listOf(
                    OptionSpec(
                        key = MediaEditorKeys.MONOPAN_TEST,
                        type = OptionType.ARROW,
                        titleRes = R.string.app_mediaeditor_monopan_test,
                        summaryRes = R.string.app_mediaeditor_monopan_test_summary,
                        targetPackages = listOf(MediaEditorKeys.TARGET_PACKAGE),
                    ),
                    OptionSpec(
                        key = MediaEditorKeys.MONOPAN_RENDER,
                        type = OptionType.ARROW,
                        titleRes = R.string.app_mediaeditor_monopan_render,
                        summaryRes = R.string.app_mediaeditor_monopan_render_summary,
                        targetPackages = listOf(MediaEditorKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.app_section_mediaeditor_editing,
                specs = listOf(
                    switchSpec(
                        MediaEditorKeys.UNLOCK_AIGC,
                        R.string.app_mediaeditor_unlock_aigc,
                        R.string.app_mediaeditor_unlock_aigc_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        MediaEditorKeys.UNLOCK_MIN_CROP,
                        R.string.app_mediaeditor_unlock_min_crop,
                        R.string.app_mediaeditor_unlock_min_crop_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.app_section_mediaeditor_watermark,
                specs = listOf(
                    switchSpec(
                        MediaEditorKeys.CUSTOM_WATERMARK_ENABLE,
                        R.string.app_mediaeditor_custom_watermark_enable,
                        R.string.app_mediaeditor_custom_watermark_enable_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                    ),
                    textSpec(
                        MediaEditorKeys.CUSTOM_WATERMARK_BRAND,
                        R.string.app_mediaeditor_custom_watermark_brand,
                        R.string.app_mediaeditor_custom_watermark_brand_summary,
                        MediaEditorKeys.TARGET_PACKAGE,
                        MediaEditorKeys.CUSTOM_WATERMARK_ENABLE,
                    ),
                    textSpec(
                        MediaEditorKeys.CUSTOM_WATERMARK_MODEL,
                        R.string.app_mediaeditor_custom_watermark_model,
                        R.string.app_mediaeditor_custom_watermark_model_summary,
                        MediaEditorKeys.TARGET_PACKAGE,
                        MediaEditorKeys.CUSTOM_WATERMARK_ENABLE,
                    ),
                    switchSpec(
                        MediaEditorKeys.FORCE_CLOUD_WATERMARK,
                        R.string.app_mediaeditor_force_cloud_watermark,
                        R.string.app_mediaeditor_force_cloud_watermark_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.app_section_mediaeditor_frames,
                specs = listOf(
                    switchSpec(
                        MediaEditorKeys.UNLOCK_CUSTOM_FRAMES,
                        R.string.app_mediaeditor_unlock_custom_frames,
                        R.string.app_mediaeditor_unlock_custom_frames_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        MediaEditorKeys.FRAME_LEICA,
                        R.string.app_mediaeditor_frame_leica,
                        R.string.app_mediaeditor_frame_leica_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                        MediaEditorKeys.UNLOCK_CUSTOM_FRAMES,
                    ),
                    switchSpec(
                        MediaEditorKeys.FRAME_REDMI,
                        R.string.app_mediaeditor_frame_redmi,
                        R.string.app_mediaeditor_frame_redmi_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                        MediaEditorKeys.UNLOCK_CUSTOM_FRAMES,
                    ),
                    switchSpec(
                        MediaEditorKeys.FRAME_POCO,
                        R.string.app_mediaeditor_frame_poco,
                        R.string.app_mediaeditor_frame_poco_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                        MediaEditorKeys.UNLOCK_CUSTOM_FRAMES,
                    ),
                    switchSpec(
                        MediaEditorKeys.FRAME_OTHER,
                        R.string.app_mediaeditor_frame_other,
                        R.string.app_mediaeditor_frame_other_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                        MediaEditorKeys.UNLOCK_CUSTOM_FRAMES,
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.app_section_mediaeditor_disney,
                specs = listOf(
                    switchSpec(
                        MediaEditorKeys.UNLOCK_DISNEY,
                        R.string.app_mediaeditor_unlock_disney,
                        R.string.app_mediaeditor_unlock_disney_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        MediaEditorKeys.DISNEY_MICKEY,
                        R.string.app_mediaeditor_disney_mickey,
                        R.string.app_mediaeditor_disney_mickey_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                        MediaEditorKeys.UNLOCK_DISNEY,
                    ),
                    switchSpec(
                        MediaEditorKeys.DISNEY_LOTSO,
                        R.string.app_mediaeditor_disney_lotso,
                        R.string.app_mediaeditor_disney_lotso_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                        MediaEditorKeys.UNLOCK_DISNEY,
                    ),
                    switchSpec(
                        MediaEditorKeys.DISNEY_PRINCESS,
                        R.string.app_mediaeditor_disney_princess,
                        R.string.app_mediaeditor_disney_princess_summary,
                        listOf(MediaEditorKeys.TARGET_PACKAGE),
                        MediaEditorKeys.UNLOCK_DISNEY,
                    ),
                ),
            ),
        )
        AppSpecPage.Screenshot -> listOf(
            HookSection(
                titleRes = R.string.app_section_screenshot_behavior,
                specs = listOf(
                    switchSpec(
                        ScreenshotKeys.UNLOCK_CLIPBOARD_COPY,
                        R.string.app_screenshot_unlock_clipboard_copy,
                        R.string.app_screenshot_unlock_clipboard_copy_summary,
                        listOf(ScreenshotKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        ScreenshotKeys.KEEP_ORIGINAL_ON_EDIT,
                        R.string.app_screenshot_keep_original_on_edit,
                        R.string.app_screenshot_keep_original_on_edit_summary,
                        listOf(ScreenshotKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.app_section_screenshot_edit,
                specs = listOf(
                    switchSpec(
                        ScreenshotKeys.REMOVE_CROP_MIN_LIMIT,
                        R.string.app_screenshot_remove_crop_min_limit,
                        R.string.app_screenshot_remove_crop_min_limit_summary,
                        listOf(ScreenshotKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        ScreenshotKeys.UNLOCK_PRIVACY_MARKING,
                        R.string.app_screenshot_unlock_privacy_marking,
                        R.string.app_screenshot_unlock_privacy_marking_summary,
                        listOf(ScreenshotKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.app_section_screenshot_save,
                specs = listOf(
                    switchSpec(
                        ScreenshotKeys.SAVE_TO_PICTURES,
                        R.string.app_screenshot_save_to_pictures,
                        R.string.app_screenshot_save_to_pictures_summary,
                        listOf(ScreenshotKeys.TARGET_PACKAGE),
                    ),
                    textSpec(
                        ScreenshotKeys.SHELL_DEVICE_CODE,
                        R.string.app_screenshot_shell_device_code,
                        R.string.app_screenshot_shell_device_code_summary,
                        ScreenshotKeys.TARGET_PACKAGE,
                    ),
                ),
            ),
        )
        AppSpecPage.ScreenRecorder -> listOf(
            HookSection(
                titleRes = R.string.app_section_screenrecorder_quality,
                specs = listOf(
                    switchSpec(
                        ScreenRecorderKeys.EXTENDED_FPS_BITRATE,
                        R.string.app_screenrecorder_extended_fps_bitrate,
                        R.string.app_screenrecorder_extended_fps_bitrate_summary,
                        listOf(ScreenRecorderKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.app_section_screenrecorder_audio,
                specs = listOf(
                    switchSpec(
                        ScreenRecorderKeys.UNLOCK_AUDIO_SOURCES,
                        R.string.app_screenrecorder_unlock_audio_sources,
                        R.string.app_screenrecorder_unlock_audio_sources_summary,
                        listOf(ScreenRecorderKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.app_section_screenrecorder_save,
                specs = listOf(
                    switchSpec(
                        ScreenRecorderKeys.SAVE_TO_MOVIES,
                        R.string.app_screenrecorder_save_to_movies,
                        R.string.app_screenrecorder_save_to_movies_summary,
                        listOf(ScreenRecorderKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.ThemeManager -> listOf(
            HookSection(
                titleRes = 0,
                specs = listOf(
                    switchSpec(
                        ThemeManagerKeys.DISABLE_ADS,
                        R.string.app_thememanager_disable_ads,
                        R.string.app_thememanager_disable_ads_summary,
                        listOf(ThemeManagerKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        ThemeManagerKeys.ALLOW_DOWNLOAD_MORE,
                        R.string.app_thememanager_allow_download_more,
                        R.string.app_thememanager_allow_download_more_summary,
                        listOf(ThemeManagerKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        ThemeManagerKeys.UNLOCK_AI_WALLPAPER,
                        R.string.app_thememanager_unlock_ai_wallpaper,
                        R.string.app_thememanager_unlock_ai_wallpaper_summary,
                        listOf(ThemeManagerKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        ThemeManagerKeys.FORCE_VIDEO_WALLPAPER_LOOP,
                        R.string.app_thememanager_force_video_wallpaper_loop,
                        R.string.app_thememanager_force_video_wallpaper_loop_summary,
                        listOf(ThemeManagerKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        ThemeManagerKeys.SKIP_SPLASH,
                        R.string.app_thememanager_skip_splash,
                        R.string.app_thememanager_skip_splash_summary,
                        listOf(ThemeManagerKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.Creation -> listOf(
            HookSection(
                titleRes = 0,
                specs = listOf(
                    switchSpec(
                        CreationKeys.UNLOCK_PHONE,
                        R.string.app_creation_unlock_phone,
                        R.string.app_creation_unlock_phone_summary,
                        listOf(CreationKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.Health -> listOf(
            HookSection(
                titleRes = 0,
                specs = listOf(
                    switchSpec(
                        HealthKeys.DISABLE_SPLASH_AD,
                        R.string.app_health_disable_splash_ad,
                        R.string.app_health_disable_splash_ad_summary,
                        listOf(HealthKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        HealthKeys.FOCUS_NOTIFY_ALL_APPS,
                        R.string.app_health_focus_notify_all_apps,
                        R.string.app_health_focus_notify_all_apps_summary,
                        listOf(HealthKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        HealthKeys.REMOVE_WATCH_FACE_TRIAL,
                        R.string.app_health_remove_watch_face_trial,
                        R.string.app_health_remove_watch_face_trial_summary,
                        listOf(HealthKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.Mms -> listOf(
            HookSection(
                titleRes = 0,
                specs = listOf(
                    switchSpec(
                        MmsKeys.AUTO_COPY_VERIFICATION_CODE,
                        R.string.app_mms_auto_copy_verification_code,
                        R.string.app_mms_auto_copy_verification_code_summary,
                        listOf(MmsKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        MmsKeys.OLD_DEVICE,
                        R.string.app_mms_old_device,
                        R.string.app_mms_old_device_summary,
                        listOf(MmsKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        MmsKeys.DISABLE_AD,
                        R.string.app_mms_disable_ad,
                        R.string.app_mms_disable_ad_summary,
                        listOf(MmsKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.PhoneNetwork -> listOf(
            HookSection(
                titleRes = R.string.app_section_phone_network,
                specs = listOf(
                    switchSpec(
                        PhoneKeys.NETWORK_MODE_MENU,
                        R.string.app_phone_network_mode_menu,
                        R.string.app_phone_network_mode_menu_summary,
                        listOf(PhoneKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.DualSim -> listOf(
            HookSection(
                titleRes = R.string.app_section_phone_dual_sim,
                specs = listOf(
                    switchSpec(
                        PhoneKeys.SMART_DUAL_SIM,
                        R.string.app_phone_smart_dual_sim,
                        R.string.app_phone_smart_dual_sim_summary,
                        listOf(PhoneKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        PhoneKeys.VICE_SLOT_VOLTE_DATA,
                        R.string.app_phone_vice_slot_volte_data,
                        R.string.app_phone_vice_slot_volte_data_summary,
                        listOf(PhoneKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.PhoneCall -> listOf(
            HookSection(
                titleRes = R.string.app_section_phone_call,
                specs = listOf(
                    switchSpec(
                        PhoneKeys.UNLOCK_VOICE_LINK,
                        R.string.app_phone_unlock_voice_link,
                        R.string.app_phone_unlock_voice_link_summary,
                        listOf(PhoneKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.MiLinkApp -> listOf(
            HookSection(
                specs = listOf(
                    switchSpec(
                        MiLinkKeys.UNLOCK_SEND_APP,
                        R.string.app_milink_unlock_send_app,
                        R.string.app_milink_unlock_send_app_summary,
                        listOf(MiLinkKeys.TARGET_PACKAGE, MiLinkKeys.MIRROR_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.MiLinkDevice -> listOf(
            HookSection(
                specs = listOf(
                    switchSpec(
                        MiLinkKeys.ALLOW_CAMERA_DEVICES,
                        R.string.app_milink_allow_camera_devices,
                        R.string.app_milink_allow_camera_devices_summary,
                        listOf(MiLinkKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        MiLinkKeys.BLOCK_HPPLAY_FILES,
                        R.string.app_milink_block_hpplay_files,
                        R.string.app_milink_block_hpplay_files_summary,
                        listOf(MiLinkKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.MiLinkClipboard -> listOf(
            HookSection(
                specs = listOf(
                    switchSpec(
                        MiLinkKeys.DISABLE_PC_MANAGER_CLIPBOARD_REGION_CHECK,
                        R.string.app_milink_disable_pc_manager_clipboard_region_check,
                        R.string.app_milink_disable_pc_manager_clipboard_region_check_summary,
                        listOf(MiLinkKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.CarLink -> listOf(
            HookSection(
                titleRes = R.string.app_section_carlink_apps,
                specs = listOf(
                    switchSpec(
                        CarLinkKeys.EXPERIENCE_APPS_ENABLE,
                        R.string.app_carlink_experience_apps_enable,
                        R.string.app_carlink_experience_apps_enable_summary,
                        listOf(CarLinkKeys.TARGET_PACKAGE),
                    ),
                    packageListSpec(
                        CarLinkKeys.EXPERIENCE_APPS_MODE_4,
                        R.string.app_carlink_experience_apps_mode_4,
                        R.string.app_carlink_experience_apps_mode_4_summary,
                        CarLinkKeys.TARGET_PACKAGE,
                        CarLinkKeys.EXPERIENCE_APPS_ENABLE,
                    ),
                    packageListSpec(
                        CarLinkKeys.EXPERIENCE_APPS_MODE_6,
                        R.string.app_carlink_experience_apps_mode_6,
                        R.string.app_carlink_experience_apps_mode_6_summary,
                        CarLinkKeys.TARGET_PACKAGE,
                        CarLinkKeys.EXPERIENCE_APPS_ENABLE,
                    ),
                    packageListSpec(
                        CarLinkKeys.EXPERIENCE_APPS_MODE_7,
                        R.string.app_carlink_experience_apps_mode_7,
                        R.string.app_carlink_experience_apps_mode_7_summary,
                        CarLinkKeys.TARGET_PACKAGE,
                        CarLinkKeys.EXPERIENCE_APPS_ENABLE,
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.app_section_carlink_map,
                specs = listOf(
                    switchSpec(
                        CarLinkKeys.PREFER_PHONE_MAP,
                        R.string.app_carlink_prefer_phone_map,
                        R.string.app_carlink_prefer_phone_map_summary,
                        listOf(CarLinkKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.MiShare -> listOf(
            HookSection(
                specs = listOf(
                    switchSpec(
                        MiShareKeys.NO_AUTO_TURN_OFF,
                        R.string.app_mishare_no_auto_turn_off,
                        R.string.app_mishare_no_auto_turn_off_summary,
                        listOf(MiShareKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.Portal -> listOf(
            HookSection(
                specs = listOf(
                    switchSpec(
                        ContentExtensionKeys.DOUBLE_PRESS,
                        R.string.app_contentextension_double_press,
                        R.string.app_contentextension_double_press_summary,
                        listOf(ContentExtensionKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        ContentExtensionKeys.PORTAL_FREEFORM_JUMP,
                        R.string.app_contentextension_freeform_jump,
                        R.string.app_contentextension_freeform_jump_summary,
                        listOf(ContentExtensionKeys.TARGET_PACKAGE),
                        SystemServerExtraKeys.FREEFORM_JUMP,
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.app_section_portal_search,
                specs = listOf(
                    switchSpec(
                        ContentExtensionKeys.BROWSER_SEARCH,
                        R.string.app_contentextension_browser_search,
                        R.string.app_contentextension_browser_search_summary,
                        listOf(ContentExtensionKeys.TARGET_PACKAGE),
                    ),
                    browserSearchEngineOption(
                        key = ContentExtensionKeys.BROWSER_SEARCH_ENGINE,
                        targetPackages = listOf(ContentExtensionKeys.TARGET_PACKAGE),
                        dependsOn = ContentExtensionKeys.BROWSER_SEARCH,
                    ),
                    browserSearchCustomUrlOption(
                        key = ContentExtensionKeys.BROWSER_SEARCH_CUSTOM_URL,
                        targetPackages = listOf(ContentExtensionKeys.TARGET_PACKAGE),
                        dependsOn = ContentExtensionKeys.BROWSER_SEARCH_ENGINE,
                    ),
                ),
            ),
            HookSection(
                titleRes = R.string.app_section_portal_xiaoai,
                specs = listOf(
                    switchSpec(
                        ContentExtensionKeys.XIAOAI_INTEGRATION,
                        R.string.app_contentextension_xiaoai_integration,
                        R.string.app_contentextension_xiaoai_integration_summary,
                        listOf(ContentExtensionKeys.TARGET_PACKAGE, VoiceAssistKeys.PKG_VOICE_ASSIST),
                    ),
                ),
            ),
        )
        AppSpecPage.Nfc -> listOf(
            HookSection(
                specs = listOf(
                    switchSpec(
                        NfcKeys.DISABLE_SOUND,
                        R.string.app_nfc_disable_sound,
                        R.string.app_nfc_disable_sound_summary,
                        listOf(NfcKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.UpdaterBasic -> listOf(
            HookSection(
                titleRes = R.string.updater_section_filter,
                specs = listOf(
                    switchSpec(
                        UpdaterKeys.SOTA_FILTER,
                        R.string.app_updater_sota_filter,
                        R.string.app_updater_sota_filter_summary,
                        listOf(UpdaterKeys.TARGET_PACKAGE),
                    ),
                    packageListSpec(
                        UpdaterKeys.SOTA_FILTER_PACKAGES,
                        R.string.app_updater_sota_filter_packages,
                        R.string.app_updater_sota_filter_packages_summary,
                        UpdaterKeys.TARGET_PACKAGE,
                        UpdaterKeys.SOTA_FILTER,
                    ),
                    switchSpec(
                        UpdaterKeys.REMOVE_AUTO_UPDATE_DIALOG,
                        R.string.app_updater_remove_auto_update_dialog,
                        R.string.app_updater_remove_auto_update_dialog_summary,
                        listOf(UpdaterKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.UpdaterAdvanced -> listOf(
            HookSection(
                titleRes = R.string.updater_section_advanced,
                specs = listOf(
                    switchSpec(
                        UpdaterKeys.DISABLE_OTA_VALIDATION,
                        R.string.app_updater_disable_ota_validation,
                        R.string.app_updater_disable_ota_validation_summary,
                        listOf(UpdaterKeys.TARGET_PACKAGE),
                    ),
                    textSpec(
                        UpdaterKeys.BIG_VERSION,
                        R.string.app_updater_big_version,
                        R.string.app_updater_big_version_summary,
                        UpdaterKeys.TARGET_PACKAGE,
                    ),
                    textSpec(
                        UpdaterKeys.XMS_VERSION,
                        R.string.app_updater_xms_version,
                        R.string.app_updater_xms_version_summary,
                        UpdaterKeys.TARGET_PACKAGE,
                    ),
                    textSpec(
                        UpdaterKeys.MIUI_VERSION,
                        R.string.app_updater_miui_version,
                        R.string.app_updater_miui_version_summary,
                        UpdaterKeys.TARGET_PACKAGE,
                    ),
                    textSpec(
                        UpdaterKeys.ANDROID_VERSION,
                        R.string.app_updater_android_version,
                        R.string.app_updater_android_version_summary,
                        UpdaterKeys.TARGET_PACKAGE,
                    ),
                    textSpec(
                        UpdaterKeys.DEVICE,
                        R.string.app_updater_device,
                        R.string.app_updater_device_summary,
                        UpdaterKeys.TARGET_PACKAGE,
                    ),
                ),
            ),
        )
        AppSpecPage.MarketAds -> listOf(
            HookSection(
                titleRes = R.string.app_section_market_promotion,
                specs = listOf(
                    switchSpec(
                        MarketKeys.DISABLE_ADS,
                        R.string.app_market_disable_ads,
                        R.string.app_market_disable_ads_summary,
                        listOf(MarketKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        MarketKeys.SKIP_SPLASH,
                        R.string.app_market_skip_splash,
                        R.string.app_market_skip_splash_summary,
                        listOf(MarketKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        MarketKeys.DISABLE_CUSTOMIZE_ICON,
                        R.string.app_market_disable_customize_icon,
                        R.string.app_market_disable_customize_icon_summary,
                        listOf(MarketKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.MarketNotification -> listOf(
            HookSection(
                titleRes = R.string.app_section_market_notification,
                specs = listOf(
                    switchSpec(
                        MarketKeys.DISABLE_PUSH_DIALOG,
                        R.string.app_market_disable_push_dialog,
                        R.string.app_market_disable_push_dialog_summary,
                        listOf(MarketKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        MarketKeys.DISABLE_UPDATE_PUSH,
                        R.string.app_market_disable_update_push,
                        R.string.app_market_disable_update_push_summary,
                        listOf(MarketKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.MarketTabs -> {
            val hideTabSpecs = listOf(
                switchSpec(
                    MarketKeys.HIDE_TAB_HOME,
                    R.string.app_market_hide_tab_home,
                    R.string.app_market_hide_tab_home_summary,
                    listOf(MarketKeys.TARGET_PACKAGE),
                    MarketKeys.FILTER_TAB_IGNORE_RESTRICT,
                ),
                switchSpec(
                    MarketKeys.HIDE_TAB_GAME,
                    R.string.app_market_hide_tab_game,
                    R.string.app_market_hide_tab_game_summary,
                    listOf(MarketKeys.TARGET_PACKAGE),
                    MarketKeys.FILTER_TAB_ENABLE,
                ),
                switchSpec(
                    MarketKeys.HIDE_TAB_RANK,
                    R.string.app_market_hide_tab_rank,
                    R.string.app_market_hide_tab_rank_summary,
                    listOf(MarketKeys.TARGET_PACKAGE),
                    MarketKeys.FILTER_TAB_ENABLE,
                ),
                switchSpec(
                    MarketKeys.HIDE_TAB_AGENT,
                    R.string.app_market_hide_tab_agent,
                    R.string.app_market_hide_tab_agent_summary,
                    listOf(MarketKeys.TARGET_PACKAGE),
                    MarketKeys.FILTER_TAB_ENABLE,
                ),
                switchSpec(
                    MarketKeys.HIDE_TAB_APP_ASSEMBLE,
                    R.string.app_market_hide_tab_app_assemble,
                    R.string.app_market_hide_tab_app_assemble_summary,
                    listOf(MarketKeys.TARGET_PACKAGE),
                    MarketKeys.FILTER_TAB_ENABLE,
                ),
                switchSpec(
                    MarketKeys.HIDE_TAB_MINI_GAME,
                    R.string.app_market_hide_tab_mini_game,
                    R.string.app_market_hide_tab_mini_game_summary,
                    listOf(MarketKeys.TARGET_PACKAGE),
                    MarketKeys.FILTER_TAB_ENABLE,
                ),
                switchSpec(
                    MarketKeys.HIDE_TAB_MINE,
                    R.string.app_market_hide_tab_mine,
                    R.string.app_market_hide_tab_mine_summary,
                    listOf(MarketKeys.TARGET_PACKAGE),
                    MarketKeys.FILTER_TAB_IGNORE_RESTRICT,
                ),
                switchSpec(
                    MarketKeys.HIDE_TAB_OTHERS,
                    R.string.app_market_hide_tab_others,
                    R.string.app_market_hide_tab_others_summary,
                    listOf(MarketKeys.TARGET_PACKAGE),
                    MarketKeys.FILTER_TAB_ENABLE,
                ),
            )
            listOf(
                HookSection(
                    titleRes = R.string.app_section_market_tabs,
                    specs = listOf(
                        switchSpec(
                            MarketKeys.FILTER_TAB_ENABLE,
                            R.string.app_market_filter_tab,
                            R.string.app_market_filter_tab_summary,
                            listOf(MarketKeys.TARGET_PACKAGE),
                        ),
                        OptionSpec(
                            key = KEY_MARKET_HIDE_TABS,
                            type = OptionType.MULTI_SELECT,
                            titleRes = R.string.app_market_hide_tabs,
                            summaryRes = R.string.app_market_hide_tabs_summary,
                            targetPackages = listOf(MarketKeys.TARGET_PACKAGE),
                            dependsOn = MarketKeys.FILTER_TAB_ENABLE,
                            groupSpecs = hideTabSpecs,
                            maxSelected = hideTabSpecs.size - 1,
                        ),
                        switchSpec(
                            MarketKeys.FILTER_TAB_IGNORE_RESTRICT,
                            R.string.app_market_filter_tab_ignore_restrict,
                            R.string.app_market_filter_tab_ignore_restrict_summary,
                            listOf(MarketKeys.TARGET_PACKAGE),
                            MarketKeys.FILTER_TAB_ENABLE,
                        ),
                    ),
                ),
            )
        }
        AppSpecPage.MarketPrivacy -> listOf(
            HookSection(
                titleRes = R.string.app_section_market_privacy_group,
                specs = listOf(
                    switchSpec(
                        MarketKeys.DISABLE_PACKAGE_MONITOR,
                        R.string.app_market_disable_package_monitor,
                        R.string.app_market_disable_package_monitor_summary,
                        listOf(MarketKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.MarketSecurity -> listOf(
            HookSection(
                titleRes = R.string.app_section_market_security,
                specs = listOf(
                    switchSpec(
                        MarketKeys.FORCE_SECURITY_EXCELLENT,
                        R.string.app_market_force_security_excellent,
                        R.string.app_market_force_security_excellent_summary,
                        listOf(MarketKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        MarketKeys.HIDE_APP_SECURITY,
                        R.string.app_market_hide_app_security,
                        R.string.app_market_hide_app_security_summary,
                        listOf(MarketKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.MarketDevice -> listOf(
            HookSection(
                titleRes = R.string.app_section_market_device,
                specs = listOf(
                    textSpec(
                        MarketKeys.SPOOF_DEVICE,
                        R.string.app_market_spoof_device,
                        R.string.app_market_spoof_device_summary,
                        MarketKeys.TARGET_PACKAGE,
                    ),
                    textSpec(
                        MarketKeys.SPOOF_MODEL,
                        R.string.app_market_spoof_model,
                        R.string.app_market_spoof_model_summary,
                        MarketKeys.TARGET_PACKAGE,
                    ),
                    textSpec(
                        MarketKeys.SPOOF_MANUFACTURER,
                        R.string.app_market_spoof_manufacturer,
                        R.string.app_market_spoof_manufacturer_summary,
                        MarketKeys.TARGET_PACKAGE,
                    ),
                ),
            ),
        )
        AppSpecPage.PowerKeeperDisplay -> listOf(
            HookSection(
                titleRes = R.string.display_section_refresh,
                specs = listOf(
                    switchSpec(
                        PowerKeeperKeys.CUSTOM_REFRESH_RATE,
                        R.string.app_powerkeeper_custom_refresh_rate,
                        R.string.app_powerkeeper_custom_refresh_rate_summary,
                        listOf(PowerKeeperKeys.TARGET_PACKAGE),
                    ),
                    packageListSpec(
                        PowerKeeperKeys.CUSTOM_REFRESH_RATE_APPS,
                        R.string.app_powerkeeper_custom_refresh_rate_apps,
                        R.string.app_powerkeeper_custom_refresh_rate_apps_summary,
                        PowerKeeperKeys.TARGET_PACKAGE,
                        PowerKeeperKeys.CUSTOM_REFRESH_RATE,
                    ),
                    switchSpec(
                        PowerKeeperKeys.LOCK_MAX_FPS,
                        R.string.app_powerkeeper_lock_max_fps,
                        R.string.app_powerkeeper_lock_max_fps_summary,
                        listOf(PowerKeeperKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        PowerKeeperKeys.DISABLE_GET_DISPLAY_CTRL_CODE,
                        R.string.app_powerkeeper_disable_get_display_ctrl_code,
                        R.string.app_powerkeeper_disable_get_display_ctrl_code_summary,
                        listOf(PowerKeeperKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.PowerKeeperBackground -> listOf(
            HookSection(
                titleRes = 0,
                specs = listOf(
                    switchSpec(
                        PowerKeeperKeys.DONT_KILL_APPS,
                        R.string.app_powerkeeper_dont_kill_apps,
                        R.string.app_powerkeeper_dont_kill_apps_summary,
                        listOf(PowerKeeperKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        PowerKeeperKeys.PREVENT_BATTERY_WHITELIST,
                        R.string.app_powerkeeper_prevent_battery_whitelist,
                        R.string.app_powerkeeper_prevent_battery_whitelist_summary,
                        listOf(PowerKeeperKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        PowerKeeperKeys.BLOCK_REVERT_BATTERY_POLICY,
                        R.string.app_powerkeeper_block_revert_policy,
                        R.string.app_powerkeeper_block_revert_policy_summary,
                        listOf(PowerKeeperKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        PowerKeeperKeys.GMS_BG_RUNNING,
                        R.string.app_powerkeeper_gms_bg_running,
                        R.string.app_powerkeeper_gms_bg_running_summary,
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
                        R.string.app_guardprovider_disable_env_check,
                        R.string.app_guardprovider_disable_env_check_summary,
                        listOf(GuardProviderKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        GuardProviderKeys.BLOCK_APP_LIST_UPLOAD,
                        R.string.app_guardprovider_block_app_list_upload,
                        R.string.app_guardprovider_block_app_list_upload_summary,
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
                        R.string.app_joyose_disable_cloud_control,
                        R.string.app_joyose_disable_cloud_control_summary,
                        listOf(JoyoseKeys.TARGET_PACKAGE),
                    ),
                    switchSpec(
                        JoyoseKeys.ENABLE_GPU_TUNER,
                        R.string.app_joyose_enable_gpu_tuner,
                        R.string.app_joyose_enable_gpu_tuner_summary,
                        listOf(JoyoseKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.Backup -> listOf(
            HookSection(
                titleRes = 0,
                specs = listOf(
                    switchSpec(
                        BackupKeys.UNLOCK_BROKEN_SCREEN_BACKUP,
                        R.string.app_backup_unlock_broken_screen_backup,
                        R.string.app_backup_unlock_broken_screen_backup_summary,
                        listOf(BackupKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.CloudService -> listOf(
            HookSection(
                titleRes = 0,
                specs = listOf(
                    switchSpec(
                        CloudServiceKeys.COMPLETE_APP_DATA_SYNC,
                        R.string.app_cloudservice_complete_app_data_sync,
                        R.string.app_cloudservice_complete_app_data_sync_summary,
                        listOf(CloudServiceKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.Huanji -> listOf(
            HookSection(
                titleRes = 0,
                specs = listOf(
                    switchSpec(
                        HuanjiKeys.ALLOW_MOVE_ALL_APPS,
                        R.string.app_huanji_allow_move_all_apps,
                        R.string.app_huanji_allow_move_all_apps_summary,
                        listOf(HuanjiKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.Passwords -> listOf(
            HookSection(
                titleRes = 0,
                specs = listOf(
                    switchSpec(
                        PasswordsKeys.TOTP_SYNC,
                        R.string.app_passwords_totp_sync,
                        R.string.app_passwords_totp_sync_summary,
                        listOf(PasswordsKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.Fido -> listOf(
            HookSection(
                titleRes = 0,
                specs = listOf(
                    switchSpec(
                        FidoKeys.UNLOCK_PASSKEYS,
                        R.string.app_fido_unlock_passkeys,
                        R.string.app_fido_unlock_passkeys_summary,
                        listOf(FidoKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.Xmsf -> listOf(
            HookSection(
                titleRes = 0,
                specs = listOf(
                    switchSpec(
                        XmsfKeys.UNLOCK_FOCUS_AUTH_WHITELIST,
                        R.string.app_xmsf_unlock_focus_auth_whitelist,
                        R.string.app_xmsf_unlock_focus_auth_whitelist_summary,
                        listOf(XmsfKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.TrustService -> listOf(
            HookSection(
                titleRes = 0,
                specs = listOf(
                    switchSpec(
                        TrustServiceKeys.DISABLE_MRM,
                        R.string.app_trustservice_disable_mrm,
                        R.string.app_trustservice_disable_mrm_summary,
                        listOf(TrustServiceKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.RemoteController -> listOf(
            HookSection(
                titleRes = 0,
                specs = listOf(
                    switchSpec(
                        RemoteControllerKeys.DISABLE_ADS,
                        R.string.app_remotecontroller_disable_ads,
                        R.string.app_remotecontroller_disable_ads_summary,
                        listOf(RemoteControllerKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
        AppSpecPage.Community -> listOf(
            HookSection(
                titleRes = 0,
                specs = listOf(
                    textSpec(
                        CommunityKeys.SPOOF_MODEL,
                        R.string.app_community_spoof_model,
                        R.string.app_community_spoof_model_summary,
                        CommunityKeys.TARGET_PACKAGE,
                    ),
                    textSpec(
                        CommunityKeys.SPOOF_DEVICE,
                        R.string.app_community_spoof_device,
                        R.string.app_community_spoof_device_summary,
                        CommunityKeys.TARGET_PACKAGE,
                    ),
                    textSpec(
                        CommunityKeys.SPOOF_MANUFACTURER,
                        R.string.app_community_spoof_manufacturer,
                        R.string.app_community_spoof_manufacturer_summary,
                        CommunityKeys.TARGET_PACKAGE,
                    ),
                ),
            ),
        )
        AppSpecPage.SecurityAdd -> listOf(
            HookSection(
                titleRes = 0,
                specs = listOf(
                    switchSpec(
                        SecurityAddKeys.DISABLE_GAME_ADS,
                        R.string.app_securityadd_disable_game_ads,
                        R.string.app_securityadd_disable_game_ads_summary,
                        listOf(SecurityAddKeys.TARGET_PACKAGE),
                    ),
                ),
            ),
        )
    }


    private fun cameraModeSwitch(
        key: String,
        titleRes: Int,
        summaryRes: Int,
    ): OptionSpec = switchSpec(
        key,
        titleRes,
        summaryRes,
        listOf(CameraKeys.TARGET_PACKAGE),
    )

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
