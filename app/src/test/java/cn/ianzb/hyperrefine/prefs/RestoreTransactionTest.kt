package cn.ianzb.hyperrefine.prefs

import org.junit.Assert.*
import org.junit.Test

class RestoreTransactionTest {
    @Test fun failedStepAlsoRollsBackAndContinuesAfterUndoError() {
        val order = mutableListOf<Int>()
        val failure = runCatching {
            RestoreTransaction().execute {
                step({ order.add(1) }) { order.add(10) }
                step({ order.add(2); error("secondary") }) { order.add(20); error("primary") }
            }
        }.exceptionOrNull()
        assertEquals(listOf(10, 20, 2, 1), order)
        assertEquals("primary", failure?.message)
        assertEquals("secondary", failure?.suppressed?.single()?.message)
    }

    @Test fun successDoesNotRollBack() {
        var value = 0
        RestoreTransaction().execute { step({ value = 0 }) { value = 1 } }
        assertEquals(1, value)
    }
}
