package cn.ianzb.hyperrefine.ui.screen.features.catalog

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.connect.ConnectKeys
import cn.ianzb.hyperrefine.hook.connect.MirrorKeys
import cn.ianzb.hyperrefine.hook.externalstorage.ExternalStorageExtraKeys
import cn.ianzb.hyperrefine.hook.fido.FidoKeys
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
import cn.ianzb.hyperrefine.hook.systemui.freeform.FreeformExtraKeys
import cn.ianzb.hyperrefine.ui.screen.features.*
import cn.ianzb.hyperrefine.ui.screen.features.systemserver.SystemServerExtraSpecs

internal fun systemFeaturesPages(f: CatalogSectionFactory): List<CatalogPage> = with(f) {
    listOf(
        CatalogPage(
            id = KEY_DISPLAY_SCREEN,
            titleRes = R.string.display_screen_title,
            sections = listOf(
                keySection(
                    R.string.display_section_refresh,
                    PowerKeeperKeys.CUSTOM_REFRESH_RATE,
                    PowerKeeperKeys.CUSTOM_REFRESH_RATE_APPS,
                    PowerKeeperKeys.LOCK_MAX_FPS,
                    PowerKeeperKeys.DISABLE_GET_DISPLAY_CTRL_CODE,
                    MiSettingsExtraKeys.CUSTOM_REFRESH_RATE,
                ),
                keySection(
                    R.string.display_section_dark_mode,
                    KEY_DARK_MODE_SCHEDULE,
                    SystemServerExtraKeys.FORCE_DARK_ALL_APPS,
                    SettingsExtraKeys.ENTRY_AUTO_UI_MODE,
                ),
                keySection(
                    R.string.display_section_wallpaper,
                    KEY_WALLPAPER,
                    SystemServerExtraKeys.DISABLE_GLOBAL_WATERMARK,
                ),
                keySection(
                    R.string.section_display_rotation_timeout,
                    SystemServerExtraKeys.ALLOW_ALL_ROTATIONS,
                    SettingsExtraKeys.NEVER_SCREEN_TIMEOUT,
                ),
                keySection(
                    R.string.ext_sec_display_enhance,
                    SettingsExtraKeys.DISPLAY_ENHANCE_AI,
                    SettingsExtraKeys.DISPLAY_ENHANCE_MEMC,
                    SettingsExtraKeys.DISPLAY_ENHANCE_SR,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_SYSTEM_PERFORMANCE,
            titleRes = R.string.feature_system_performance,
            sections = listOf(
                keySection(
                    R.string.section_system_entries,
                    KEY_SYSTEM_UPDATER,
                    KEY_BACKUP_POWER,
                    KEY_GAME_PERFORMANCE,
                    SettingsExtraKeys.ENTRY_HYPER_AI,
                    KEY_PACKAGE_SERVICE,
                ),
                keySection(
                    R.string.ext_sec_preload_wake,
                    SystemServerExtraKeys.DISABLE_APP_PRELOAD,
                    SystemServerExtraKeys.BYPASS_WAKE_PATH,
                ),
                keySection(
                    R.string.ext_sec_gms_doze,
                    GmsDozeFixKeys.MASTER,
                    GmsDozeFixKeys.SERVER,
                    GmsDozeFixKeys.POWERKEEPER,
                ),
                keySection(
                    R.string.ext_sec_dev_entries,
                    SettingsExtraKeys.DEV_FREEZER_SHOW,
                    SettingsExtraKeys.DEV_SPEED_MODE_SHOW,
                    SettingsExtraKeys.DEV_PEAK_FPS_SHOW,
                ),
                keySection(
                    R.string.ext_sec_pms_flags,
                    SystemServerExtraKeys.SPEED_INSTALL_V2,
                    SystemServerExtraKeys.BYPASS_UNKNOWN_SOURCES,
                ),
                keySection(
                    R.string.ext_sec_protected_apps,
                    SystemServerExtraKeys.PROTECTED_DISABLE_BYPASS,
                    SystemServerExtraKeys.PROTECTED_FREEZE_ALLOW,
                    SystemServerExtraKeys.PROTECTED_DISABLE_GLOBAL,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_PACKAGE_SERVICE,
            titleRes = R.string.package_service_title,
            parentId = KEY_SYSTEM_PERFORMANCE,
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
            titleRes = R.string.feature_network_communication,
            sections = listOf(
                keySection(
                    R.string.net_section_mobile,
                    KEY_FIVE_G,
                    PhoneKeys.NETWORK_MODE_MENU,
                    NfcKeys.DISABLE_SOUND,
                ),
                keySection(
                    R.string.net_section_dual_sim,
                    PhoneKeys.SMART_DUAL_SIM,
                    PhoneKeys.VICE_SLOT_VOLTE_DATA,
                ),
                keySection(R.string.net_section_wlan, SettingsExtraKeys.WIFI_PASSWORD_VIEW),
                keySection(
                    R.string.ext_sec_net_boost,
                    SettingsExtraKeys.LINK_TURBO_RELAX,
                    SystemServerExtraKeys.LINK_TURBO_TOAST_HIDE,
                ),
                keySection(R.string.net_section_vpn, SettingsExtraKeys.MORE_VPN_TYPES),
                keySection(
                    R.string.net_section_device_hotspot_name,
                    DeviceNameBypassKeys.MASTER,
                    DeviceNameBypassKeys.SETTINGS_SIDE,
                    DeviceNameBypassKeys.SERVER_SIDE,
                ),
            ),
        ),
        CatalogPage(
            id = KEY_SECURITY_PRIVACY,
            titleRes = R.string.feature_security_privacy,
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
                    SettingsExtraKeys.A11Y_DIRECT_PAGE,
                    SettingsExtraKeys.A11Y_AUTO_GRANT,
                    SettingsExtraKeys.A11Y_WHITELIST,
                ),
                keySection(
                    R.string.security_section_file_storage,
                    ExternalStorageExtraKeys.DISABLE_FOLDER_CANT_USE,
                ),
                keySection(R.string.security_section_installer, KEY_PACKAGE_INSTALLER),
            ),
        ),
        CatalogPage(
            id = KEY_DEVICE_CONNECT,
            titleRes = R.string.device_connect,
            sections = listOf(
                keySection(0, KEY_CROSS_DEVICE, KEY_MIRROR, KEY_DEVICE_CENTER, KEY_CARLINK),
                keySection(R.string.connect_section_share, MiShareKeys.NO_AUTO_TURN_OFF),
            ),
        ),
        CatalogPage(
            id = KEY_WALLPAPER,
            titleRes = R.string.wallpaper_page_title,
            parentId = KEY_DISPLAY_SCREEN,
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
            titleRes = R.string.section_split_window,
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
        ),
        CatalogPage(
            id = KEY_SYSTEM_UPDATER,
            titleRes = R.string.section_system_updater,
            parentId = KEY_SYSTEM_PERFORMANCE,
            sections = appSections(AppSpecPage.UpdaterBasic) + appSections(AppSpecPage.UpdaterAdvanced),
        ),
        CatalogPage(
            id = KEY_BACKUP_POWER,
            titleRes = R.string.backup_power_title,
            parentId = KEY_SYSTEM_PERFORMANCE,
            sections = appSections(AppSpecPage.PowerKeeperBackground),
        ),
        CatalogPage(
            id = KEY_GAME_PERFORMANCE,
            titleRes = R.string.section_joyose,
            parentId = KEY_SYSTEM_PERFORMANCE,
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
            titleRes = R.string.package_installer_title,
            parentId = KEY_SECURITY_PRIVACY,
            sections = AppExtrasSpecs.installerSections().map { specSection(it.titleRes, it.specs) },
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
                keySection(R.string.cross_section_notification, ConnectKeys.CROSS_DEVICE_NOTIFICATION),
                keySection(
                    R.string.cross_section_mi_share_power,
                    SecurityCenterExtraKeys.MISHARE_POWER_SAVE_BLOCK,
                ),
            ),
            crossDeviceSettingsAction = true,
        ),
        CatalogPage(
            id = KEY_DEVICE_CENTER,
            titleRes = R.string.section_device_center,
            parentId = KEY_DEVICE_CONNECT,
            sections = listOf(
                keySection(R.string.device_center_section_load, KEY_DEVICE_CENTER_FAST_LOAD),
                keySection(
                    R.string.device_center_section_layout,
                    KEY_DEVICE_CENTER_HIDE_MORE,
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
            id = KEY_MIRROR,
            titleRes = R.string.mirror_page_title,
            parentId = KEY_DEVICE_CONNECT,
            sections = listOf(
                keySection(R.string.mirror_section_window, MirrorKeys.FLOATING_WINDOW),
                keySection(
                    R.string.mirror_section_style,
                    MirrorKeys.FLOATING_RADIUS,
                    MirrorKeys.HIDE_POLE,
                ),
                keySection(R.string.mirror_section_behavior, MirrorKeys.MINIMIZE_ON_SHADE),
                keySection(R.string.mirror_section_refresh, MirrorKeys.REFRESH_RATE, MirrorKeys.REFRESH_RATE_VALUE),
            ),
        ),
        CatalogPage(
            id = KEY_CARLINK,
            titleRes = R.string.section_carlink,
            parentId = KEY_DEVICE_CONNECT,
            sections = appSections(AppSpecPage.CarLink),
        )
    )
}
