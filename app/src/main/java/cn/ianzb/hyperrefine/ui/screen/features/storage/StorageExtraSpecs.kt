package cn.ianzb.hyperrefine.ui.screen.features.storage

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.externalstorage.ExternalStorageExtraKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType

/** storage 领域扩展配置项声明（key 与 Hook 侧 Keys 常量一致）。 */
internal object StorageExtraSpecs {

    fun all(): List<OptionSpec> = listOf(
        OptionSpec(
            key = ExternalStorageExtraKeys.DISABLE_FOLDER_CANT_USE,
            type = OptionType.SWITCH,
            titleRes = R.string.sto_ext_ext_folder_relax,
            summaryRes = R.string.sto_ext_ext_folder_relax_summary,
            defaultBoolean = false,
            showStatus = true,
            targetPackages = listOf("com.android.externalstorage"),
        ),
    )
}
