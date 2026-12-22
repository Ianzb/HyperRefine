package cn.ianzb.hyperrefine.ui.component.statusbar

import org.junit.Assert.assertEquals
import org.junit.Test

class StatusBarIconOrderingTest {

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
}
