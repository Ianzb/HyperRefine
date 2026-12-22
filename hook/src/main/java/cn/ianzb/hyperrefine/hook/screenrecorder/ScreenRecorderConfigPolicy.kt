package cn.ianzb.hyperrefine.hook.screenrecorder

data class ScreenRecorderExtendedLimits(
    val maxFps: Int,
    val maxBitrateMbps: Int,
)

object ScreenRecorderConfigPolicy {
    val BASE_FPS_PRESET = intArrayOf(15, 24, 30, 48, 60, 90)
    val EXTENDED_FPS_PRESET = intArrayOf(15, 24, 30, 48, 60, 90, 120)
    val BASE_BITRATE_PRESET = intArrayOf(200, 100, 50, 32, 24, 16, 8, 6, 4, 1)
    val EXTENDED_BITRATE_PRESET = intArrayOf(1200, 800, 400, 200, 100, 50, 32, 24, 16, 8, 6, 4, 1)

    fun isBaseFpsPreset(values: IntArray?): Boolean =
        values != null && values.contentEquals(BASE_FPS_PRESET)

    fun isBaseBitratePreset(values: IntArray?): Boolean =
        values != null && values.contentEquals(BASE_BITRATE_PRESET)

    /** 硬件上限内取扩展档位最大帧率，且不降低应用原有上限。 */
    fun effectiveFpsMax(originalMax: Int, hardwareMaxFps: Int?): Int {
        if (hardwareMaxFps == null || hardwareMaxFps <= 0) return originalMax
        val best = EXTENDED_FPS_PRESET.lastOrNull { it <= hardwareMaxFps } ?: return originalMax
        return maxOf(originalMax, best)
    }

    /** 硬件上限内取扩展档位最大码率，且不降低应用原有上限。 */
    fun effectiveBitrateMax(originalMax: Int, hardwareMaxBitrateMbps: Int?): Int {
        if (hardwareMaxBitrateMbps == null || hardwareMaxBitrateMbps <= 0) return originalMax
        val best = EXTENDED_BITRATE_PRESET.firstOrNull { it <= hardwareMaxBitrateMbps } ?: return originalMax
        return maxOf(originalMax, best)
    }
}

object ScreenRecorderSavePathPolicy {
    const val SOURCE_RELATIVE_PATH = "DCIM/ScreenRecorder"
    const val TARGET_RELATIVE_PATH = "Movies/ScreenRecorder"

    fun rewriteRelativePath(key: String?, value: String?): String? =
        if (key == "relative_path" && value == SOURCE_RELATIVE_PATH) TARGET_RELATIVE_PATH else null
}
