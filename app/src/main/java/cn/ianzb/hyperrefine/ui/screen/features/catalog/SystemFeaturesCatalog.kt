package cn.ianzb.hyperrefine.ui.screen.features.catalog

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.connect.BluetoothHighestSampleRateHook
import cn.ianzb.hyperrefine.hook.connect.ConnectKeys
import cn.ianzb.hyperrefine.hook.connect.MirrorKeys
import cn.ianzb.hyperrefine.hook.externalstorage.ExternalStorageExtraKeys
import cn.ianzb.hyperrefine.hook.keyboard.KeyboardKeys
import cn.ianzb.hyperrefine.hook.milink.MiLinkKeys
import cn.ianzb.hyperrefine.hook.misettings.MiSettingsExtraKeys
import cn.ianzb.hyperrefine.hook.mishare.MiShareKeys
import cn.ianzb.hyperrefine.hook.miwallpaper.MiWallpaperKeys
import cn.ianzb.hyperrefine.hook.nfc.NfcKeys
import cn.ianzb.hyperrefine.hook.passkey.PasskeyKeys
import cn.ianzb.hyperrefine.hook.passwords.PasswordsKeys
import cn.ianzb.hyperrefine.hook.phone.PhoneKeys
import cn.ianzb.hyperrefine.hook.powerkeeper.GmsDozeFixKeys
import cn.ianzb.hyperrefine.hook.powerkeeper.PowerKeeperKeys
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.settings.DeviceNameBypassKeys
import cn.ianzb.hyperrefine.hook.settings.SettingsExtraKeys
import cn.ianzb.hyperrefine.hook.systemserver.SystemServerExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.SplitScreenKeys
import cn.ianzb.hyperrefine.hook.systemui.VolumeTimerHook
import cn.ianzb.hyperrefine.hook.systemui.freeform.FreeformExtraKeys
import cn.ianzb.hyperrefine.hook.volume.MediaVolumeStepsKeys
import cn.ianzb.hyperrefine.ui.screen.features.*
import cn.ianzb.hyperrefine.ui.screen.features.systemserver.SystemServerExtraSpecs

