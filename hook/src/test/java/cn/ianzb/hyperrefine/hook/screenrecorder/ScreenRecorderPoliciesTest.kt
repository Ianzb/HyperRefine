package cn.ianzb.hyperrefine.hook.screenrecorder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenRecorderPoliciesTest {

    @Test
    fun keysMatchApprovedNamesAndPrefix() {
        assertEquals("com.miui.screenrecorder", ScreenRecorderKeys.TARGET_PACKAGE)
        assertTrue(ScreenRecorderKeys.ALL.all { it.startsWith("b3_screenrecorder_") })
        assertTrue(ScreenRecorderKeys.ALL.all { it.startsWith(ScreenRecorderKeys.PREFIX) })
        assertEquals(ScreenRecorderKeys.ALL.size, ScreenRecorderKeys.ALL.toSet().size)
    }

    @Test
    fun basePresetMatchingRequiresExactContents() {
        assertTrue(ScreenRecorderConfigPolicy.isBaseFpsPreset(intArrayOf(15, 24, 30, 48, 60, 90)))
        assertFalse(ScreenRecorderConfigPolicy.isBaseFpsPreset(ScreenRecorderConfigPolicy.EXTENDED_FPS_PRESET))
        assertFalse(ScreenRecorderConfigPolicy.isBaseFpsPreset(intArrayOf(15, 24, 30, 48, 60)))
        assertFalse(ScreenRecorderConfigPolicy.isBaseFpsPreset(null))

        assertTrue(ScreenRecorderConfigPolicy.isBaseBitratePreset(intArrayOf(200, 100, 50, 32, 24, 16, 8, 6, 4, 1)))
        assertFalse(
            ScreenRecorderConfigPolicy.isBaseBitratePreset(ScreenRecorderConfigPolicy.EXTENDED_BITRATE_PRESET),
        )
        assertFalse(ScreenRecorderConfigPolicy.isBaseBitratePreset(intArrayOf(200, 100, 50)))
        assertFalse(ScreenRecorderConfigPolicy.isBaseBitratePreset(null))
    }

    @Test
    fun extendedPresetsOnlyAppendHigherChoices() {
        val baseFps = ScreenRecorderConfigPolicy.BASE_FPS_PRESET
        val extendedFps = ScreenRecorderConfigPolicy.EXTENDED_FPS_PRESET
        assertTrue(extendedFps.copyOfRange(0, baseFps.size).contentEquals(baseFps))
        assertEquals(120, extendedFps.last())

        val baseBitrate = ScreenRecorderConfigPolicy.BASE_BITRATE_PRESET
        val extendedBitrate = ScreenRecorderConfigPolicy.EXTENDED_BITRATE_PRESET
        assertTrue(
            extendedBitrate.copyOfRange(extendedBitrate.size - baseBitrate.size, extendedBitrate.size)
                .contentEquals(baseBitrate),
        )
        assertEquals(1200, extendedBitrate.first())
    }

    @Test
    fun effectiveFpsMaxNeverExceedsHardwareOrReducesOriginal() {
        assertEquals(120, ScreenRecorderConfigPolicy.effectiveFpsMax(60, 120))
        assertEquals(90, ScreenRecorderConfigPolicy.effectiveFpsMax(60, 100))
        assertEquals(90, ScreenRecorderConfigPolicy.effectiveFpsMax(90, 119))
        assertEquals(120, ScreenRecorderConfigPolicy.effectiveFpsMax(120, 60))
        assertEquals(120, ScreenRecorderConfigPolicy.effectiveFpsMax(90, 240))
        assertEquals(60, ScreenRecorderConfigPolicy.effectiveFpsMax(60, null))
        assertEquals(60, ScreenRecorderConfigPolicy.effectiveFpsMax(60, 0))
        assertEquals(60, ScreenRecorderConfigPolicy.effectiveFpsMax(60, -1))
        assertEquals(15, ScreenRecorderConfigPolicy.effectiveFpsMax(15, 10))
    }

    @Test
    fun effectiveBitrateMaxNeverExceedsHardwareOrReducesOriginal() {
        assertEquals(1200, ScreenRecorderConfigPolicy.effectiveBitrateMax(200, 1200))
        assertEquals(800, ScreenRecorderConfigPolicy.effectiveBitrateMax(200, 1000))
        assertEquals(100, ScreenRecorderConfigPolicy.effectiveBitrateMax(50, 150))
        assertEquals(200, ScreenRecorderConfigPolicy.effectiveBitrateMax(200, 50))
        assertEquals(200, ScreenRecorderConfigPolicy.effectiveBitrateMax(200, null))
        assertEquals(200, ScreenRecorderConfigPolicy.effectiveBitrateMax(200, 0))
        assertEquals(200, ScreenRecorderConfigPolicy.effectiveBitrateMax(200, -1))
        assertEquals(6, ScreenRecorderConfigPolicy.effectiveBitrateMax(6, 0))
        assertEquals(1, ScreenRecorderConfigPolicy.effectiveBitrateMax(1, 0))
    }

    @Test
    fun savePathRewritesOnlyScreenRecorderRelativePath() {
        assertEquals(
            "Movies/ScreenRecorder",
            ScreenRecorderSavePathPolicy.rewriteRelativePath("relative_path", "DCIM/ScreenRecorder"),
        )
        assertNull(ScreenRecorderSavePathPolicy.rewriteRelativePath("relative_path", "Pictures/Screenshots"))
        assertNull(ScreenRecorderSavePathPolicy.rewriteRelativePath("_display_name", "DCIM/ScreenRecorder"))
        assertNull(ScreenRecorderSavePathPolicy.rewriteRelativePath("relative_path", "DCIM/ScreenRecorder/"))
        assertNull(ScreenRecorderSavePathPolicy.rewriteRelativePath(null, "DCIM/ScreenRecorder"))
        assertNull(ScreenRecorderSavePathPolicy.rewriteRelativePath("relative_path", null))
    }
}
