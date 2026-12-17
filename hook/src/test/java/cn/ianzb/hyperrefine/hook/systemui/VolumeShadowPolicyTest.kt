package cn.ianzb.hyperrefine.hook.systemui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeShadowPolicyTest {

    @Test
    fun preferenceRefreshExcludesEmbeddedAndControlCenterPanels() {
        assertTrue(VolumeShadowPolicy.isSidePanelDialog(true, false))
        assertFalse(VolumeShadowPolicy.isSidePanelDialog(true, true))
        assertFalse(VolumeShadowPolicy.isSidePanelDialog(false, false))
        assertFalse(VolumeShadowPolicy.isSidePanelDialog(false, true))
    }

    @Test
    fun disabledNeverClearsAnyDialog() {
        assertFalse(VolumeShadowPolicy.shouldClearSidePanelShadow(false, needShowDialog = true, controlCenterPanel = false))
        assertFalse(VolumeShadowPolicy.shouldClearSidePanelShadow(false, needShowDialog = false, controlCenterPanel = true))
    }

    @Test
    fun enabledOnlyClearsSidePanelDialog() {
        assertTrue(VolumeShadowPolicy.shouldClearSidePanelShadow(true, needShowDialog = true, controlCenterPanel = false))
        assertFalse(VolumeShadowPolicy.shouldClearSidePanelShadow(true, needShowDialog = true, controlCenterPanel = true))
        assertFalse(VolumeShadowPolicy.shouldClearSidePanelShadow(true, needShowDialog = false, controlCenterPanel = false))
        assertFalse(VolumeShadowPolicy.shouldClearSidePanelShadow(true, needShowDialog = false, controlCenterPanel = true))
    }

    @Test
    fun collapsedShadowAdjustmentBacksOffWhenRemoveShadowEnabled() {
        assertTrue(VolumeShadowPolicy.canAdjustCollapsedShadow(removeShadow = false))
        assertFalse(VolumeShadowPolicy.canAdjustCollapsedShadow(removeShadow = true))
    }

    @Test
    fun miSoundCardElevationTogglesAndRestoresOriginalSixDp() {
        val density = 2.75f
        assertEquals(0f, VolumeShadowPolicy.miSoundCardElevation(removeShadow = true, density = density), 0f)
        assertEquals(16.5f, VolumeShadowPolicy.miSoundCardElevation(removeShadow = false, density = density), 0.0001f)
        assertEquals(
            VolumeShadowPolicy.MISO_CARD_ELEVATION_DP * density,
            VolumeShadowPolicy.miSoundCardElevation(removeShadow = false, density = density),
            0f,
        )
    }
}
