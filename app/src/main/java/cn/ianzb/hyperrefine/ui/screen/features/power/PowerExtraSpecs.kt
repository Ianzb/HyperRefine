package cn.ianzb.hyperrefine.ui.screen.features.power

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.powerkeeper.GmsDozeFixKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType

/** power 领域扩展配置项声明（key 与 Hook 侧 Keys 常量一致）。 */
internal object PowerExtraSpecs {

    fun all(): List<OptionSpec> = listOf(
        OptionSpec(
            key = GmsDozeFixKeys.MASTER,
            type = OptionType.SWITCH,
            titleRes = R.string.pwr_ext_gms_doze_master,
            summaryRes = R.string.pwr_ext_gms_doze_master_summary,
            defaultBoolean = false,
            targetPackages = listOf("com.miui.powerkeeper", "system"),
        ),
        OptionSpec(
            key = GmsDozeFixKeys.SERVER,
            type = OptionType.SWITCH,
            titleRes = R.string.pwr_ext_gms_doze_server,
            summaryRes = R.string.pwr_ext_gms_doze_server_summary,
            defaultBoolean = true,
            showStatus = true,
            targetPackages = listOf("system"),
            dependsOn = GmsDozeFixKeys.MASTER,
        ),
        OptionSpec(
            key = GmsDozeFixKeys.POWERKEEPER,
            type = OptionType.SWITCH,
            titleRes = R.string.pwr_ext_gms_doze_pk,
            summaryRes = R.string.pwr_ext_gms_doze_pk_summary,
            defaultBoolean = true,
            showStatus = true,
            targetPackages = listOf("com.miui.powerkeeper"),
            dependsOn = GmsDozeFixKeys.MASTER,
        ),
    )
}
