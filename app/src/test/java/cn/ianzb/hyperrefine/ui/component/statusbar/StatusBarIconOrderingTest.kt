package cn.ianzb.hyperrefine.ui.component.statusbar

import org.junit.Assert.assertEquals
import org.junit.Test

class StatusBarIconOrderingTest {
    @Test
    fun oldOrderSkipsRetiredSlotsWithoutMovingOtherIcons() {
        val ids = listOf("wifi", "mobile", "mobile_type", "bluetooth")
        assertEquals(listOf("bluetooth", "mobile", "mobile_type", "wifi"),
            loadStatusBarOrder("hd,bluetooth,mobile,missed_call,wifi", ids))
        assertEquals(ids, loadStatusBarOrder("hd,missed_call", ids))
    }


    @Test
    fun loadKeepsSavedOrderDropsUnknownAndAppendsMissing() {
        assertEquals(
            listOf("c", "a", "b"),
            loadStatusBarOrder(" c, unknown, a, c ", listOf("a", "b", "c")),
        )
        assertEquals(
            listOf("a", "b", "c"),
            loadStatusBarOrder("", listOf("a", "b", "c")),
        )
        assertEquals(
            listOf("a", "b", "c"),
            loadStatusBarOrder("   ", listOf("a", "b", "c")),
        )
    }

    @Test
    fun oldSavedOrderInsertsMobileTypeAfterMobileWithoutMovingOthers() {
        assertEquals(
            listOf("clock", "mobile", "mobile_type", "wifi", "battery"),
            loadStatusBarOrder(
                "clock,mobile,wifi,battery",
                listOf("mobile_type", "clock", "mobile", "wifi", "battery"),
            ),
        )
        // 已保存的新顺序保持用户放置的位置。
        assertEquals(
            listOf("mobile_type", "wifi", "mobile", "battery"),
            loadStatusBarOrder(
                "mobile_type,wifi,mobile,battery",
                listOf("mobile", "mobile_type", "wifi", "battery"),
            ),
        )
    }

    @Test
    fun moveWorksAcrossFormerGroupsInSingleGlobalOrder() {
        val order = listOf("clock", "wifi", "mobile", "bluetooth", "battery")
        assertEquals(
            listOf("clock", "mobile", "wifi", "bluetooth", "battery"),
            moveStatusBarOrder(order, "wifi", 1),
        )
        assertEquals(
            listOf("clock", "bluetooth", "wifi", "mobile", "battery"),
            moveStatusBarOrder(order, "bluetooth", -2),
        )
        assertEquals(
            listOf("clock", "wifi", "mobile", "bluetooth", "battery"),
            moveStatusBarOrder(order, "battery", 1),
        )
        assertEquals(
            order,
            moveStatusBarOrder(order, "clock", -1),
        )
        assertEquals(
            order,
            moveStatusBarOrder(order, "missing", 1),
        )
    }

    @Test
    fun mobileAndMobileTypeMoveIndependently() {
        val order = listOf("mobile", "mobile_type", "wifi", "battery")
        assertEquals(
            listOf("mobile_type", "wifi", "mobile", "battery"),
            moveStatusBarOrder(order, "mobile", 2),
        )
        assertEquals(
            listOf("mobile", "wifi", "mobile_type", "battery"),
            moveStatusBarOrder(order, "mobile_type", 1),
        )
        assertEquals(
            listOf("mobile_type", "mobile", "wifi", "battery"),
            moveStatusBarOrder(order, "mobile", 1),
        )
    }

    @Test
    fun encodeAndReloadPreservePreviewOrderAndResetUsesDefault() {
        val defaultOrder = listOf("mobile", "mobile_type", "wifi", "battery")
        assertEquals("", encodeStatusBarOrder(defaultOrder, defaultOrder))
        val custom = listOf("battery", "wifi", "mobile_type", "mobile")
        val saved = encodeStatusBarOrder(custom, defaultOrder)
        assertEquals("battery,wifi,mobile_type,mobile", saved)
        assertEquals(custom, loadStatusBarOrder(saved, defaultOrder))
        assertEquals(defaultOrder, loadStatusBarOrder("", defaultOrder))
        assertEquals(
            defaultOrder,
            loadStatusBarOrder(encodeStatusBarOrder(defaultOrder, defaultOrder), defaultOrder),
        )
    }
}
