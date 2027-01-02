package cn.ianzb.hyperrefine.hook.camera

/**
 * 相机模块配置键与目标包名。
 *
 * 键名需与 App 侧 OptionSpec.key 保持一致。
 */
object CameraKeys {
    const val TARGET_PACKAGE = "com.android.camera"
    const val SUPPORTED_VERSION = "6.7.000500.0"

    const val PALETTE_CAMERA = "b3_camera_palette_camera"
    const val CAMERA_LEICA_UI = "b3_camera_leica_ui"
    const val CAMERA_LEICA_VIBRANT = "b3_camera_leica_vibrant"
    const val CAMERA_LEGENDARY_MOMENT = "b3_camera_legendary_moment"
    const val CAMERA_WATERMARK_UNLOCK = "b3_camera_watermark_unlock"
    const val CAMERA_HIDE_COMPOSITION_GUIDE = "b3_camera_hide_composition_guide"
    const val CAMERA_MODE_EDIT_UNLOCK = "b3_camera_mode_edit_unlock"
    const val ENABLE_LAB = "b3_camera_enable_lab"
    const val UNLOCK_EYE_TRACKING = "b3_camera_unlock_eye_tracking"
    const val UNLOCK_ULTRA_QUALITY = "b3_camera_unlock_ultra_quality"

    const val UNLOCK_MODE_AI_WATERMARK = "b3_camera_unlock_mode_ai_watermark"
    const val UNLOCK_MODE_NIGHT = "b3_camera_unlock_mode_night"
    const val UNLOCK_MODE_MOON = "b3_camera_unlock_mode_moon"
    const val UNLOCK_MODE_STREET = "b3_camera_unlock_mode_street"
    const val UNLOCK_MODE_CINEMATIC = "b3_camera_unlock_mode_cinematic"
    const val UNLOCK_MODE_POLAROID = "b3_camera_unlock_mode_polaroid"
    const val UNLOCK_MODE_PIXEL = "b3_camera_unlock_mode_pixel"
    const val UNLOCK_MODE_DOC = "b3_camera_unlock_mode_doc"
    const val UNLOCK_MODE_CLONE = "b3_camera_unlock_mode_clone"
    const val UNLOCK_MODE_ID_PHOTO = "b3_camera_unlock_mode_id_photo"

    const val M10R_DOWNLOAD = "b3_camera_m10r_download"
    const val M10R_UNINSTALL = "b3_camera_m10r_uninstall"

    const val CUSTOM_WATERMARK_ENABLE = "b3_camera_custom_watermark_enable"
    const val CUSTOM_WATERMARK_BRAND = "b3_camera_custom_watermark_brand"
    const val CUSTOM_WATERMARK_MODEL = "b3_camera_custom_watermark_model"

    /** 旧版强制云端水印键，仅用于一次性迁移到「解锁全部水印」。 */
    const val LEGACY_FORCE_CLOUD_WATERMARK = "b3_camera_force_cloud_watermark"

    const val DEFAULT_CUSTOM_WATERMARK_BRAND = ""
    const val DEFAULT_CUSTOM_WATERMARK_MODEL = ""
}
