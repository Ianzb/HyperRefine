package cn.ianzb.hyperrefine.hook.systemui.controlcenter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlCenterCoreExtraPolicyTest {

    @Test
    fun tileAutoCollapse_collapsesOnlyEnabledAvailableNonEditTile() {
        assertTrue(TileAutoCollapsePolicy.shouldCollapse(true, 1, "wifi"))
        assertTrue(TileAutoCollapsePolicy.shouldCollapse(true, 2, "bt"))
        assertFalse(TileAutoCollapsePolicy.shouldCollapse(false, 1, "wifi"))
        assertFalse(TileAutoCollapsePolicy.shouldCollapse(true, 0, "wifi"))
        assertFalse(TileAutoCollapsePolicy.shouldCollapse(true, 1, "edit"))
        assertTrue(TileAutoCollapsePolicy.shouldCollapse(true, 1, "edit_tile"))
        assertTrue(TileAutoCollapsePolicy.shouldCollapse(true, 1, null))
    }

    @Test
    fun styleUnlockKeyIsSharedAcrossBothSides() {
        assertEquals("com.android.systemui", ControlCenterExtraKeys.TARGET)
        assertTrue(ControlCenterExtraKeys.STYLE_UNLOCK.isNotBlank())
        assertTrue(ControlCenterExtraKeys.TILE_AUTO_COLLAPSE.isNotBlank())
    }
}
