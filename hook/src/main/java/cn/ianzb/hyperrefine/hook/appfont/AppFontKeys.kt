package cn.ianzb.hyperrefine.hook.appfont

/** 按应用字体大小 / 字重功能的配置键与取值范围（App 与 Hook 共用）。 */
object AppFontKeys {

    /** 按包名保存的配置串，每行 `package|scale|weight`。 */
    const val CONFIGS = "app_font_configs"

    const val SCALE_KEY = "app_font_scale"
    const val WEIGHT_KEY = "app_font_weight"

    const val DEFAULT_SCALE = 1.0f
    const val MIN_SCALE = 0.5f
    const val MAX_SCALE = 2.0f
    const val SCALE_STEP = 0.05f

    const val DEFAULT_WEIGHT = 400
    const val MIN_WEIGHT = 100
    const val MAX_WEIGHT = 900
    const val WEIGHT_STEP = 100

    const val SCALE_STEPS = 29
    const val WEIGHT_STEPS = 7

    /** 不参与按应用字体调整的核心进程 / 模块自身，也不在应用选择器中展示。 */
    val EXCLUDED_PACKAGES: Set<String> = setOf(
        "android",
        "com.android.systemui",
        "com.android.phone",
        "com.android.shell",
        "com.android.providers.settings",
        "com.lsposed.manager",
        "cn.ianzb.hyperrefine",
    )
}
