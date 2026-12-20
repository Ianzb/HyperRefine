package cn.ianzb.hyperrefine.hook.assistant

import android.content.res.Configuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantTravelGlassHookTest {

    @Test
    fun glassRequiresSupportedBlurAndMaterialStyle() {
        assertTrue(AssistantTravelGlassHook.canApplyGlass(true, true, true))
        assertFalse(AssistantTravelGlassHook.canApplyGlass(false, true, true))
        assertFalse(AssistantTravelGlassHook.canApplyGlass(true, false, true))
        assertFalse(AssistantTravelGlassHook.canApplyGlass(true, true, false))
        assertFalse(AssistantTravelGlassHook.canApplyGlass(false, false, false))
    }

    @Test
    fun reapplyOnlyWhenModeChangesOrHostResetsBackground() {
        assertTrue(AssistantTravelGlassHook.shouldReapply(null, 0, true))
        assertFalse(AssistantTravelGlassHook.shouldReapply(0, 0, true))
        assertTrue(AssistantTravelGlassHook.shouldReapply(0, Configuration.UI_MODE_NIGHT_YES, true))
        assertFalse(AssistantTravelGlassHook.shouldReapply(
            Configuration.UI_MODE_NIGHT_YES, Configuration.UI_MODE_NIGHT_YES, true,
        ))
        assertTrue(AssistantTravelGlassHook.shouldReapply(0, 0, false))
        assertTrue(AssistantTravelGlassHook.shouldReapply(0, Configuration.UI_MODE_NIGHT_YES, false))
    }

    @Test
    fun outlineMustComeFromCardProviderNotBackground() {
        assertTrue(AssistantTravelGlassHook.canPreserveOutline(true, false))
        assertFalse(AssistantTravelGlassHook.canPreserveOutline(false, false))
        assertFalse(AssistantTravelGlassHook.canPreserveOutline(true, true))
        assertFalse(AssistantTravelGlassHook.canPreserveOutline(false, true))
    }

    @Test
    fun nightModeExtractsOnlyNightBits() {
        assertEquals(Configuration.UI_MODE_NIGHT_NO, AssistantTravelGlassHook.nightModeOf(0x11))
        assertEquals(Configuration.UI_MODE_NIGHT_YES, AssistantTravelGlassHook.nightModeOf(0x21))
        assertEquals(Configuration.UI_MODE_NIGHT_MASK, AssistantTravelGlassHook.nightModeOf(0x3F))
    }

    @Test
    fun travelSurfacesCoverItineraryAndAuthorizationCards() {
        assertEquals(3, AssistantTravelGlassHook.SURFACE_IDS.size)
        assertTrue(AssistantTravelGlassHook.SURFACE_IDS.contains("travel_current_travel_view"))
        assertTrue(AssistantTravelGlassHook.SURFACE_IDS.contains("travel_near_travel_view"))
        assertTrue(AssistantTravelGlassHook.SURFACE_IDS.contains("travel_bind_account_tip_view"))
    }
}
