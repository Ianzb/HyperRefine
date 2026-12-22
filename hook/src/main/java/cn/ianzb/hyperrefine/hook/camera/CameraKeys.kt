package cn.ianzb.hyperrefine.hook.camera

/**
 * 相机模块配置键与目标包名。
 *
 * 键名需与 App 侧 OptionSpec.key 保持一致。
 */
object CameraKeys {
    const val TARGET_PACKAGE = "com.android.camera"

    const val CUSTOM_WATERMARK_ENABLE = "b3_camera_custom_watermark_enable"
    const val CUSTOM_WATERMARK_BRAND = "b3_camera_custom_watermark_brand"
    const val CUSTOM_WATERMARK_MODEL = "b3_camera_custom_watermark_model"

    const val FORCE_CLOUD_WATERMARK = "b3_camera_force_cloud_watermark"
    const val UNLOCK_ULTRA_QUALITY = "b3_camera_unlock_ultra_quality"
    const val ENABLE_LAB = "b3_camera_enable_lab"
    const val UNLOCK_EYE_TRACKING = "b3_camera_unlock_eye_tracking"

    const val DEFAULT_CUSTOM_WATERMARK_BRAND = ""
    const val DEFAULT_CUSTOM_WATERMARK_MODEL = ""
}
