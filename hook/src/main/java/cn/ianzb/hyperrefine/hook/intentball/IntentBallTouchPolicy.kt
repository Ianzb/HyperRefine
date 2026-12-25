package cn.ianzb.hyperrefine.hook.intentball

import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** 桌面侧识别「长按手势条」的纯策略：只有落在底部手势区且静止的触摸才启动桥接候选。 */
object IntentBallTouchPolicy {

    const val DEFAULT_LONG_PRESS_TIMEOUT_MS = 400
    const val MIN_CANDIDATE_DELAY_MS = 150L
    const val MAX_CANDIDATE_DELAY_MS = 260L
    const val MIN_BAND_DP = 24f
    const val MAX_BAND_DP = 72f
    const val BAND_EXTRA_DP = 12f

    fun candidateDelayMs(longPressTimeoutMs: Int): Long {
        val timeout = longPressTimeoutMs.coerceIn(100, 5_000)
        return (timeout * 0.55).roundToLong()
            .coerceIn(MIN_CANDIDATE_DELAY_MS, MAX_CANDIDATE_DELAY_MS)
    }

    fun bottomBandHeightPx(navInsetPx: Int, density: Float): Int {
        val safeDensity = if (density.isFinite() && density > 0f) density else 1f
        val inset = navInsetPx.coerceAtLeast(0).toFloat()
        val raw = inset + BAND_EXTRA_DP * safeDensity
        return raw
            .coerceIn(MIN_BAND_DP * safeDensity, MAX_BAND_DP * safeDensity)
            .roundToInt()
    }

    fun isInBottomBand(
        x: Float,
        y: Float,
        width: Int,
        height: Int,
        bandPx: Int,
        edgeTolerancePx: Float = 0f,
    ): Boolean {
        if (width <= 0 || height <= 0 || bandPx <= 0) return false
        if (!x.isFinite() || !y.isFinite()) return false
        val tolerance = if (edgeTolerancePx.isFinite()) edgeTolerancePx.coerceAtLeast(0f) else 0f
        if (x < 0f || x > width + tolerance) return false
        if (y < height - bandPx || y > height + tolerance) return false
        return true
    }

    fun isWithinSlop(dx: Float, dy: Float, slopPx: Float): Boolean {
        if (!dx.isFinite() || !dy.isFinite()) return false
        val slop = if (slopPx.isFinite()) slopPx.coerceAtLeast(0f) else 0f
        return dx * dx + dy * dy <= slop * slop
    }
}

sealed interface IntentBallGestureCommand {
    data class ScheduleCandidate(val candidateId: Long, val delayMs: Long) : IntentBallGestureCommand
    data object CancelCandidate : IntentBallGestureCommand
    data class StartSession(val point: IntentBallTouchPoint) : IntentBallGestureCommand
    data class Move(val point: IntentBallTouchPoint) : IntentBallGestureCommand
    data class End(val action: Int, val point: IntentBallTouchPoint) : IntentBallGestureCommand
    data object AbortActive : IntentBallGestureCommand
}

/**
 * 桌面触摸监听的状态机：只跟踪单指、同一 pointerId 的触摸。
 * 候选触发前移动超过 touch slop 即取消；已经交给桥接的会话在第二指出现时直接中止，
 * 不向官方窗口合成 UP/CANCEL，避免误触发识屏。
 */
class IntentBallGestureTracker(private val slopPx: Float) {

    private enum class State { IDLE, CANDIDATE, ACTIVE }

    private var state = State.IDLE
    private var pointerId = -1
    private var candidateId = -1L
    private var downX = 0f
    private var downY = 0f
    private var lastPoint: IntentBallTouchPoint? = null

    fun isActive(): Boolean = state == State.ACTIVE

    fun isCandidate(): Boolean = state == State.CANDIDATE

