package cn.ianzb.hyperrefine.hook.securitycenter

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityCenterSubSwitchPolicyTest {

    @Test
    fun maliciousScanNotification20011SkippedOnlyWhenEnabled() {
        assertTrue(MaliciousNotifyPolicy.shouldSkip(20011, true))
        assertFalse(MaliciousNotifyPolicy.shouldSkip(20011, false))
    }

    @Test
    fun accessibilityBlockNotification20012AndNonIntNeverSkipped() {
        assertFalse(MaliciousNotifyPolicy.shouldSkip(20012, true))
        assertFalse(MaliciousNotifyPolicy.shouldSkip(20010, true))
        assertFalse(MaliciousNotifyPolicy.shouldSkip("20011", true))
        assertFalse(MaliciousNotifyPolicy.shouldSkip(20011L, true))
        assertFalse(MaliciousNotifyPolicy.shouldSkip(null, true))
    }

    @Test
    fun autoLightPrefKeptOnlyWhenEnabledSupportedAndExactKey() {
        assertTrue(
            BeautyLightPolicy.shouldKeepRemovedPref("preference_key_beauty_auto_light", true, true),
        )
        assertFalse(
            BeautyLightPolicy.shouldKeepRemovedPref("preference_key_beauty_auto_light", false, true),
        )
        assertFalse(
            BeautyLightPolicy.shouldKeepRemovedPref("preference_key_beauty_auto_light", null, true),
        )
        assertFalse(
            BeautyLightPolicy.shouldKeepRemovedPref("preference_key_beauty_auto_light", true, false),
        )
        assertFalse(
            BeautyLightPolicy.shouldKeepRemovedPref("preference_key_beauty_light", true, true),
        )
        assertFalse(
            BeautyLightPolicy.shouldKeepRemovedPref("category_key_beauty_light", true, true),
        )
        assertFalse(BeautyLightPolicy.shouldKeepRemovedPref(null, true, true))
    }
}
