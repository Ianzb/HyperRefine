package cn.ianzb.hyperrefine.hook.systemui.statusbar

import cn.ianzb.hyperrefine.hook.systemui.statusbar.CarrierLabelPolicy.CarrierPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarrierLabelPolicyTest {

    @Test
    fun resolvePosition_mapsCarrierLayoutFlag() {
        assertEquals(CarrierPosition.KEYGUARD, CarrierLabelPolicy.resolvePosition(true))
        assertEquals(CarrierPosition.CONTROL_CENTER, CarrierLabelPolicy.resolvePosition(false))
    }

    @Test
    fun lockscreenAndControlCenterScopesAreIndependent() {
        val sim1Id = 100
        val sim2Id = 200
        // 锁屏位置只看锁屏开关，控制中心开关即使全开也不清空。
        assertTrue(CarrierLabelPolicy.shouldClearText(CarrierPosition.KEYGUARD, sim1Id, sim1Id, sim2Id, true, false, false, false))
        assertFalse(CarrierLabelPolicy.shouldClearText(CarrierPosition.KEYGUARD, sim1Id, sim1Id, sim2Id, false, false, true, true))
        assertTrue(CarrierLabelPolicy.shouldClearText(CarrierPosition.KEYGUARD, sim2Id, sim1Id, sim2Id, false, true, false, false))
        assertFalse(CarrierLabelPolicy.shouldClearText(CarrierPosition.KEYGUARD, sim2Id, sim1Id, sim2Id, false, false, true, true))
        // 控制中心位置只看控制中心开关，锁屏开关即使全开也不清空。
        assertTrue(CarrierLabelPolicy.shouldClearText(CarrierPosition.CONTROL_CENTER, sim1Id, sim1Id, sim2Id, false, false, true, false))
        assertFalse(CarrierLabelPolicy.shouldClearText(CarrierPosition.CONTROL_CENTER, sim1Id, sim1Id, sim2Id, true, true, false, false))
        assertTrue(CarrierLabelPolicy.shouldClearText(CarrierPosition.CONTROL_CENTER, sim2Id, sim1Id, sim2Id, false, false, false, true))
        assertFalse(CarrierLabelPolicy.shouldClearText(CarrierPosition.CONTROL_CENTER, sim2Id, sim1Id, sim2Id, true, true, false, false))
    }

    @Test
    fun unknownPositionDefaultsToControlCenterFlags() {
        val sim1Id = 100
        val sim2Id = 200
        assertTrue(CarrierLabelPolicy.shouldClearText(CarrierPosition.UNKNOWN, sim1Id, sim1Id, sim2Id, false, false, true, false))
        assertFalse(CarrierLabelPolicy.shouldClearText(CarrierPosition.UNKNOWN, sim1Id, sim1Id, sim2Id, true, true, false, false))
        assertTrue(CarrierLabelPolicy.shouldClearText(CarrierPosition.UNKNOWN, sim2Id, sim1Id, sim2Id, false, false, false, true))
    }

    @Test
    fun sim1AndSim2FlagsAreIndependent() {
        val sim1Id = 100
        val sim2Id = 200
        // 只开 SIM1 时 SIM2 视图不清空，反之亦然。
        assertTrue(CarrierLabelPolicy.shouldClearText(CarrierPosition.KEYGUARD, sim1Id, sim1Id, sim2Id, true, false, false, false))
        assertFalse(CarrierLabelPolicy.shouldClearText(CarrierPosition.KEYGUARD, sim2Id, sim1Id, sim2Id, true, false, false, false))
        assertFalse(CarrierLabelPolicy.shouldClearText(CarrierPosition.CONTROL_CENTER, sim1Id, sim1Id, sim2Id, false, false, false, true))
        assertTrue(CarrierLabelPolicy.shouldClearText(CarrierPosition.CONTROL_CENTER, sim2Id, sim1Id, sim2Id, false, false, false, true))
    }

    @Test
    fun unknownOrZeroIdsNeverClear() {
        val sim1Id = 100
        val sim2Id = 200
        // 未知视图 id 不清空。
        assertFalse(CarrierLabelPolicy.shouldClearText(CarrierPosition.KEYGUARD, 999, sim1Id, sim2Id, true, true, true, true))
        assertFalse(CarrierLabelPolicy.shouldClearText(CarrierPosition.CONTROL_CENTER, 999, sim1Id, sim2Id, true, true, true, true))
        assertFalse(CarrierLabelPolicy.shouldClearText(CarrierPosition.UNKNOWN, 999, sim1Id, sim2Id, true, true, true, true))
        // viewId 为 0 不清空。
        assertFalse(CarrierLabelPolicy.shouldClearText(CarrierPosition.KEYGUARD, 0, 0, 0, true, true, true, true))
        // 资源 id 未解析（0）不匹配。
        assertFalse(CarrierLabelPolicy.shouldClearText(CarrierPosition.KEYGUARD, 0, 0, sim2Id, true, true, true, true))
        assertFalse(CarrierLabelPolicy.shouldClearText(CarrierPosition.KEYGUARD, sim1Id, 0, sim2Id, true, true, true, true))
        assertFalse(CarrierLabelPolicy.shouldClearText(CarrierPosition.CONTROL_CENTER, sim2Id, sim1Id, 0, true, true, true, true))
        assertFalse(CarrierLabelPolicy.shouldClearText(CarrierPosition.CONTROL_CENTER, 0, 0, 0, true, true, true, true))
    }

    @Test
    fun resolveHdArgs_disablesHdAndPlusOnlyWhenEnabledWithTwoArgs() {
        assertNull(CarrierLabelPolicy.resolveHdArgs(false, listOf(true, true)))
        assertNull(CarrierLabelPolicy.resolveHdArgs(false, listOf(true, true, "extra")))
        assertNull(CarrierLabelPolicy.resolveHdArgs(true, emptyList()))
        assertNull(CarrierLabelPolicy.resolveHdArgs(true, listOf(true)))
        assertEquals(false to false, CarrierLabelPolicy.resolveHdArgs(true, listOf(true, true)))
        assertEquals(false to false, CarrierLabelPolicy.resolveHdArgs(true, listOf(true, false, "extra")))
    }
}
