package cn.ianzb.hyperrefine.hook.carlink

/**
 * CarLink 相关功能配置键。
 *
 * Hook 侧 [cn.ianzb.hyperrefine.hook.base.BaseHook.key] 与 App 侧 `OptionSpec.key` 共用本常量。
 */
object CarLinkKeys {

    const val TARGET_PACKAGE = "com.miui.carlink"

    /** 自定义体验应用总开关。 */
    const val EXPERIENCE_APPS_ENABLE = "b3_carlink_experience_apps_enable"

    /** appMode = 4 的应用包名列表。 */
    const val EXPERIENCE_APPS_MODE_4 = "b3_carlink_experience_apps_mode_4"

    /** appMode = 6 的应用包名列表。 */
    const val EXPERIENCE_APPS_MODE_6 = "b3_carlink_experience_apps_mode_6"

    /** appMode = 7 的应用包名列表。 */
    const val EXPERIENCE_APPS_MODE_7 = "b3_carlink_experience_apps_mode_7"

    /** 强制使用手机版地图。 */
    const val PREFER_PHONE_MAP = "b3_carlink_prefer_phone_map"
}
