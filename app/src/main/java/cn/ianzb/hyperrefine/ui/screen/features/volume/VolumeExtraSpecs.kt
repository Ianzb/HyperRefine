package cn.ianzb.hyperrefine.ui.screen.features.volume

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.systemserver.SystemServerExtraKeys
import cn.ianzb.hyperrefine.hook.volume.MediaVolumeStepsKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType

/** volume 领域扩展配置项声明（key 与 Hook 侧 Keys 常量一致）。 */
internal object VolumeExtraSpecs {

    fun all(): List<OptionSpec> = listOf(
        OptionSpec(
            key = SystemServerExtraKeys.SAFE_VOLUME_MODE,
            type = OptionType.DROPDOWN,
            titleRes = R.string.vol_ext_safe_volume,
            summaryRes = R.string.vol_ext_safe_volume_summary,
            defaultString = "default",
            entryResIds = listOf(R.string.vol_ext_safe_volume_opt_0, R.string.vol_ext_safe_volume_opt_1, R.string.vol_ext_safe_volume_opt_2),
            entryValues = listOf(SystemServerExtraKeys.SAFE_VOLUME_DEFAULT, SystemServerExtraKeys.SAFE_VOLUME_ALL, SystemServerExtraKeys.SAFE_VOLUME_HEADSET),
            targetPackages = listOf("system"),
        ),
        OptionSpec(
            key = SystemServerExtraKeys.DEFAULT_VOLUME_STREAM,
            type = OptionType.DROPDOWN,
            titleRes = R.string.vol_ext_def_vol_stream,
            summaryRes = R.string.vol_ext_def_vol_stream_summary,
            defaultString = "default",
            entryResIds = listOf(R.string.vol_ext_def_vol_stream_opt_0, R.string.vol_ext_def_vol_stream_opt_1, R.string.vol_ext_def_vol_stream_opt_2, R.string.vol_ext_def_vol_stream_opt_3),
            entryValues = listOf(SystemServerExtraKeys.STREAM_DEFAULT, SystemServerExtraKeys.STREAM_RING, SystemServerExtraKeys.STREAM_MEDIA, SystemServerExtraKeys.STREAM_NOTIFICATION),
            targetPackages = listOf("system"),
        ),
        OptionSpec(
            key = MediaVolumeStepsKeys.MASTER,
            type = OptionType.SWITCH,
            titleRes = R.string.vol_ext_vol_steps_master,
            summaryRes = R.string.vol_ext_vol_steps_master_summary,
            defaultBoolean = false,
            targetPackages = listOf("system", "com.android.systemui"),
        ),
        OptionSpec(
            key = MediaVolumeStepsKeys.STEPS,
            type = OptionType.SLIDER,
            titleRes = R.string.vol_ext_vol_steps_val,
            summaryRes = R.string.vol_ext_vol_steps_val_summary,
            defaultFloat = 15f,
            sliderMin = 15f,
            sliderMax = 29f,
            sliderStep = 1f,
            sliderDecimals = 0,
            sliderUnitRes = R.string.ext_unit_step,
            sliderValueLabelRes = R.string.vol_ext_vol_steps_val,
            targetPackages = listOf("system", "com.android.systemui"),
            dependsOn = MediaVolumeStepsKeys.MASTER,
        ),
    )
}
