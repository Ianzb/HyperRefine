package cn.ianzb.hyperrefine.hook.soundrecorder

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingScenePolicyTest {

    @Test
    fun forcesOnlyRecordingSceneKeys() {
        assertTrue(RecordingScenePolicy.shouldForceEnabled("support_record_param"))
        assertTrue(RecordingScenePolicy.shouldForceEnabled("support_hd_record_param"))
        assertTrue(RecordingScenePolicy.shouldForceEnabled("support_stereo_record"))
    }

    @Test
    fun leavesOtherFeatureKeysUntouched() {
        assertFalse(RecordingScenePolicy.shouldForceEnabled(null))
        assertFalse(RecordingScenePolicy.shouldForceEnabled(""))
        assertFalse(RecordingScenePolicy.shouldForceEnabled("support_voip_record"))
        assertFalse(RecordingScenePolicy.shouldForceEnabled("support_24bit_record"))
        assertFalse(RecordingScenePolicy.shouldForceEnabled("support_interview_record_param"))
        assertFalse(RecordingScenePolicy.shouldForceEnabled("is_xiaomi_device"))
    }
}
