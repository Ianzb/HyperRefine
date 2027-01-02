package cn.ianzb.hyperrefine.hook.mediaeditor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaEditorKeysTest {

    @Test
    fun exposesExpectedPackageAndKeys() {
        assertEquals("com.miui.mediaeditor", MediaEditorKeys.TARGET_PACKAGE)
        assertEquals("b3_mediaeditor_", MediaEditorKeys.PREFIX)
        assertEquals(
            listOf(
                "b3_mediaeditor_unlock_aigc",
                "b3_mediaeditor_unlock_min_crop",
                "b3_mediaeditor_palette_editor",
                "b3_mediaeditor_local_monopan",
                "b3_mediaeditor_custom_watermark_enable",
                "b3_mediaeditor_custom_watermark_brand",
                "b3_mediaeditor_custom_watermark_model",
                "b3_mediaeditor_unlock_custom_frames",
                "b3_mediaeditor_frame_leica",
                "b3_mediaeditor_frame_redmi",
                "b3_mediaeditor_frame_poco",
                "b3_mediaeditor_frame_other",
                "b3_mediaeditor_force_cloud_watermark",
                "b3_mediaeditor_unlock_disney",
                "b3_mediaeditor_disney_mickey",
                "b3_mediaeditor_disney_lotso",
                "b3_mediaeditor_disney_princess",
            ),
            MediaEditorKeys.ALL,
        )
        assertTrue(MediaEditorKeys.ALL.all { it.startsWith(MediaEditorKeys.PREFIX) })
        assertEquals(MediaEditorKeys.ALL.size, MediaEditorKeys.ALL.toSet().size)
    }

    @Test
    fun booleanKeysCoverAllSwitchesExceptTextFields() {
        assertEquals(MediaEditorKeys.ALL.size - 2, MediaEditorKeys.BOOLEAN_KEYS.size)
        assertTrue(MediaEditorKeys.BOOLEAN_KEYS.all { it in MediaEditorKeys.ALL })

        val textKeys = setOf(
            MediaEditorKeys.CUSTOM_WATERMARK_BRAND,
            MediaEditorKeys.CUSTOM_WATERMARK_MODEL,
        )
        assertEquals(textKeys, MediaEditorKeys.ALL.toSet() - MediaEditorKeys.BOOLEAN_KEYS.toSet())
    }

    @Test
    fun watermarkTextDefaultsAreEmptyAndFailClosed() {
        assertEquals("", MediaEditorKeys.DEFAULT_CUSTOM_WATERMARK_BRAND)
        assertEquals("", MediaEditorKeys.DEFAULT_CUSTOM_WATERMARK_MODEL)
        assertNull(
            MediaEditorPolicy.buildWatermarkText(
                MediaEditorKeys.DEFAULT_CUSTOM_WATERMARK_BRAND,
                MediaEditorKeys.DEFAULT_CUSTOM_WATERMARK_MODEL,
            ),
        )
    }
}
