package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule.CapsuleActionFeedback.Decision
import cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule.CapsuleActionFeedback.Decision.Finish
import cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule.CapsuleActionFeedback.Decision.Wait
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapsuleActionFeedbackTest {

    @Test
    fun initialUnknownStateNeverInfersSuccessFromSingleAfterState() {
        for (after in listOf(true, false, null)) {
            val feedback = CapsuleActionFeedback(beforeActive = null, startedAtMs = 0L)
            assertEquals(Finish(null), feedback.poll(80L, after))
        }
    }

    @Test
    fun stableChangeBeforeDeadlineConfirmsActualOutcome() {
        val feedback = CapsuleActionFeedback(beforeActive = false, startedAtMs = 0L)
        assertEquals(Wait(80L), feedback.poll(80L, true))
        assertEquals(Finish(true), feedback.poll(160L, true))
    }

    @Test
    fun oscillatingStateStopsAtHardDeadlineEvenWithCandidateState() {
        val feedback = CapsuleActionFeedback(beforeActive = false, startedAtMs = 0L)
        var now = 0L
        var step = 0
        var decision: Decision = Wait(0L)
        while (decision is Wait) {
            now += decision.delayMs
            val after = if (now >= 900L || step % 2 == 0) true else null
            decision = feedback.poll(now, after)
            step++
            assertTrue("poll must not continue past the hard deadline", now <= 900L)
        }
        assertEquals(Finish(null), decision)
        assertEquals(900L, now)
        assertEquals(Finish(null), feedback.poll(now + 80L, true))
    }

    @Test
    fun unchangedStateTimesOutToNeutralAtDeadline() {
        val feedback = CapsuleActionFeedback(beforeActive = false, startedAtMs = 0L)
        var now = 0L
        var decision: Decision = Wait(0L)
        var polls = 0
        while (decision is Wait) {
            now += decision.delayMs
            decision = feedback.poll(now, false)
            polls++
            assertTrue(polls < 100)
        }
        assertEquals(Finish(null), decision)
        assertEquals(900L, now)
    }

    @Test
    fun unreadableAfterStateNeverConfirmsSuccess() {
        val feedback = CapsuleActionFeedback(beforeActive = true, startedAtMs = 0L)
        var now = 0L
        var decision: Decision = Wait(0L)
        while (decision is Wait) {
            now += decision.delayMs
            decision = feedback.poll(now, null)
            assertTrue(now <= 900L)
        }
        assertEquals(Finish(null), decision)
    }

    @Test
    fun consecutiveOperationTokenCancelsPreviousFeedback() {
        val gate = CapsuleFeedbackGate()
        val first = gate.nextToken()
        assertTrue(gate.isActive(first))
        assertEquals(Wait(80L), CapsuleActionFeedback(true, 0L).poll(80L, false))

        val second = gate.nextToken()
        assertFalse(gate.isActive(first))
        assertTrue(gate.isActive(second))

        val newFeedback = CapsuleActionFeedback(beforeActive = false, startedAtMs = 1000L)
        assertEquals(Wait(80L), newFeedback.poll(1080L, true))
        assertEquals(Finish(true), newFeedback.poll(1160L, true))
    }
}
