package cn.ianzb.hyperrefine.ui.screen.features.statusbar

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.systemui.lockscreen.LockScreenExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarExtraKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType

/** statusbar 领域扩展配置项声明（key 与 Hook 侧 Keys 常量一致）。 */
internal object StatusBarExtraSpecs {

    fun all(): List<OptionSpec> = listOf(
        OptionSpec(
            key = StatusBarExtraKeys.DOUBLE_TAP_SLEEP,
            type = OptionType.SWITCH,
            titleRes = R.string.sb_ext_sb_double_tap,
            summaryRes = R.string.sb_ext_sb_double_tap_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.android.systemui"),
        ),
        OptionSpec(
            key = StatusBarExtraKeys.HIDE_BEFORE_SCREENSHOT,
            type = OptionType.SWITCH,
            titleRes = R.string.sb_ext_sb_hide_shot,
            summaryRes = R.string.sb_ext_sb_hide_shot_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.android.systemui", "com.miui.screenshot"),
        ),
        OptionSpec(
            key = StatusBarExtraKeys.BATTERY_HIDE_ICON,
            type = OptionType.SWITCH,
            titleRes = R.string.sb_ext_bat_hide_icon,
            summaryRes = R.string.sb_ext_bat_hide_icon_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.android.systemui"),
        ),
        OptionSpec(
            key = StatusBarExtraKeys.BATTERY_HIDE_DIGITAL,
            type = OptionType.SWITCH,
            titleRes = R.string.sb_ext_bat_hide_digital,
            summaryRes = R.string.sb_ext_bat_hide_digital_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.android.systemui"),
        ),
        OptionSpec(
            key = StatusBarExtraKeys.BATTERY_HIDE_PERCENT_MARK,
            type = OptionType.SWITCH,
            titleRes = R.string.sb_ext_bat_hide_mark,
            summaryRes = R.string.sb_ext_bat_hide_mark_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.android.systemui"),
        ),
        OptionSpec(
            key = StatusBarExtraKeys.BATTERY_HIDE_CHARGE,
            type = OptionType.SWITCH,
            titleRes = R.string.sb_ext_bat_hide_charge,
            summaryRes = R.string.sb_ext_bat_hide_charge_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.android.systemui"),
        ),
        OptionSpec(
            key = StatusBarExtraKeys.MOBILE_ACTIVITY,
            type = OptionType.SWITCH,
            titleRes = R.string.sb_ext_mobile_hide_activity,
            summaryRes = R.string.sb_ext_mobile_hide_activity_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.android.systemui"),
        ),
        OptionSpec(
            key = StatusBarExtraKeys.MOBILE_TYPE_TEXT_CUSTOM,
            type = OptionType.TEXT,
            titleRes = R.string.sb_ext_mobile_type_text,
            summaryRes = R.string.sb_ext_mobile_type_text_summary,
            defaultString = "",
            targetPackages = listOf("com.android.systemui"),
        ),
        OptionSpec(
            key = LockScreenExtraKeys.BLE_UNLOCK_TOAST_HIDE,
            type = OptionType.SWITCH,
            titleRes = R.string.sb_ext_ble_unlock_toast,
            summaryRes = R.string.sb_ext_ble_unlock_toast_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.android.systemui"),
        ),
    )
}
