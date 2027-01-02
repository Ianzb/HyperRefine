package cn.ianzb.hyperrefine.hook.mediaeditor

/**
 * 媒体编辑模块配置键与目标包名。
 *
 * 键名需与 App 侧 `OptionSpec.key` 保持一致；全部开关默认关闭。
 */
object MediaEditorKeys {
    const val TARGET_PACKAGE = "com.miui.mediaeditor"
    const val PREFIX = "b3_mediaeditor_"

    const val UNLOCK_AIGC = PREFIX + "unlock_aigc"
    const val UNLOCK_MIN_CROP = PREFIX + "unlock_min_crop"

    const val PALETTE_EDITOR = PREFIX + "palette_editor"
    const val MONOPAN_TEST = PREFIX + "monopan_test"
    const val MONOPAN_RENDER = PREFIX + "monopan_render"
    const val LOCAL_MONOPAN = PREFIX + "local_monopan"

    const val CUSTOM_WATERMARK_ENABLE = PREFIX + "custom_watermark_enable"
    const val CUSTOM_WATERMARK_BRAND = PREFIX + "custom_watermark_brand"
    const val CUSTOM_WATERMARK_MODEL = PREFIX + "custom_watermark_model"
    const val DEFAULT_CUSTOM_WATERMARK_BRAND = ""
    const val DEFAULT_CUSTOM_WATERMARK_MODEL = ""

    const val UNLOCK_CUSTOM_FRAMES = PREFIX + "unlock_custom_frames"
    const val FRAME_LEICA = PREFIX + "frame_leica"
    const val FRAME_REDMI = PREFIX + "frame_redmi"
    const val FRAME_POCO = PREFIX + "frame_poco"
    const val FRAME_OTHER = PREFIX + "frame_other"
    const val FORCE_CLOUD_WATERMARK = PREFIX + "force_cloud_watermark"

    const val UNLOCK_DISNEY = PREFIX + "unlock_disney"
    const val DISNEY_MICKEY = PREFIX + "disney_mickey"
    const val DISNEY_LOTSO = PREFIX + "disney_lotso"
    const val DISNEY_PRINCESS = PREFIX + "disney_princess"

    /** 所有布尔开关键（不含品牌 / 型号文本键）。 */
    val BOOLEAN_KEYS = listOf(
        UNLOCK_AIGC,
        UNLOCK_MIN_CROP,
        PALETTE_EDITOR,
        LOCAL_MONOPAN,
        CUSTOM_WATERMARK_ENABLE,
        UNLOCK_CUSTOM_FRAMES,
        FRAME_LEICA,
        FRAME_REDMI,
        FRAME_POCO,
        FRAME_OTHER,
        FORCE_CLOUD_WATERMARK,
        UNLOCK_DISNEY,
        DISNEY_MICKEY,
        DISNEY_LOTSO,
        DISNEY_PRINCESS,
    )

    /** 本模块全部配置键。 */
    val ALL = listOf(
        UNLOCK_AIGC,
        UNLOCK_MIN_CROP,
        PALETTE_EDITOR,
        LOCAL_MONOPAN,
        CUSTOM_WATERMARK_ENABLE,
        CUSTOM_WATERMARK_BRAND,
        CUSTOM_WATERMARK_MODEL,
        UNLOCK_CUSTOM_FRAMES,
        FRAME_LEICA,
        FRAME_REDMI,
        FRAME_POCO,
        FRAME_OTHER,
        FORCE_CLOUD_WATERMARK,
        UNLOCK_DISNEY,
        DISNEY_MICKEY,
        DISNEY_LOTSO,
        DISNEY_PRINCESS,
    )
}
