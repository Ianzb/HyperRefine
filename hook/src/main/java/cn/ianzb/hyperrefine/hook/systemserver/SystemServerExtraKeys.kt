package cn.ianzb.hyperrefine.hook.systemserver

object SystemServerExtraKeys {
    const val TARGET = "system"

    const val CLIPBOARD_TOAST_BLOCK = "clipboard_access_toast_block"
    const val APP_LINK_VERIFY_BYPASS = "app_link_verify_bypass"

    const val CLEAN_SHARE_MENU = "clean_share_menu_enable"
    const val CLEAN_OPEN_MENU = "clean_open_menu_enable"
    const val CLEAN_PROCESS_TEXT_MENU = "clean_process_text_menu_enable"
    const val CLEAN_SHARE_MENU_PACKAGES = "clean_share_menu_packages"
    const val CLEAN_OPEN_MENU_PACKAGES = "clean_open_menu_packages"
    const val CLEAN_PROCESS_TEXT_MENU_PACKAGES = "clean_process_text_menu_packages"

    const val OVERLAY_NOTIFICATION_BLOCK = "overlay_display_notification_block"
    const val SCREENSHOT_CHORD_NO_DELAY = "screenshot_chord_no_delay"

    const val SAFE_VOLUME_MODE = "safe_media_volume_mode"
    const val SAFE_VOLUME_DEFAULT = "default"
    const val SAFE_VOLUME_ALL = "all"
    const val SAFE_VOLUME_HEADSET = "headset"

    const val DEFAULT_VOLUME_STREAM = "volume_default_stream"
    const val STREAM_DEFAULT = "default"
    const val STREAM_RING = "ring"
    const val STREAM_MEDIA = "media"
    const val STREAM_NOTIFICATION = "notification"

    const val CLIPBOARD_BG_WHITELIST_ENABLE = "clipboard_background_whitelist_enable"
    const val CLIPBOARD_BG_WHITELIST_PACKAGES = "clipboard_background_whitelist_packages"

    const val PMS_BYPASS_LOW_API = "pms_bypass_low_target_sdk"
    const val PMS_ALLOW_SYSTEM_UPDATE = "pms_allow_system_app_update"
    const val PMS_DISABLE_PERSISTENT = "pms_disable_persistent_install"

    const val FORCE_MI_STORE_BYPASS = "force_mi_store_bypass"
    const val MARKET_OPEN_FREEFORM = "market_open_in_freeform"
    const val FORCE_DOWNLOADUI_BYPASS = "force_downloadui_bypass"

    const val DISABLE_APP_PRELOAD = "disable_app_preload"
    const val BYPASS_WAKE_PATH = "bypass_wake_path_checker"

    const val FREEFORM_BLACKLIST_BYPASS = "freeform_blacklist_bypass"
    const val FREEFORM_BUBBLE = "freeform_bubble_enable"
    const val FREEFORM_MAX_STACK = "freeform_max_stack_relax"
    const val FREEFORM_PIN_FOREGROUND = "freeform_pin_foreground"

    const val FREEFORM_JUMP = "freeform_jump"
    const val FREEFORM_JUMP_SHARE = "freeform_jump_share"
    const val FREEFORM_JUMP_DEFAULT_MODE = "freeform_jump_default_mode"
    const val FREEFORM_JUMP_DEFAULT_PACKAGES = "freeform_jump_default_packages"
    const val FREEFORM_JUMP_MODE_SCENE = "scene"
    const val FREEFORM_JUMP_MODE_SELECTED = "selected"
    const val FREEFORM_JUMP_MODE_ALL = "all"
    const val EXTRA_OPEN_IN_FREEFORM = "cn.ianzb.hyperrefine.extra.OPEN_IN_FREEFORM"

    const val ALLOW_ALL_ROTATIONS = "allow_all_rotations"
    const val ALLOW_SCREEN_CAPTURE = "allow_screen_capture"
    const val LINK_TURBO_TOAST_HIDE = "link_turbo_toast_hide"
    const val SPEED_INSTALL_V2 = "speed_install_v2"
    const val FORCE_DARK_ALL_APPS = "force_dark_all_apps"
    const val DISABLE_GLOBAL_WATERMARK = "disable_miui_watermark"

    const val CORE_PATCH_ENABLE = "system_framework_core_patch_enable"
    const val CORE_PATCH_DOWNGR = "system_framework_core_patch_downgr"
    const val CORE_PATCH_AUTH_CREAK = "system_framework_core_patch_auth_creak"
    const val CORE_PATCH_DISABLE_INTEGRITY = "system_framework_core_patch_disable_integrity"
    const val CORE_PATCH_SHARED_USER = "system_framework_core_patch_shared_user"
    const val CORE_PATCH_DIGEST_CREAK = "system_framework_core_patch_digest_creak"
    const val CORE_PATCH_EXACT_SIGNATURE_CHECK = "system_framework_core_patch_exact_signature_check"
    const val CORE_PATCH_USE_PRE_SIGNATURE = "system_framework_core_patch_use_pre_signature"
    const val CORE_PATCH_DISABLE_VERIFICATION_AGENT = "system_framework_disable_verification_agent"
    const val CORE_PATCH_UNLOSS_FINGERPRINT = "system_framework_core_patch_unloss_fingerprint"
    const val CORE_PATCH_BYPASS_MIN_SDK = "system_framework_core_patch_bypass_min_sdk"
    const val CORE_PATCH_DISABLE_DEVELOPER_VERIFICATION = "system_framework_core_patch_disable_developer_verification"
    const val CORE_PATCH_DISABLE_HYPEROS_ADB_INSTALL = "system_framework_core_patch_disable_hyperos_adb_install_restrictions"

    const val PROTECTED_DISABLE_BYPASS = "protected_app_disable_bypass"
    const val BYPASS_UNKNOWN_SOURCES = "bypass_unknown_sources_restrictions"
    const val ALLOW_UNTRUSTED_TOUCH = "allow_untrusted_touch"
    const val DISABLE_72H_PIN_VERIFY = "disable_72h_pin_verify"

    const val PROTECTED_FREEZE_ALLOW = "protected_app_freeze_allow"
    const val PROTECTED_DISABLE_GLOBAL = "protected_app_disable_global"

    const val BYPASS_ISOLATION_VIOLATION = "bypass_isolation_violation"
}
