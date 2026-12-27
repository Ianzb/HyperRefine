package cn.ianzb.hyperrefine.hook.systemui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceCenterOneRowPolicyTest {

    @Test
    fun truncatesListsLargerThanThreePreservingOrder() {
        val devices = listOf("a", "b", "c", "d", "e")
        val truncated = DeviceCenterOneRowPolicy.truncate(devices)
        assertEquals(listOf("a", "b", "c"), truncated)
        assertNotSame(devices, truncated)
    }

    @Test
    fun listOfFourTruncatesToFirstThree() {
        assertEquals(listOf("a", "b", "c"), DeviceCenterOneRowPolicy.truncate(listOf("a", "b", "c", "d")))
    }

    @Test
    fun listsOfThreeOrFewerAreLeftUnchanged() {
        assertNull(DeviceCenterOneRowPolicy.truncate(listOf("a", "b", "c")))
        assertNull(DeviceCenterOneRowPolicy.truncate(listOf("a", "b")))
        assertNull(DeviceCenterOneRowPolicy.truncate(listOf("a")))
        assertNull(DeviceCenterOneRowPolicy.truncate(emptyList<Any>()))
    }

    @Test
    fun nullListIsNoOp() {
        assertNull(DeviceCenterOneRowPolicy.truncate(null))
    }

    @Test
    fun customMaxIsRespected() {
        val devices = listOf(1, 2, 3, 4)
        assertEquals(listOf(1, 2), DeviceCenterOneRowPolicy.truncate(devices, max = 2))
        assertNull(DeviceCenterOneRowPolicy.truncate(devices, max = 4))
    }
}