internal fun systemFeaturesPages(f: CatalogSectionFactory): List<CatalogPage> = with(f) {
    listOf(
        CatalogPage(
            id = KEY_SYSTEM_FRAMEWORK,
            titleRes = R.string.feature_system_framework_title,
            sections = listOf(
                keySection(
                    0,
                    KEY_DISPLAY_SCREEN,
                    KEY_WINDOW_MANAGER,
                    KEY_VOLUME_SOUND,
                    KEY_APP_MANAGEMENT,
                    KEY_PACKAGE_SERVICE,
                    KEY_NETWORK_COMMUNICATION,
                    KEY_SECURITY_PRIVACY,
                    KEY_KEYBOARD_ASSISTANT,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_DISPLAY_SCREEN,
            titleRes = R.string.display_screen_title,
            parentId = KEY_SYSTEM_FRAMEWORK,
            sections = listOf(
                keySection(
                    0,
                    KEY_DARK_MODE_SCHEDULE,
                    SystemServerExtraKeys.FORCE_DARK_ALL_APPS,
                    SystemServerExtraKeys.ALLOW_ALL_ROTATIONS,
                ),
                keySection(
                    0,
                    SystemServerExtraKeys.DISABLE_GLOBAL_WATERMARK,
                    SystemServerExtraKeys.OVERLAY_NOTIFICATION_BLOCK,
                    SystemServerExtraKeys.ALLOW_SCREEN_CAPTURE,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_WALLPAPER,
            titleRes = R.string.wallpaper_page_title,
            parentId = KEY_APPEARANCE,
            sections = listOf(
                keySection(R.string.wallpaper_section_features, MiWallpaperKeys.UNLOCK_SUPER_WALLPAPER),
                keySection(
                    R.string.wallpaper_section_dark_mode,
                    KEY_WALLPAPER_DIM,
                    KEY_WALLPAPER_DIM_AMOUNT,
                    KEY_WALLPAPER_DIM_LOCK_AMOUNT,
                    KEY_WALLPAPER_DIM_GLASS,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_WINDOW_MANAGER,
            titleRes = R.string.feature_window_multitask_title,
            parentId = KEY_SYSTEM_FRAMEWORK,
            sections = listOf(
                keySection(
                    R.string.split_section_split,
                    SplitScreenKeys.UNLOCK_DIRECTION,
                    SplitScreenKeys.CAPTION_BOTH_DIRECTIONS,
                    SplitScreenKeys.SINGLE_SPLIT_FREE_RATIO,
                    SplitScreenKeys.SPLIT_FREE_RATIO_GLOBAL,
                    SplitScreenKeys.SPLIT_RATIO_MEMORY,
                    SplitScreenKeys.SPLIT_PEEK_TRANSITION,
                ),
                keySection(
                    R.string.split_section_multi,
                    SplitScreenKeys.MULTIPLE_SPLIT_CUSTOM,
                    SplitScreenKeys.MULTIPLE_SPLIT_MAX_STAGES,
                    SplitScreenKeys.MULTIPLE_SPLIT_FREE_RATIO,
                ),
                keySection(
                    R.string.section_freeform_window,
                    SystemServerExtraKeys.FREEFORM_BLACKLIST_BYPASS,
                    SplitScreenKeys.DISABLE_CORNER_FREEFORM,
                    SplitScreenKeys.FREEFORM_FREE_RATIO,
                    SystemServerExtraKeys.FREEFORM_MAX_STACK,
                    SystemServerExtraKeys.FREEFORM_PIN_FOREGROUND,
                ),
                keySection(
                    R.string.win_ext_ff_open_section,
                    SystemServerExtraKeys.FREEFORM_JUMP,
                    SystemServerExtraKeys.FREEFORM_JUMP_SHARE,
                    SystemServerExtraKeys.FREEFORM_JUMP_DEFAULT_MODE,
                    SystemServerExtraKeys.FREEFORM_JUMP_DEFAULT_PACKAGES,
                ),
                keySection(
                    R.string.ext_sec_ff_ui,
                    FreeformExtraKeys.DOT_HIDE,
                    FreeformExtraKeys.DOT_DISABLE,
                    FreeformExtraKeys.BOTTOM_BAR_HIDE,
                ),
                keySection(
                    R.string.window_section_bubbles,
                    SystemServerExtraKeys.FREEFORM_BUBBLE,
                    SecurityCenterExtraKeys.BUBBLE_SETTINGS_RELAX,
                    SecurityCenterExtraKeys.BUBBLE_ACTIVE_WHITELIST,
                ),
            ),
            aliases = listOf(R.string.section_split_window),
        ),
        CatalogPage(
            id = KEY_VOLUME_SOUND,
            titleRes = R.string.feature_volume_audio_title,
            parentId = KEY_SYSTEM_FRAMEWORK,
            sections = listOf(
                keySection(
                    R.string.ext_sec_vol_limit,
                    SystemServerExtraKeys.DEFAULT_VOLUME_STREAM,
                    SystemServerExtraKeys.SAFE_VOLUME_MODE,
                    MediaVolumeStepsKeys.MASTER,
                    MediaVolumeStepsKeys.STEPS,
                ),
                keySection(
                    R.string.volume_sound_section_silent,
                    VolumeTimerHook.KEY,
                    VolumeTimerHook.MINUTES,
                ),
                keySection(
                    R.string.section_related_settings,
                    ccVolumeArrow,
                    KEY_CC_RADIUS,
                    isRelatedJump = true,
                ),
            ),
            aliases = listOf(R.string.category_volume_sound),
        ),
        CatalogPage(
            id = KEY_APP_MANAGEMENT,
            titleRes = R.string.feature_app_management_title,
            parentId = KEY_SYSTEM_FRAMEWORK,
            sections = listOf(
                keySection(
                    R.string.app_mgmt_section_install,
                    SystemServerExtraKeys.SPEED_INSTALL_V2,
                    SystemServerExtraKeys.BYPASS_UNKNOWN_SOURCES,
                ),
                keySection(
                    R.string.app_mgmt_section_protected,
                    SystemServerExtraKeys.PROTECTED_DISABLE_BYPASS,
                    SystemServerExtraKeys.PROTECTED_FREEZE_ALLOW,
                    SystemServerExtraKeys.PROTECTED_DISABLE_GLOBAL,
                ),
                keySection(
                    R.string.ext_sec_preload_wake,
                    SystemServerExtraKeys.DISABLE_APP_PRELOAD,
                    SystemServerExtraKeys.BYPASS_WAKE_PATH,
                ),
            ),
            aliases = listOf(R.string.feature_background_process_title),
        ),
        CatalogPage(
            id = KEY_PACKAGE_SERVICE,
            titleRes = R.string.package_service_title,
            parentId = KEY_SYSTEM_FRAMEWORK,
            headerNoteRes = R.string.package_service_tip,
            sections = listOf(
                keySection(
                    R.string.package_service_section_default,
                    *SystemServerExtraSpecs.packageServiceRegularKeys.toTypedArray(),
                ),
                keySection(
                    R.string.package_service_section_expand,
                    *SystemServerExtraSpecs.packageServiceExpandKeys.toTypedArray(),
                ),
                keySection(
                    0,
                    SystemServerExtraKeys.CORE_PATCH_UNLOSS_FINGERPRINT,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_NETWORK_COMMUNICATION,
            titleRes = R.string.feature_network_connection_title,
            parentId = KEY_SYSTEM_FRAMEWORK,
            sections = listOf(
                keySection(
                    R.string.network_connection_section_main,
                    KEY_FIVE_G,
                    SettingsExtraKeys.WIFI_PASSWORD_VIEW,
                    SettingsExtraKeys.LINK_TURBO_RELAX,
                    SystemServerExtraKeys.LINK_TURBO_TOAST_HIDE,
                    SettingsExtraKeys.MORE_VPN_TYPES,
                ),
                keySection(
                    R.string.net_section_device_hotspot_name,
                    DeviceNameBypassKeys.MASTER,
                    DeviceNameBypassKeys.SETTINGS_SIDE,
                    DeviceNameBypassKeys.SERVER_SIDE,
                ),
                keySection(
                    R.string.network_connection_section_usb_otg,
                    SettingsExtraKeys.OTG_KEEP_ALIVE,
                ),
            ),
            aliases = listOf(R.string.feature_network_communication),
        ),
        CatalogPage(
            id = KEY_SECURITY_PRIVACY,
            titleRes = R.string.feature_permission_privacy_title,
            parentId = KEY_SYSTEM_FRAMEWORK,
            sections = listOf(
                keySection(
                    R.string.security_section_auth,
                    KEY_PASSKEY,
                    PasswordsKeys.TOTP_SYNC,
                ),
                keySection(
                    R.string.ext_sec_touch_auth,
                    SystemServerExtraKeys.ALLOW_UNTRUSTED_TOUCH,
                    SystemServerExtraKeys.DISABLE_72H_PIN_VERIFY,
                ),
                keySection(
                    R.string.ext_sec_clipboard,
                    SystemServerExtraKeys.CLIPBOARD_BG_WHITELIST_ENABLE,
                    SystemServerExtraKeys.CLIPBOARD_BG_WHITELIST_PACKAGES,
                    SystemServerExtraKeys.CLIPBOARD_TOAST_BLOCK,
                ),
                keySection(
                    R.string.ext_sec_storage_permission,
                    SettingsExtraKeys.OVERLAY_PERMISSION_DIRECT,
                    SettingsExtraKeys.UNKNOWN_SOURCES_PERMISSION_DIRECT,
                    SettingsExtraKeys.A11Y_DIRECT_PAGE,
                    SettingsExtraKeys.A11Y_AUTO_GRANT,
                    SettingsExtraKeys.A11Y_WHITELIST,
                    ExternalStorageExtraKeys.DISABLE_FOLDER_CANT_USE,
                ),
            ),
            aliases = listOf(R.string.feature_security_privacy),
        ),
        CatalogPage(
            id = KEY_KEYBOARD_ASSISTANT,
            titleRes = R.string.keyboard_assistant_title,
            parentId = KEY_SYSTEM_FRAMEWORK,
            sections = listOf(
                keySection(
                    R.string.keyboard_assistant_section_scope,
                    KeyboardKeys.ENABLED,
                    KeyboardKeys.APPS,
                ),
                keySection(
                    R.string.keyboard_assistant_section_keys,
                    KeyboardKeys.MODE,
                    KeyboardKeys.ALL_SHORTCUTS,
                ),
                keySection(
                    R.string.keyboard_assistant_section_input,
                    KeyboardKeys.AUTO_IME,
                    KeyboardKeys.IME,
                    KeyboardKeys.IME_ONCE,
                ),
                keySection(
                    R.string.keyboard_assistant_section_notice,
                    KeyboardKeys.NOTIFY,
                    KeyboardKeys.NOTIFY_OPEN,
                    KeyboardKeys.NOTIFY_SWITCHED,
                    KeyboardKeys.NOTIFY_DISMISS,
                    KeyboardKeys.NOTIFY_TITLE,
                ),
            ),
            aliases = listOf(R.string.keyboard_assistant_alias),
        ),
        CatalogPage(
            id = KEY_SYSTEM_UPDATER,
            titleRes = R.string.section_system_updater,
            sections = appSections(AppSpecPage.UpdaterBasic) + appSections(AppSpecPage.UpdaterAdvanced),
        ),
        CatalogPage(
            id = KEY_BACKUP_POWER,
            titleRes = R.string.feature_battery_performance_title,
            sections = buildList {
                val refreshSections = appSections(AppSpecPage.PowerKeeperDisplay)
                val firstRefresh = refreshSections.firstOrNull()
                if (firstRefresh != null) {
                    add(
                        firstRefresh.copy(
                            specs = firstRefresh.specs + spec(MiSettingsExtraKeys.CUSTOM_REFRESH_RATE),
                        ),
                    )
                }
                addAll(refreshSections.drop(1))
                add(
                    keySection(
                        R.string.power_section_background,
                        PowerKeeperKeys.DONT_KILL_APPS,
                        PowerKeeperKeys.GMS_BG_RUNNING,
                        GmsDozeFixKeys.MASTER,
                        GmsDozeFixKeys.SERVER,
                        GmsDozeFixKeys.POWERKEEPER,
                    ),
                )
                add(
                    keySection(
                        R.string.power_section_battery_optimization,
                        PowerKeeperKeys.PREVENT_BATTERY_WHITELIST,
                        PowerKeeperKeys.BLOCK_REVERT_BATTERY_POLICY,
                    ),
                )
            },
            aliases = listOf(R.string.backup_power_title),
        ),
        CatalogPage(
            id = KEY_GAME_PERFORMANCE,
            titleRes = R.string.section_joyose,
            sections = appSections(AppSpecPage.GamePerformance),
        ),
        CatalogPage(
            id = KEY_PASSKEY,
            titleRes = R.string.feature_passkey,
            parentId = KEY_SECURITY_PRIVACY,
            sections = listOf(
                keySection(
                    R.string.passkey_section_basic,
                    PasskeyKeys.MASTER,
                    PasskeyKeys.SYSTEM_SERVER,
                ),
                keySection(
                    R.string.passkey_section_apps,
                    PasskeyKeys.SETTINGS,
                    PasskeyKeys.BLOCK_SECURITY_CENTER,
                    PasskeyKeys.SCANNER,
                ),
                keySection(R.string.passkey_section_compat, cn.ianzb.hyperrefine.hook.fido.FidoKeys.UNLOCK_PASSKEYS),
            ),
        ),
        CatalogPage(
            id = KEY_PACKAGE_INSTALLER,
            titleRes = R.string.package_installer_app_title,
            sections = AppExtrasSpecs.installerSections().map { specSection(it.titleRes, it.specs) },
            aliases = listOf(R.string.package_installer_title),
        ),
        CatalogPage(
            id = "app.bluetooth",
            titleRes = R.string.app_bluetooth_title,
            sections = listOf(
                keySection(R.string.bluetooth_section_audio, BluetoothHighestSampleRateHook.KEY),
            ),
        ),
        CatalogPage(
            id = "app.nfc",
            titleRes = R.string.app_nfc_title,
            sections = listOf(
                keySection(R.string.nfc_section_behavior, NfcKeys.DISABLE_SOUND),
            ),
        ),
        CatalogPage(
            id = "app.phone_service",
            titleRes = R.string.feature_phone_service_title,
            appPackages = listOf("com.android.phone"),
            sections = listOf(
                componentSection(
                    PhoneKeys.TARGET_PACKAGE,
                    R.string.phone_section_call_service,
                    PhoneKeys.UNLOCK_VOICE_LINK,
                    PhoneKeys.NETWORK_MODE_MENU,
                    PhoneKeys.SMART_DUAL_SIM,
                    PhoneKeys.VICE_SLOT_VOLTE_DATA,
                ),
            ),
            aliases = listOf(R.string.builtin_incall_title),
        ),
        CatalogPage(
            id = KEY_DEVICE_CONNECT,
            titleRes = R.string.device_connect,
            sections = listOf(
                keySection(0, KEY_CROSS_DEVICE, KEY_MIRROR, KEY_CARLINK),
            ),
        ),
        CatalogPage(
            id = "app.mishare",
            titleRes = R.string.app_mishare_title,
            sections = listOf(
                keySection(R.string.mishare_section_behavior, MiShareKeys.NO_AUTO_TURN_OFF),
            ),
        ),
        CatalogPage(
            id = KEY_DEVICE_CENTER,
            titleRes = R.string.section_device_center,
            sections = listOf(
                keySection(R.string.device_center_section_load, KEY_DEVICE_CENTER_FAST_LOAD),
                keySection(
                    R.string.device_center_section_layout,
                    KEY_DEVICE_CENTER_HIDE_MORE,
                    KEY_DEVICE_CENTER_ONE_ROW,
                    KEY_DEVICE_CENTER_LANDSCAPE_RIGHT,
                    KEY_DEVICE_CENTER_SHRINK_HIT_AREA,
                ),
                keySection(
                    R.string.device_center_section_card,
                    KEY_DEVICE_CENTER_CARD_GLASS,
                    ConnectKeys.SMART_HOME_CARD_ANIMATION,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_CROSS_DEVICE,
            titleRes = R.string.section_connect_features,
            parentId = KEY_DEVICE_CONNECT,
            sections = listOf(
                keySection(
                    R.string.cross_section_apps,
                    MiLinkKeys.UNLOCK_SEND_APP,
                    ConnectKeys.PORTRAIT_STREAMING,
                ),
                keySection(
                    R.string.cross_section_device,
                    MiLinkKeys.ALLOW_CAMERA_DEVICES,
                    ConnectKeys.MILINK_MULTI_CHANNEL,
                    ConnectKeys.DISCOVERY_FREQUENCY,
                    MiLinkKeys.BLOCK_HPPLAY_FILES,
                ),
                keySection(
                    R.string.cross_section_clipboard,
                    ConnectKeys.CLIPBOARD_SYNC_BOOST,
                    MiLinkKeys.DISABLE_PC_MANAGER_CLIPBOARD_REGION_CHECK,
                ),
                keySection(
                    0,
                    ConnectKeys.CROSS_DEVICE_NOTIFICATION,
                    SecurityCenterExtraKeys.MISHARE_POWER_SAVE_BLOCK,
                ),
            ),
            crossDeviceSettingsAction = true,
        ),
        CatalogPage(
            id = KEY_MIRROR,
            titleRes = R.string.mirror_page_title,
            parentId = KEY_DEVICE_CONNECT,
            sections = listOf(
                keySection(
                    R.string.mirror_section_window,
                    MirrorKeys.FLOATING_WINDOW,
                    MirrorKeys.FLOATING_RADIUS,
                    MirrorKeys.HIDE_POLE,
                    MirrorKeys.MINIMIZE_ON_SHADE,
                ),
                keySection(R.string.mirror_section_refresh, MirrorKeys.REFRESH_RATE, MirrorKeys.REFRESH_RATE_VALUE),
            ),
        ),
        CatalogPage(
            id = KEY_CARLINK,
            titleRes = R.string.section_carlink,
            parentId = KEY_DEVICE_CONNECT,
            sections = appSections(AppSpecPage.CarLink),
        ),
    )
}
