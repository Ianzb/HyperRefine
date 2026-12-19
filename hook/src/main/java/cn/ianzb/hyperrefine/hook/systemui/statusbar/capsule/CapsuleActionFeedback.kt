/*
 * Modified for HyperRefine: pure feedback state machine for official tile clicks with neutral
 * outcomes when the pre-click state is unknown and a hard deadline independent of candidate state.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import java.util.concurrent.atomic.AtomicLong

internal class CapsuleActionFeedback(
    private val beforeActive: Boolean?,
    startedAtMs: Long,
    private val pollIntervalMs: Long = DEFAULT_POLL_INTERVAL_MS,
    timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val stablePollsRequired: Int = DEFAULT_STABLE_POLLS,
) {
    sealed class Decision {
        data class Wait(val delayMs: Long) : Decision()
        /** [active] 为 null 表示中性反馈，不承诺切换结果。 */
        data class Finish(val active: Boolean?) : Decision()
    }

    private val deadlineMs = run {
        val safeStart = startedAtMs.coerceAtLeast(0L)
        val safeTimeout = timeoutMs.coerceAtLeast(0L)
        if (safeStart > Long.MAX_VALUE - safeTimeout) Long.MAX_VALUE else safeStart + safeTimeout
    }
    private var candidate: Boolean? = null
    private var stablePolls = 0
    private var finished = false

    fun poll(nowMs: Long, afterActive: Boolean?): Decision {
        if (finished) return finish(null)
        if (beforeActive == null) return finish(null)
        if (nowMs >= deadlineMs) return finish(null)
        if (afterActive != null && afterActive != beforeActive) {
            if (candidate == afterActive) {
                stablePolls++
            } else {
                candidate = afterActive
                stablePolls = 1
            }
            if (stablePolls >= stablePollsRequired) {
                return finish(afterActive)
            }
        } else {
            candidate = null
            stablePolls = 0
        }
        val remaining = deadlineMs - nowMs
        val delay = minOf(pollIntervalMs, remaining).coerceAtLeast(1L)
        return Decision.Wait(delay)
    }

    private fun finish(active: Boolean?): Decision.Finish {
        finished = true
        return Decision.Finish(active)
    }

    companion object {
        const val DEFAULT_POLL_INTERVAL_MS = 80L
        const val DEFAULT_TIMEOUT_MS = 900L
        const val DEFAULT_STABLE_POLLS = 2
    }
}

internal class CapsuleFeedbackGate {
    private val generation = AtomicLong(0L)

    fun nextToken(): Long = generation.incrementAndGet()

    fun isActive(token: Long): Boolean = generation.get() == token
}
