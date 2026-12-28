package cn.ianzb.hyperrefine.hook.gms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GmsUnlockPolicyTest {

    @Test
    fun hidesOnlyRestrictedFeaturesWhenEnabled() {
        assertTrue(GmsUnlockPolicy.shouldHideFeature(true, "cn.google.services"))
        assertTrue(GmsUnlockPolicy.shouldHideFeature(true, "com.google.android.feature.services_updater"))
        assertFalse(GmsUnlockPolicy.shouldHideFeature(true, "android.hardware.nfc"))
        assertFalse(GmsUnlockPolicy.shouldHideFeature(true, null))
        assertFalse(GmsUnlockPolicy.shouldHideFeature(false, "cn.google.services"))
    }

    @Test
    fun filteredFeatureNamesKeepsOthersInOrder() {
        val names = listOf("android.hardware.nfc", "cn.google.services", null, "com.google.android.feature.services_updater")
        assertEquals(
            listOf("android.hardware.nfc", null),
            GmsUnlockPolicy.filteredFeatureNames(true, names),
        )
        assertEquals(names, GmsUnlockPolicy.filteredFeatureNames(false, names))
    }
}