    fun onDown(
        point: IntentBallTouchPoint,
        candidateId: Long,
        delayMs: Long,
        allowed: Boolean,
    ): List<IntentBallGestureCommand> {
        val commands = ArrayList<IntentBallGestureCommand>(3)
        when (state) {
            State.ACTIVE -> commands += IntentBallGestureCommand.AbortActive
            State.CANDIDATE -> commands += IntentBallGestureCommand.CancelCandidate
            State.IDLE -> Unit
        }
        reset()
        if (!allowed) return commands
        if (!IntentBallBridgeProtocol.isValidCoordinate(point.x, point.y)) return commands
        if (point.pointerId < 0 || delayMs <= 0L) return commands
        state = State.CANDIDATE
        pointerId = point.pointerId
        this.candidateId = candidateId
        downX = point.x
        downY = point.y
        lastPoint = point
        commands += IntentBallGestureCommand.ScheduleCandidate(candidateId, delayMs)
        return commands
    }

    fun onMove(pointerId: Int, point: IntentBallTouchPoint): List<IntentBallGestureCommand> {
        if (state == State.IDLE || pointerId != this.pointerId) return emptyList()
        if (!IntentBallBridgeProtocol.isValidCoordinate(point.x, point.y)) return emptyList()
        lastPoint = point
        if (state == State.CANDIDATE) {
            if (IntentBallTouchPolicy.isWithinSlop(point.x - downX, point.y - downY, slopPx)) {
                return emptyList()
            }
            reset()
            return listOf(IntentBallGestureCommand.CancelCandidate)
        }
        return listOf(IntentBallGestureCommand.Move(point))
    }

    fun onUp(pointerId: Int, point: IntentBallTouchPoint): List<IntentBallGestureCommand> {
        if (state == State.IDLE || pointerId != this.pointerId) return emptyList()
        val previous = state
        val fallback = lastPoint
        reset()
        return when (previous) {
            State.CANDIDATE -> listOf(IntentBallGestureCommand.CancelCandidate)
            State.ACTIVE -> {
                val target = if (IntentBallBridgeProtocol.isValidCoordinate(point.x, point.y)) {
                    point
                } else {
                    fallback ?: return emptyList()
                }
                listOf(IntentBallGestureCommand.End(IntentBallBridgeProtocol.ACTION_UP, target))
            }
            State.IDLE -> emptyList()
        }
    }

    fun onCancel(point: IntentBallTouchPoint? = null): List<IntentBallGestureCommand> {
        if (state == State.IDLE) return emptyList()
        val previous = state
        val fallback = lastPoint
        reset()
        return when (previous) {
            State.CANDIDATE -> listOf(IntentBallGestureCommand.CancelCandidate)
            State.ACTIVE -> {
                val target = point?.takeIf {
                    IntentBallBridgeProtocol.isValidCoordinate(it.x, it.y)
                } ?: fallback ?: return emptyList()
                listOf(
                    IntentBallGestureCommand.End(IntentBallBridgeProtocol.ACTION_CANCEL, target),
                )
            }
            State.IDLE -> emptyList()
        }
    }

    fun onSecondaryPointer(point: IntentBallTouchPoint? = null): List<IntentBallGestureCommand> {
        if (state == State.IDLE) return emptyList()
        val previous = state
        if (previous == State.ACTIVE && point != null && lastPoint != null) {
            lastPoint = point
        }
        reset()
        return when (previous) {
            State.CANDIDATE -> listOf(IntentBallGestureCommand.CancelCandidate)
            State.ACTIVE -> listOf(IntentBallGestureCommand.AbortActive)
            State.IDLE -> emptyList()
        }
    }

    fun onCandidateDeadline(candidateId: Long): List<IntentBallGestureCommand> {
        if (state != State.CANDIDATE || this.candidateId != candidateId) return emptyList()
        val point = lastPoint ?: return emptyList()
        state = State.ACTIVE
        return listOf(IntentBallGestureCommand.StartSession(point))
    }

    fun abort(): List<IntentBallGestureCommand> {
        if (state == State.IDLE) return emptyList()
        val previous = state
        reset()
        return when (previous) {
            State.CANDIDATE -> listOf(IntentBallGestureCommand.CancelCandidate)
            State.ACTIVE -> listOf(IntentBallGestureCommand.AbortActive)
            State.IDLE -> emptyList()
        }
    }

    private fun reset() {
        state = State.IDLE
        pointerId = -1
        candidateId = -1L
        downX = 0f
        downY = 0f
        lastPoint = null
    }
}
