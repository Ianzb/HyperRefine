package cn.ianzb.hyperrefine.ui.screen.features

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.misound.AppVolumeKeys
import cn.ianzb.hyperrefine.hook.systemui.radius.CcRadiusKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType

/** 控制中心「圆角调整」配置项：总开关 + 组件/背景统一圆角 + 各子项自定义。 */
internal fun ccRadiusSpecs(systemUi: List<String>): List<OptionSpec> = buildList {
    add(
        OptionSpec(
            key = KEY_CC_RADIUS,
            type = OptionType.ARROW,
            titleRes = R.string.cc_radius_title,
        )
    )
    add(
        OptionSpec(
            key = CcRadiusKeys.MASTER,
            type = OptionType.SWITCH,
            titleRes = R.string.cc_radius_title,
            summaryRes = R.string.cc_radius_master_summary,
            defaultBoolean = false,
            targetPackages = systemUi,
            showStatus = true,
        )
    )
    add(
        ccRadiusUnifiedSpec(
            key = CcRadiusKeys.COMPONENT,
            titleRes = R.string.cc_radius_component,
            summaryRes = R.string.cc_radius_component_summary,
            defaultFloat = CcRadiusKeys.DEFAULT_COMPONENT,
            systemUi = systemUi,
        )
    )
    add(
        ccRadiusUnifiedSpec(
            key = CcRadiusKeys.BACKGROUND,
            titleRes = R.string.cc_radius_background,
            summaryRes = R.string.cc_radius_background_summary,
            defaultFloat = CcRadiusKeys.DEFAULT_BACKGROUND,
            systemUi = systemUi,
        )
    )
    CcRadiusKeys.ITEMS.forEach { item ->
        val isAppVolume = item == CcRadiusKeys.APP_VOLUME_PANEL || item == CcRadiusKeys.APP_VOLUME_BAR
        add(
            OptionSpec(
                key = CcRadiusKeys.valueKey(item),
                type = OptionType.SLIDER,
                titleRes = ccRadiusItemTitle(item),
                summaryRes = if (isAppVolume) {
                    R.string.cc_radius_app_volume_summary
                } else {
                    R.string.cc_radius_item_summary
                },
                defaultFloat = CcRadiusKeys.itemValueDefault(item),
                sliderMin = 0f,
                sliderMax = 60f,
                sliderStep = 1f,
                sliderDecimals = 0,
                sliderUnitRes = R.string.cc_radius_unit,
                sliderValueLabelRes = ccRadiusItemTitle(item),
                targetPackages = if (isAppVolume) listOf(AppVolumeKeys.TARGET_PACKAGE) else systemUi,
                // 单项自定义不依赖总开关：总开关关闭时仍可单独启用并生效。
                masterKey = CcRadiusKeys.customKey(item),
                masterDefault = CcRadiusKeys.itemCustomDefault(item),
            )
        )
    }
}

private fun ccRadiusUnifiedSpec(
    key: String,
    titleRes: Int,
    summaryRes: Int,
    defaultFloat: Float,
    systemUi: List<String>,
): OptionSpec = OptionSpec(
    key = key,
    type = OptionType.SLIDER,
    titleRes = titleRes,
    summaryRes = summaryRes,
    defaultFloat = defaultFloat,
    sliderMin = 0f,
    sliderMax = 60f,
    sliderStep = 1f,
    sliderDecimals = 0,
    sliderUnitRes = R.string.cc_radius_unit,
    sliderValueLabelRes = titleRes,
    targetPackages = systemUi,
    dependsOn = CcRadiusKeys.MASTER,
)

private fun ccRadiusItemTitle(item: String): Int = when (item) {
    CcRadiusKeys.HORIZONTAL_TILE -> R.string.cc_radius_horizontal_tile
    CcRadiusKeys.SMALL_TILE -> R.string.cc_radius_small_tile
    CcRadiusKeys.MEDIA -> R.string.cc_radius_media
    CcRadiusKeys.SLIDER_L1 -> R.string.cc_radius_slider_l1
    CcRadiusKeys.BRIGHTNESS_L2 -> R.string.cc_radius_brightness_l2
    CcRadiusKeys.SIDE_VOLUME_L1 -> R.string.cc_radius_side_volume_l1
    CcRadiusKeys.SIDE_VOLUME_L2 -> R.string.cc_radius_side_volume_l2
    CcRadiusKeys.CC_VOLUME_L2 -> R.string.cc_radius_cc_volume_l2
    CcRadiusKeys.RINGER -> R.string.cc_radius_ringer
    CcRadiusKeys.TIMER -> R.string.cc_radius_timer
    CcRadiusKeys.DEVICE_CENTER -> R.string.cc_radius_device_center
    CcRadiusKeys.APP_VOLUME_BAR -> R.string.cc_radius_app_volume_bar
    CcRadiusKeys.BRIGHTNESS_L2_BG -> R.string.cc_radius_brightness_l2_bg
    CcRadiusKeys.MEDIA_L2_BG -> R.string.cc_radius_media_l2_bg
    CcRadiusKeys.DETAIL_BG -> R.string.cc_radius_detail_bg
    CcRadiusKeys.CC_VOLUME_L2_BG -> R.string.cc_radius_cc_volume_l2_bg
    CcRadiusKeys.SIDE_VOLUME_L2_BG -> R.string.cc_radius_side_volume_l2_bg
    CcRadiusKeys.APP_VOLUME_PANEL -> R.string.cc_radius_app_volume_panel
    else -> R.string.cc_radius_horizontal_tile
}
