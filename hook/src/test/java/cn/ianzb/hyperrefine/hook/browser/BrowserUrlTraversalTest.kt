package cn.ianzb.hyperrefine.hook.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserUrlTraversalTest {

    @Test
    fun depthLimitStopsRecursion() {
        val guard = BrowserUrlRecovery.UrlTraversalGuard(maxDepth = 2, maxNodes = 100, itemLimit = 10)
        assertTrue(guard.enter(Any(), 0))
        assertTrue(guard.enter(Any(), 1))
        assertTrue(guard.enter(Any(), 2))
        assertFalse(guard.enter(Any(), 3))
        assertFalse(guard.visit(3))
        assertTrue(guard.visit(2))
    }

    @Test
    fun cycleIsDetectedByIdentityNotEquality() {
        val guard = BrowserUrlRecovery.UrlTraversalGuard(maxDepth = 8, maxNodes = 100, itemLimit = 10)
        val cyclic = ArrayList<Any?>()
        cyclic.add(cyclic)
        val equalButDifferent = listOf(1)
        val anotherEqual = listOf(1)

        assertTrue(guard.enter(cyclic, 0))
        assertFalse(guard.enter(cyclic, 0))
        assertFalse(guard.enter(cyclic, 1))
        assertTrue(guard.enter(equalButDifferent, 1))
        assertTrue(guard.enter(anotherEqual, 1))
    }

    @Test
    fun nodeBudgetBoundsTraversal() {
        val guard = BrowserUrlRecovery.UrlTraversalGuard(maxDepth = 4, maxNodes = 3, itemLimit = 256)
        assertTrue(guard.visit(0))
        assertTrue(guard.enter(Any(), 0))
        assertTrue(guard.enter(Any(), 0))
        assertFalse(guard.enter(Any(), 0))
        assertFalse(guard.visit(0))
        assertFalse(guard.mayContinue())
        assertTrue(guard.exhausted)
        assertEquals(3, guard.visitCount)
    }

    @Test
    fun defaultLimitsAreBounded() {
        assertEquals(4, BrowserUrlRecovery.MAX_DEPTH)
        assertEquals(256, BrowserUrlRecovery.MAX_NODES)
        assertEquals(256, BrowserUrlRecovery.MAX_CONTAINER_ITEMS)
        val guard = BrowserUrlRecovery.UrlTraversalGuard()
        assertEquals(256, guard.itemLimit)
        var entered = 0
        while (guard.enter(Any(), 0)) entered++
        assertEquals(256, entered)
        assertTrue(guard.exhausted)
    }
}
