package cn.ianzb.hyperrefine.hook.systemui.statusbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusBarIconSlotMappingTest {

    @Test
    fun bySlotIndexesEverySlotComponentOnce() {
        val expected = StatusBarIconRegistry.right.mapNotNull { component ->
            component.slot?.let { it to component }
        }.toMap()
        assertEquals(expected, StatusBarIconRegistry.bySlot)
        assertEquals(42, StatusBarIconRegistry.bySlot.size)
        assertEquals(StatusBarIconRegistry.WIFI, StatusBarIconRegistry.bySlot["wifi"]?.id)
        assertEquals(StatusBarIconRegistry.MOBILE_TYPE, StatusBarIconRegistry.bySlot["mobile_type"]?.id)
        assertEquals(StatusBarIconRegistry.ALARM, StatusBarIconRegistry.bySlot["alarm_clock"]?.id)
        assertNull(StatusBarIconRegistry.bySlot["handle_battery"])
        assertNull(StatusBarIconRegistry.bySlot["clock"])
    }

    @Test
    fun byHideSlotUsesNativeHideNamesAndFallsBackToSlot() {
        assertEquals(43, StatusBarIconRegistry.byHideSlot.size)
        assertEquals(StatusBarIconRegistry.BATTERY, StatusBarIconRegistry.byHideSlot["handle_battery"]?.id)
        assertEquals(StatusBarIconRegistry.WIFI, StatusBarIconRegistry.byHideSlot["wifi"]?.id)
        assertEquals(StatusBarIconRegistry.MOBILE, StatusBarIconRegistry.byHideSlot["mobile"]?.id)
        StatusBarIconRegistry.right.forEach { component ->
            val expectKey = component.hideSlot ?: component.slot
            if (expectKey != null) {
                assertEquals(component.id, StatusBarIconRegistry.byHideSlot[expectKey]?.id)
            }
        }
        assertTrue(StatusBarIconRegistry.byHideSlot.values.all { it.side == StatusBarIconSide.RIGHT })
        assertNull(StatusBarIconRegistry.byHideSlot["clock"])
    }

    @Test
    fun slotHelperAndBatteryHideSlotRemainConsistent() {
        StatusBarIconRegistry.right.forEach { component ->
            assertEquals(component.slot, StatusBarIconRegistry.slot(component.id))
            if (component.slot != null) {
                assertNotNull(StatusBarIconRegistry.bySlot[component.slot])
            }
        }
        assertNull(StatusBarIconRegistry.slot(StatusBarIconRegistry.CLOCK))
        assertNull(StatusBarIconRegistry.slot("unknown"))
        assertEquals("handle_battery", StatusBarIconRegistry.byId(StatusBarIconRegistry.BATTERY)?.hideSlot)
        assertNull(StatusBarIconRegistry.byId(StatusBarIconRegistry.WIFI)?.hideSlot)
    }
}
