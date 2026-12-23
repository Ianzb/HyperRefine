package cn.ianzb.hyperrefine.ui.screen.features.notification

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.systemserver.SystemServerExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.notification.NotificationExtraKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType

/** notification 领域扩展配置项声明（key 与 Hook 侧 Keys 常量一致）。 */
internal object NotificationExtraSpecs {

    fun all(): List<OptionSpec> = listOf(
        OptionSpec(
            key = NotificationExtraKeys.MEDIA_CUSTOM_ACTIONS_UNLOCK,
            type = OptionType.SWITCH,
            titleRes = R.string.ntf_ext_media_custom_act,
            summaryRes = R.string.ntf_ext_media_custom_act_summary,
            defaultBoolean = false,
            targetPackages = listOf("com.android.systemui"),
        ),
        OptionSpec(
            key = NotificationExtraKeys.CHANNEL_MENU_REDIRECT,
            type = OptionType.SWITCH,
            titleRes = R.string.ntf_ext_notif_channel_menu,
            summaryRes = R.string.ntf_ext_notif_channel_menu_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.android.systemui"),
        ),
        OptionSpec(
            key = NotificationExtraKeys.FREE_FORM_SLIDE,
            type = OptionType.SWITCH,
            titleRes = R.string.ntf_ext_notif_freeform,
            summaryRes = R.string.ntf_ext_notif_freeform_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.android.systemui"),
        ),
        OptionSpec(
            key = NotificationExtraKeys.SCREEN_ON_SILENT,
            type = OptionType.SWITCH,
            titleRes = R.string.ntf_ext_notif_screen_silent,
            summaryRes = R.string.ntf_ext_notif_screen_silent_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.android.systemui"),
        ),
        OptionSpec(
            key = NotificationExtraKeys.ZEN_SOUND_FIX,
            type = OptionType.SWITCH,
            titleRes = R.string.ntf_ext_notif_zen_fix,
            summaryRes = R.string.ntf_ext_notif_zen_fix_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.android.systemui"),
        ),
        OptionSpec(
            key = NotificationExtraKeys.DEFAULT_EXPAND,
            type = OptionType.SWITCH,
            titleRes = R.string.ntf_ext_notif_def_expand,
            summaryRes = R.string.ntf_ext_notif_def_expand_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.android.systemui"),
        ),
        OptionSpec(
            key = NotificationExtraKeys.DEFAULT_EXPAND_PACKAGES,
            type = OptionType.PACKAGE_LIST,
            titleRes = R.string.ntf_ext_notif_def_expand_pkgs,
            summaryRes = R.string.ntf_ext_notif_def_expand_pkgs_summary,
            defaultString = "",
            targetPackages = listOf("com.android.systemui"),
            dependsOn = NotificationExtraKeys.DEFAULT_EXPAND,
        ),
        OptionSpec(
            key = NotificationExtraKeys.HEADS_UP_AUTO_COLLAPSE,
            type = OptionType.SWITCH,
            titleRes = R.string.ntf_ext_notif_hud_collapse,
            summaryRes = R.string.ntf_ext_notif_hud_collapse_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.android.systemui"),
        ),
        OptionSpec(
            key = NotificationExtraKeys.HEADS_UP_COLLAPSE_DELAY,
            type = OptionType.SLIDER,
            titleRes = R.string.ntf_ext_notif_hud_delay,
            summaryRes = R.string.ntf_ext_notif_hud_delay_summary,
            defaultFloat = 5f,
            sliderMin = 1f,
            sliderMax = 60f,
            sliderStep = 1f,
            sliderDecimals = 0,
            sliderUnitRes = R.string.ext_unit_sec,
            sliderValueLabelRes = R.string.ntf_ext_notif_hud_delay,
            targetPackages = listOf("com.android.systemui"),
            dependsOn = NotificationExtraKeys.HEADS_UP_AUTO_COLLAPSE,
        ),
        OptionSpec(
            key = SystemServerExtraKeys.OVERLAY_NOTIFICATION_BLOCK,
            type = OptionType.SWITCH,
            titleRes = R.string.ntf_ext_overlay_notif_block,
            summaryRes = R.string.ntf_ext_overlay_notif_block_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("system"),
        ),
    )
}
