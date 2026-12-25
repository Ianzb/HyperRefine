package cn.ianzb.hyperrefine.hook.intentball

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IntentBallTouchLogicTest {

    @Test
    fun candidateDelayStaysBeforeConfiguredLongPressTimeout() {
        assertEquals(165L, IntentBallTouchPolicy.candidateDelayMs(300))
        assertEquals(220L, IntentBallTouchPolicy.candidateDelayMs(400))
        assertEquals(260L, IntentBallTouchPolicy.candidateDelayMs(500))
        assertEquals(150L, IntentBallTouchPolicy.candidateDelayMs(100))
        assertEquals(260L, IntentBallTouchPolicy.candidateDelayMs(5000))
    }

    @Test
    fun bottomBandUsesNavInsetWithClamp() {
        assertEquals(96, IntentBallTouchPolicy.bottomBandHeightPx(60, 3f))
        assertEquals(72, IntentBallTouchPolicy.bottomBandHeightPx(0, 3f))
        assertEquals(216, IntentBallTouchPolicy.bottomBandHeightPx(400, 3f))
        assertEquals(32, IntentBallTouchPolicy.bottomBandHeightPx(20, 1f))
        assertEquals(24, IntentBallTouchPolicy.bottomBandHeightPx(-10, 0f))
    }

    @Test
    fun bottomBandAndSlopRejectInvalidInput() {
        assertTrue(IntentBallTouchPolicy.isInBottomBand(540f, 2560f, 1080, 2608, 96))
        assertFalse(IntentBallTouchPolicy.isInBottomBand(540f, 2400f, 1080, 2608, 96))
        assertFalse(IntentBallTouchPolicy.isInBottomBand(-1f, 2560f, 1080, 2608, 96))
        assertFalse(IntentBallTouchPolicy.isInBottomBand(Float.NaN, 2560f, 1080, 2608, 96))
        assertFalse(IntentBallTouchPolicy.isInBottomBand(0f, 0f, 0, 2608, 96))
    }

    @Test
    fun tokenValidationAndConstantTimeCompare() {
        val first = IntentBallBridgeProtocol.generateToken()
        val second = IntentBallBridgeProtocol.generateToken()
        assertTrue(IntentBallBridgeProtocol.isValidToken(first))
        assertTrue(IntentBallBridgeProtocol.isValidToken(second))
        assertEquals(32, first.length)
        assertTrue(first != second)
        assertFalse(IntentBallBridgeProtocol.isValidToken(null))
        assertFalse(IntentBallBridgeProtocol.isValidToken(""))
        assertFalse(IntentBallBridgeProtocol.isValidToken("A".repeat(32)))
        assertFalse(IntentBallBridgeProtocol.isValidToken("0".repeat(31)))
        assertTrue(IntentBallBridgeProtocol.tokensEqual(first, first))
        assertFalse(IntentBallBridgeProtocol.tokensEqual(first, second))
        assertFalse(IntentBallBridgeProtocol.tokensEqual(first, null))
        val changed = first.dropLast(1) + (if (first.last() == '0') '1' else '0')
        assertFalse(IntentBallBridgeProtocol.tokensEqual(first, changed))
        assertEquals(
            IntentBallBridgeProtocol.BRIDGE_DATA_PREFIX + first,
            IntentBallBridgeProtocol.bridgeIntentData(first),
        )
        assertTrue(
            IntentBallBridgeProtocol.bridgeIntentData(first) !=
                IntentBallBridgeProtocol.bridgeIntentData(second),
        )
    }

    @Test
    fun trackerSchedulesCandidateAndStartsOnlyOnDeadline() {
        val tracker = IntentBallGestureTracker()
        val down = point(7, 540f, 2560f, 1000L, 1000L)
        val commands = tracker.onDown(down, candidateId = 11L, delayMs = 165L, allowed = true)
        assertEquals(
            listOf(IntentBallGestureCommand.ScheduleCandidate(11L, 165L)),
            commands,
        )
        assertTrue(tracker.isCandidate())
        assertFalse(tracker.isActive())
        // 同一候选期内小幅移动不产生转发，但保留最新坐标
        val moved = point(7, 543f, 2561f, 1000L, 1040L)
        assertTrue(tracker.onMove(7, moved).isEmpty())
        assertTrue(tracker.onCandidateDeadline(10L).isEmpty())
        assertTrue(tracker.isCandidate())
        val started = tracker.onCandidateDeadline(11L)
        assertEquals(listOf(IntentBallGestureCommand.StartSession(moved)), started)
        assertTrue(tracker.isActive())
    }

    @Test
    fun trackerKeepsCandidateWhileFingerStaysInBandAndCancelsWhenLeaving() {
        val tracker = IntentBallGestureTracker()
        tracker.onDown(point(1, 500f, 2500f, 0L, 0L), 1L, 165L, allowed = true)
        val moved = point(1, 540f, 2530f, 0L, 50L)
        assertTrue(tracker.onMove(1, moved).isEmpty())
        assertTrue(tracker.isCandidate())
        assertEquals(listOf(IntentBallGestureCommand.StartSession(moved)), tracker.onCandidateDeadline(1L))

        val leaving = IntentBallGestureTracker()
        leaving.onDown(point(1, 500f, 2500f, 0L, 0L), 2L, 165L, allowed = true)
        val commands = leaving.onMove(1, point(1, 500f, 2400f, 0L, 50L), withinCandidateBand = false)
        assertEquals(listOf(IntentBallGestureCommand.CancelCandidate), commands)
        assertFalse(leaving.isCandidate())
        assertTrue(leaving.onCandidateDeadline(2L).isEmpty())
    }

    @Test
    fun trackerIgnoresOtherPointerIdAndRejectsNotAllowedTouches() {
        val tracker = IntentBallGestureTracker()
        assertTrue(
            tracker.onDown(point(2, 500f, 2500f, 0L, 0L), 1L, 165L, allowed = false).isEmpty(),
        )
        tracker.onDown(point(2, 500f, 2500f, 0L, 0L), 2L, 165L, allowed = true)
        assertTrue(tracker.onMove(3, point(3, 500f, 2500f, 0L, 10L)).isEmpty())
        assertTrue(tracker.onUp(3, point(3, 500f, 2500f, 0L, 20L)).isEmpty())
        assertTrue(tracker.isCandidate())
    }

    @Test
    fun trackerForwardsMovesAndFinishesOnUp() {
        val tracker = activeTracker()
        val move = point(4, 560f, 2520f, 1000L, 1400L)
        assertEquals(listOf(IntentBallGestureCommand.Move(move)), tracker.onMove(4, move))
        val up = point(4, 600f, 2500f, 1000L, 1600L)
        assertEquals(
            listOf(IntentBallGestureCommand.End(IntentBallBridgeProtocol.ACTION_UP, up)),
            tracker.onUp(4, up),
        )
        assertTrue(tracker.onMove(4, up).isEmpty())
        assertTrue(tracker.onUp(4, up).isEmpty())
    }

    @Test
    fun trackerForwardsPrimaryCancelAndAbortsOnSecondaryPointer() {
        val tracker = activeTracker()
        val cancelPoint = point(4, 560f, 2520f, 1000L, 1450L)
        assertEquals(
            listOf(IntentBallGestureCommand.End(IntentBallBridgeProtocol.ACTION_CANCEL, cancelPoint)),
            tracker.onCancel(cancelPoint),
        )

        val second = activeTracker()
        val firstMove = point(4, 550f, 2530f, 1000L, 1200L)
        second.onMove(4, firstMove)
        assertEquals(listOf(IntentBallGestureCommand.AbortActive), second.onSecondaryPointer())
        assertFalse(second.isActive())

        val pending = IntentBallGestureTracker()
        pending.onDown(point(1, 500f, 2500f, 0L, 0L), 9L, 165L, allowed = true)
        assertEquals(listOf(IntentBallGestureCommand.CancelCandidate), pending.onSecondaryPointer())
    }

    @Test
    fun trackerNewDownAbortsPreviousActiveSession() {
        val tracker = activeTracker()
        val commands = tracker.onDown(point(9, 200f, 2000f, 2000L, 2000L), 3L, 165L, allowed = true)
        assertEquals(
            listOf(
                IntentBallGestureCommand.AbortActive,
                IntentBallGestureCommand.ScheduleCandidate(3L, 165L),
            ),
            commands,
        )
        assertTrue(tracker.isCandidate())
    }

    @Test
    fun coalescerFiltersBaselineAndCoalescesMoves() {
        val coalescer = IntentBallTouchCoalescer()
        coalescer.setBaseline(5L)
        assertFalse(coalescer.offer(event(5L, IntentBallBridgeProtocol.ACTION_MOVE, 500f, 2500f)))
        assertFalse(coalescer.offer(event(4L, IntentBallBridgeProtocol.ACTION_UP, 500f, 2500f)))
        assertTrue(coalescer.offer(event(6L, IntentBallBridgeProtocol.ACTION_MOVE, 510f, 2500f)))
        assertTrue(coalescer.offer(event(7L, IntentBallBridgeProtocol.ACTION_MOVE, 520f, 2500f)))
        assertFalse(coalescer.offer(event(7L, IntentBallBridgeProtocol.ACTION_MOVE, 530f, 2500f)))
        val first = coalescer.drain()
        assertEquals(1, first.size)
        assertEquals(7L, first[0].seq)
        assertTrue(coalescer.offer(event(8L, IntentBallBridgeProtocol.ACTION_MOVE, 540f, 2500f)))
        assertTrue(coalescer.offer(event(9L, IntentBallBridgeProtocol.ACTION_UP, 550f, 2500f)))
        assertTrue(coalescer.hasEndedInput())
        assertFalse(coalescer.offer(event(10L, IntentBallBridgeProtocol.ACTION_MOVE, 560f, 2500f)))
        val tail = coalescer.drain()
        assertEquals(listOf(8L, 9L), tail.map { it.seq })
        assertEquals(
            listOf(IntentBallBridgeProtocol.ACTION_MOVE, IntentBallBridgeProtocol.ACTION_UP),
            tail.map { it.action },
        )
        assertTrue(coalescer.drain().isEmpty())
    }

    @Test
    fun coalescerReleaseDropsQueuedEvents() {
        val coalescer = IntentBallTouchCoalescer()
        assertTrue(coalescer.offer(event(1L, IntentBallBridgeProtocol.ACTION_MOVE, 500f, 2500f)))
        coalescer.release()
        assertTrue(coalescer.isReleased())
        assertTrue(coalescer.hasEndedInput())
        assertTrue(coalescer.drain().isEmpty())
        assertFalse(coalescer.offer(event(2L, IntentBallBridgeProtocol.ACTION_UP, 500f, 2500f)))
    }

    @Test
    fun coalescerPrunesPreBaselineEventsQueuedDuringHandshake() {
        val coalescer = IntentBallTouchCoalescer()
        assertTrue(coalescer.offer(event(4L, IntentBallBridgeProtocol.ACTION_MOVE, 500f, 2500f)))
        assertTrue(coalescer.offer(event(5L, IntentBallBridgeProtocol.ACTION_MOVE, 505f, 2500f)))
        coalescer.setBaseline(5L)
        assertTrue(coalescer.drain().isEmpty())
        assertTrue(coalescer.offer(event(6L, IntentBallBridgeProtocol.ACTION_MOVE, 510f, 2500f)))
        assertEquals(listOf(6L), coalescer.drain().map { it.seq })
    }

    private fun activeTracker(): IntentBallGestureTracker {
        val tracker = IntentBallGestureTracker()
        tracker.onDown(point(4, 500f, 2500f, 1000L, 1000L), 1L, 165L, allowed = true)
        val started = tracker.onCandidateDeadline(1L)
        assertNotNull(started.singleOrNull() as? IntentBallGestureCommand.StartSession)
        return tracker
    }

    private fun point(
        pointerId: Int,
        x: Float,
        y: Float,
        downTime: Long,
        eventTime: Long,
    ) = IntentBallTouchPoint(pointerId, x, y, downTime, eventTime)

    private fun event(seq: Long, action: Int, x: Float, y: Float) =
        IntentBallBridgeEvent(seq, action, x, y, 1000L, 1000L + seq)
}
