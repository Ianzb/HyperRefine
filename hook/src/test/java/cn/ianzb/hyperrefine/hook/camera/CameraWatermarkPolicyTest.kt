package cn.ianzb.hyperrefine.hook.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CameraWatermarkPolicyTest {

    private val newline = 10.toChar()
    private val tab = 9.toChar()
    private val nul = 0.toChar()

    @Test
    fun sanitizesWhitespaceAndControlCharacters() {
        val brand = "  XIAOMI " + newline + " 14 "
        val model = tab + "MI PHONE" + nul
        assertEquals(
            CameraWatermarkPolicy.WatermarkText("XIAOMI 14", "MI PHONE"),
            CameraWatermarkPolicy.resolve(brand, model),
        )
    }

    @Test
    fun rejectsNullOrBlankValues() {
        assertNull(CameraWatermarkPolicy.resolve(null, "MI PHONE"))
        assertNull(CameraWatermarkPolicy.resolve("XIAOMI", "   " + newline + tab))
        assertNull(CameraWatermarkPolicy.resolve("", ""))
        assertNull(CameraWatermarkPolicy.sanitize(nul.toString() + 1.toChar()))
    }

    @Test
    fun truncatesToMaximumLengthByCodePoint() {
        val max = CameraWatermarkPolicy.MAX_TEXT_LENGTH
        val emoji = String(Character.toChars(0x1F600))
        val text = CameraWatermarkPolicy.resolve(
            "A".repeat(max + 8),
            "B".repeat(max - 1) + emoji + "tail",
        )
        assertEquals("A".repeat(max), text?.brand)
        assertEquals("B".repeat(max - 1) + emoji, text?.model)
    }

    @Test
    fun keepsDefaultEmptyStringsFailClosed() {
        assertNull(
            CameraWatermarkPolicy.resolve(
                CameraKeys.DEFAULT_CUSTOM_WATERMARK_BRAND,
                CameraKeys.DEFAULT_CUSTOM_WATERMARK_MODEL,
            )
        )
    }

    @Test
    fun exposesExpectedConfigKeys() {
        assertEquals("com.android.camera", CameraKeys.TARGET_PACKAGE)
        assertEquals(
            listOf(
                "b3_camera_custom_watermark_enable",
                "b3_camera_custom_watermark_brand",
                "b3_camera_custom_watermark_model",
                "b3_camera_force_cloud_watermark",
                "b3_camera_unlock_ultra_quality",
                "b3_camera_enable_lab",
                "b3_camera_unlock_eye_tracking",
            ),
            listOf(
                CameraKeys.CUSTOM_WATERMARK_ENABLE,
                CameraKeys.CUSTOM_WATERMARK_BRAND,
                CameraKeys.CUSTOM_WATERMARK_MODEL,
                CameraKeys.FORCE_CLOUD_WATERMARK,
                CameraKeys.UNLOCK_ULTRA_QUALITY,
                CameraKeys.ENABLE_LAB,
                CameraKeys.UNLOCK_EYE_TRACKING,
            ),
        )
    }
}
