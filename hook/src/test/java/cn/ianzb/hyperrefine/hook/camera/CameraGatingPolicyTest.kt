package cn.ianzb.hyperrefine.hook.camera

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraGatingPolicyTest {

    @Test
    fun forcesOnlyLabOptionsPropertyWhenEnabled() {
        assertTrue(CameraGatingPolicy.shouldForceLabOption(true, CameraGatingPolicy.LAB_OPTIONS_PROPERTY))
        assertFalse(CameraGatingPolicy.shouldForceLabOption(false, CameraGatingPolicy.LAB_OPTIONS_PROPERTY))
        assertFalse(CameraGatingPolicy.shouldForceLabOption(true, "camera.cloud.watermark.debug"))
        assertFalse(CameraGatingPolicy.shouldForceLabOption(true, null))
    }

    @Test
    fun eyeTrackingRequiresBothLabAndEyeSwitches() {
        assertTrue(CameraGatingPolicy.isEyeTrackingActive(true, true))
        assertFalse(CameraGatingPolicy.isEyeTrackingActive(true, false))
        assertFalse(CameraGatingPolicy.isEyeTrackingActive(false, true))
        assertFalse(CameraGatingPolicy.isEyeTrackingActive(false, false))
    }

    @Test
    fun matchesOnlyLimitationJsonKeys() {
        assertTrue(CameraGatingPolicy.isWatermarkLimitationKey("limitation"))
        assertTrue(CameraGatingPolicy.isWatermarkLimitationKey("name_length_limitation"))
        assertFalse(CameraGatingPolicy.isWatermarkLimitationKey("system_properties"))
        assertFalse(CameraGatingPolicy.isWatermarkLimitationKey(null))
    }
}
