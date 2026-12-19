package cn.ianzb.hyperrefine.hook.systemui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoundedLayoutWaiterTest {

    private class FakeScheduler {
        val pending = ArrayList<Pair<Runnable, Long>>()
        var removeCalls = 0

        val postDelayed: (Runnable, Long) -> Unit = { runnable, delayMs ->
            pending.add(runnable to delayMs)
        }

        val removeCallbacks: (Runnable) -> Unit = { runnable ->
            removeCalls++
            pending.removeAll { it.first === runnable }
        }

        fun runNext(): Long? {
            if (pending.isEmpty()) return null
            val next = pending.removeAt(0)
            next.first.run()
            return next.second
        }
    }

    @Test
    fun startIsDedupedAndRetriesUntilSuccessWithSingleCallback() {
        val scheduler = FakeScheduler()
        val outcomes = ArrayList<BoundedLayoutWaiter.Outcome>()
        var attempts = 0
        val waiter = BoundedLayoutWaiter(
            maxAttempts = 4,
            retryDelayMs = 50L,
            postDelayed = scheduler.postDelayed,
            removeCallbacks = scheduler.removeCallbacks,
        )

        waiter.start(
            onAttempt = {
                attempts++
                attempts >= 2
            },
            onResult = { outcomes += it },
        )
        waiter.start(
            onAttempt = { error("duplicate start must be ignored") },
            onResult = { error("duplicate result must be ignored") },
        )
        assertTrue(waiter.isActive)
        assertEquals(1, scheduler.pending.size)
        assertEquals(0L, scheduler.pending[0].second)

        assertEquals(0L, scheduler.runNext())
        assertTrue(waiter.isActive)
        assertEquals(1, scheduler.pending.size)
        assertEquals(50L, scheduler.pending[0].second)

        assertEquals(50L, scheduler.runNext())
        assertFalse(waiter.isActive)
        assertEquals(2, attempts)
        assertEquals(listOf(BoundedLayoutWaiter.Outcome.APPLIED), outcomes)
        assertTrue(scheduler.pending.isEmpty())
    }

    @Test
    fun givesUpAfterBoundedAttemptsAndRemovesPendingCallback() {
        val scheduler = FakeScheduler()
        val outcomes = ArrayList<BoundedLayoutWaiter.Outcome>()
        var attempts = 0
        val waiter = BoundedLayoutWaiter(
            maxAttempts = 3,
            retryDelayMs = 50L,
            postDelayed = scheduler.postDelayed,
            removeCallbacks = scheduler.removeCallbacks,
        )

        waiter.start(
            onAttempt = {
                attempts++
                false
            },
            onResult = { outcomes += it },
        )

        assertEquals(0L, scheduler.runNext())
        assertTrue(waiter.isActive)
        assertEquals(50L, scheduler.runNext())
        assertTrue(waiter.isActive)
        assertEquals(50L, scheduler.runNext())

        assertFalse(waiter.isActive)
        assertEquals(3, attempts)
        assertEquals(listOf(BoundedLayoutWaiter.Outcome.EXHAUSTED), outcomes)
        assertTrue(scheduler.pending.isEmpty())
        assertTrue(scheduler.removeCalls > 0)

        waiter.cancel()
        assertEquals(1, outcomes.size)
    }

    @Test
    fun cancelStopsRetryAndRemovesPendingCallbackOnce() {
        val scheduler = FakeScheduler()
        val outcomes = ArrayList<BoundedLayoutWaiter.Outcome>()
        var attempts = 0
        val waiter = BoundedLayoutWaiter(
            maxAttempts = 5,
            retryDelayMs = 50L,
            postDelayed = scheduler.postDelayed,
            removeCallbacks = scheduler.removeCallbacks,
        )

        waiter.start(
            onAttempt = {
                attempts++
                false
            },
            onResult = { outcomes += it },
        )
        assertEquals(0L, scheduler.runNext())
        assertEquals(1, scheduler.pending.size)

        waiter.cancel()
        assertFalse(waiter.isActive)
        assertTrue(scheduler.pending.isEmpty())
        assertEquals(listOf(BoundedLayoutWaiter.Outcome.CANCELLED), outcomes)
        assertEquals(1, attempts)

        waiter.cancel()
        assertEquals(1, outcomes.size)
        assertEquals(null, scheduler.runNext())
        assertEquals(1, attempts)
    }

    @Test
    fun attemptExceptionCountsTowardBudgetAndCanStillApply() {
        val scheduler = FakeScheduler()
        val outcomes = ArrayList<BoundedLayoutWaiter.Outcome>()
        var attempts = 0
        val waiter = BoundedLayoutWaiter(
            maxAttempts = 3,
            retryDelayMs = 40L,
            postDelayed = scheduler.postDelayed,
            removeCallbacks = scheduler.removeCallbacks,
        )

        waiter.start(
            onAttempt = {
                attempts++
                when (attempts) {
                    1, 2 -> throw IllegalStateException("layout unavailable")
                    else -> true
                }
            },
            onResult = { outcomes += it },
        )
        assertEquals(0L, scheduler.runNext())
        assertEquals(40L, scheduler.runNext())
        assertEquals(40L, scheduler.runNext())

        assertFalse(waiter.isActive)
        assertEquals(3, attempts)
        assertEquals(listOf(BoundedLayoutWaiter.Outcome.APPLIED), outcomes)
    }

    @Test
    fun cancelBeforeStartDoesNothingAndWaiterCanRunAgainAfterFinish() {
        val scheduler = FakeScheduler()
        val outcomes = ArrayList<BoundedLayoutWaiter.Outcome>()
        val waiter = BoundedLayoutWaiter(
            maxAttempts = 2,
            retryDelayMs = 10L,
            postDelayed = scheduler.postDelayed,
            removeCallbacks = scheduler.removeCallbacks,
        )

        waiter.cancel()
        assertFalse(waiter.isActive)
        assertTrue(outcomes.isEmpty())

        waiter.start({ true }, { outcomes += it })
        assertEquals(0L, scheduler.runNext())
        assertFalse(waiter.isActive)
        assertEquals(listOf(BoundedLayoutWaiter.Outcome.APPLIED), outcomes)

        waiter.start({ false }, { outcomes += it })
        assertEquals(0L, scheduler.runNext())
        assertEquals(10L, scheduler.runNext())
        assertEquals(
            listOf(BoundedLayoutWaiter.Outcome.APPLIED, BoundedLayoutWaiter.Outcome.EXHAUSTED),
            outcomes,
        )
    }
}
