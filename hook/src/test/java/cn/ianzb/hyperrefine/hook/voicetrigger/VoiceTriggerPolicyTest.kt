package cn.ianzb.hyperrefine.hook.voicetrigger

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceTriggerPolicyTest {

    @Test
    fun clampsAccuracyToRange() {
        assertEquals(0, VoiceTriggerPolicy.clampAccuracy(-10))
        assertEquals(70, VoiceTriggerPolicy.clampAccuracy(70))
        assertEquals(100, VoiceTriggerPolicy.clampAccuracy(150))
    }

    @Test
    fun formatsAccuracyAndResponseJson() {
        assertEquals("0.0", VoiceTriggerPolicy.accuracyText(0))
        assertEquals("0.7", VoiceTriggerPolicy.accuracyText(70))
        assertEquals("1.0", VoiceTriggerPolicy.accuracyText(100))
        assertEquals("1.0", VoiceTriggerPolicy.accuracyText(150))
        assertEquals("0.0", VoiceTriggerPolicy.accuracyText(-5))
        assertEquals(
            "{\"data\":{\"status\":0,\"msg\":\"\",\"accuracy\":\"0.7\"}}",
            VoiceTriggerPolicy.responseJson(70),
        )
    }
}
