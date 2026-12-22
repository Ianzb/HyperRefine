package cn.ianzb.hyperrefine.hook.screenrecorder

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.view.Display
import android.view.WindowManager
import kotlin.math.floor

/**
 * 探测当前设备可用的硬件编码能力与屏幕刷新率上限。
 * 任意环节失败返回 null，调用方保持应用原始帧率/码率上限（fail-closed）。
 */
internal class ScreenRecorderHardwareProbe(
    private val contextProvider: () -> Context?,
) {
    @Volatile
    private var cached: ScreenRecorderExtendedLimits? = null

    fun probe(): ScreenRecorderExtendedLimits? {
        cached?.let { return it }
        val result = runCatching { probeInternal() }.getOrNull() ?: return null
        cached = result
        return result
    }

    private fun probeInternal(): ScreenRecorderExtendedLimits? {
        val context = contextProvider() ?: return null
        val windowManager = context.getSystemService(WindowManager::class.java) ?: return null
        val bounds = windowManager.maximumWindowMetrics.bounds
        val longSide = maxOf(bounds.width(), bounds.height())
        val shortSide = minOf(bounds.width(), bounds.height())
        if (longSide <= 0 || shortSide <= 0) return null

        val displayManager = context.getSystemService(DisplayManager::class.java) ?: return null
        val display = displayManager.getDisplay(Display.DEFAULT_DISPLAY) ?: return null
        var displayMaxFps = 0.0
        for (rate in display.supportedRefreshRates) {
            if (rate.isFinite() && rate > 0f && rate.toDouble() > displayMaxFps) {
                displayMaxFps = rate.toDouble()
            }
        }
        if (displayMaxFps <= 0.0) return null

        val encoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { it.isEncoder && it.isHardwareAccelerated }
        if (encoders.isEmpty()) return null

        var minEncoderFps = Double.MAX_VALUE
        var minEncoderBitrateMbps = Double.MAX_VALUE
        var candidates = 0
        for (encoder in encoders) {
            for (mime in VIDEO_MIME_TYPES) {
                val limits = encoderLimits(encoder, mime, longSide, shortSide) ?: continue
                candidates++
                if (limits.first < minEncoderFps) minEncoderFps = limits.first
                if (limits.second < minEncoderBitrateMbps) minEncoderBitrateMbps = limits.second
            }
        }
        if (candidates == 0) return null

        val maxFps = floor(minOf(displayMaxFps, minEncoderFps)).toInt()
        val maxBitrateMbps = floor(minEncoderBitrateMbps).toInt()
        if (maxFps <= 0 || maxBitrateMbps <= 0) return null
        return ScreenRecorderExtendedLimits(maxFps = maxFps, maxBitrateMbps = maxBitrateMbps)
    }

    private fun encoderLimits(
        encoder: MediaCodecInfo,
        mime: String,
        width: Int,
        height: Int,
    ): Pair<Double, Double>? {
        val video = runCatching {
            encoder.getCapabilitiesForType(mime).videoCapabilities
        }.getOrNull() ?: return null
        val sizeSupported = runCatching {
            video.isSizeSupported(width, height) || video.isSizeSupported(height, width)
        }.getOrDefault(false)
        if (!sizeSupported) return null

        val frameRateUpper = runCatching {
            video.getSupportedFrameRatesFor(width, height).upper
        }.getOrNull() ?: runCatching {
            video.getSupportedFrameRatesFor(height, width).upper
        }.getOrNull() ?: return null
        val bitrateRange = runCatching { video.bitrateRange }.getOrNull() ?: return null
        val bitrateUpper = bitrateRange.upper.toDouble()
        if (!frameRateUpper.isFinite() || frameRateUpper <= 0.0) return null
        if (!bitrateUpper.isFinite() || bitrateUpper <= 0.0) return null
        return frameRateUpper to (bitrateUpper / 1_000_000.0)
    }

    companion object {
        private val VIDEO_MIME_TYPES = arrayOf("video/avc", "video/hevc")
    }
}
