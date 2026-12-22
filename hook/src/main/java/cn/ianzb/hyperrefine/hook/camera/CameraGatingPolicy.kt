package cn.ianzb.hyperrefine.hook.camera

/**
 * 相机 hook 的纯 JVM 开关判定策略。
 */
object CameraGatingPolicy {
    const val LAB_OPTIONS_PROPERTY = "camera.lab.options"

    fun shouldForceLabOption(enabled: Boolean, propertyName: String?): Boolean =
        enabled && propertyName == LAB_OPTIONS_PROPERTY

    /** 眼部追踪解锁依赖实验室总开关，两者同时开启时才生效。 */
    fun isEyeTrackingActive(labEnabled: Boolean, eyeTrackingEnabled: Boolean): Boolean =
        labEnabled && eyeTrackingEnabled

    /** 仅拦截 JSON 中的 limitation 相关字段（如 limitation、name_length_limitation）。 */
    fun isWatermarkLimitationKey(key: String?): Boolean =
        key != null && key.contains("limitation", ignoreCase = true)
}
