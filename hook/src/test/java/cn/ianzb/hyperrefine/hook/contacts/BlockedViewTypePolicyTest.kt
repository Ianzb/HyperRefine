package cn.ianzb.hyperrefine.hook.contacts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockedViewTypePolicyTest {

    @Test
    fun blocksPromotionAndRechargeViewTypes() {
        listOf(2, 3, 4, 6, 7).forEach { assertTrue(BlockedViewTypePolicy.isBlocked(it)) }
        listOf(0, 1, 5, 8).forEach { assertFalse(BlockedViewTypePolicy.isBlocked(it)) }
        assertFalse(BlockedViewTypePolicy.isBlocked(null))
        assertFalse(BlockedViewTypePolicy.isBlocked("2"))
    }

    @Test
    fun filterBlockedRemovesOnlyPromotionTypes() {
        val list = mutableListOf<Any>(0, 2, 1, 3, 4, 5, 6, 7, 8)
        assertEquals(4, BlockedViewTypePolicy.filterBlocked(list))
        assertEquals(listOf<Any>(0, 1, 5, 8), list)
    }
}
