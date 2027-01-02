package cn.ianzb.hyperrefine.hook.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraUnlockCatalogTest {
    @Test
    fun hiddenModeUnlockSpecsAreUnique() {
        assertEquals(
            cameraModeUnlockSpecs.size,
            cameraModeUnlockSpecs.map { it.key }.distinct().size,
        )
        assertEquals(
            cameraModeUnlockSpecs.size,
            cameraModeUnlockSpecs.map { it.label }.distinct().size,
        )
        assertTrue(cameraModeUnlockSpecs.all { spec ->
            spec.key.startsWith("b3_camera_") &&
                spec.label.matches(Regex("[A-Za-z0-9_]+")) &&
                spec.entries.isNotEmpty() &&
                spec.entries.all { it.startsWith("com.android.camera.features.mode.") }
        })
        assertEquals(
            listOf(
                CameraKeys.UNLOCK_MODE_AI_WATERMARK,
                CameraKeys.UNLOCK_MODE_NIGHT,
                CameraKeys.UNLOCK_MODE_MOON,
                CameraKeys.UNLOCK_MODE_STREET,
                CameraKeys.UNLOCK_MODE_CINEMATIC,
                CameraKeys.UNLOCK_MODE_POLAROID,
                CameraKeys.UNLOCK_MODE_PIXEL,
                CameraKeys.UNLOCK_MODE_DOC,
                CameraKeys.UNLOCK_MODE_CLONE,
                CameraKeys.UNLOCK_MODE_ID_PHOTO,
            ),
            cameraModeUnlockSpecs.map { it.key },
        )
    }
}
