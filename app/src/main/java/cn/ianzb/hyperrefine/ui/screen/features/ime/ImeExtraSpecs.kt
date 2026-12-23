package cn.ianzb.hyperrefine.ui.screen.features.ime

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.sogou.FullImeListKeys
import cn.ianzb.hyperrefine.hook.sogou.ImeExtraKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType

/** ime 领域扩展配置项声明（key 与 Hook 侧 Keys 常量一致）。 */
internal object ImeExtraSpecs {

    fun all(): List<OptionSpec> = listOf(
        OptionSpec(
            key = FullImeListKeys.MASTER,
            type = OptionType.SWITCH,
            titleRes = R.string.ime_ext_ime_list_master,
            summaryRes = R.string.ime_ext_ime_list_master_summary,
            defaultBoolean = false,
            targetPackages = listOf("system", "com.sohu.inputmethod.sogou.xiaomi"),
        ),
        OptionSpec(
            key = FullImeListKeys.SYSTEM_SIDE,
            type = OptionType.SWITCH,
            titleRes = R.string.ime_ext_ime_list_sys,
            summaryRes = R.string.ime_ext_ime_list_sys_summary,
            defaultBoolean = true,
            showStatus = true,
            targetPackages = listOf("system"),
            dependsOn = FullImeListKeys.MASTER,
        ),
        OptionSpec(
            key = FullImeListKeys.IME_SIDE_LIST,
            type = OptionType.SWITCH,
            titleRes = R.string.ime_ext_ime_list_side,
            summaryRes = R.string.ime_ext_ime_list_side_summary,
            defaultBoolean = true,
            targetPackages = listOf("com.sohu.inputmethod.sogou.xiaomi"),
            dependsOn = FullImeListKeys.MASTER,
        ),
        OptionSpec(
            key = FullImeListKeys.IME_HEIGHT_UNLOCK,
            type = OptionType.SWITCH,
            titleRes = R.string.ime_ext_ime_height_unlock,
            summaryRes = R.string.ime_ext_ime_height_unlock_summary,
            defaultBoolean = false,
            targetPackages = listOf("com.sohu.inputmethod.sogou.xiaomi"),
        ),
        OptionSpec(
            key = ImeExtraKeys.MIUI_BOTTOM_STYLE,
            type = OptionType.SWITCH,
            titleRes = R.string.ime_ext_ime_miui_style,
            summaryRes = R.string.ime_ext_ime_miui_style_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.sohu.inputmethod.sogou.xiaomi"),
        ),
        OptionSpec(
            key = ImeExtraKeys.SOGOU_CLIPBOARD_LIMIT,
            type = OptionType.SWITCH,
            titleRes = R.string.ime_ext_sogou_clip_limit,
            summaryRes = R.string.ime_ext_sogou_clip_limit_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.sohu.inputmethod.sogou.xiaomi"),
        ),
    )
}
