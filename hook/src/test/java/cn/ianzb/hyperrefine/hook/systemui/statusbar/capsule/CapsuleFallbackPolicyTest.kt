package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule.CapsuleOutcomeConfirmation.Decision
import cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule.CapsuleOutcomeConfirmation.Decision.Toast
import cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule.CapsuleOutcomeConfirmation.Decision.Wait
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CapsuleFallbackPolicyTest {

    @Test
    fun failedSettingsOrSystemWriteReportsFailureInsteadOfConfirmation() {
        for (label in listOf("省电模式", "自动旋转", "飞行模式")) {
            var reads = 0
            val result = CapsuleFallbackPolicy.afterWrite(
                label = label,
                beforeActive = false,
                write = { false },
                readActive = {
                    reads++
                    true
                },
            )
            assertEquals(
                CapsuleFallbackAction.Message(CapsuleFallbackPolicy.failureMessage(label)),
                result,
            )
            assertEquals(0, reads)
        }

        val wifiFailure = CapsuleFallbackPolicy.afterWrite(
            label = "Wi-Fi",
            beforeActive = true,
            write = { false },
            readActive = { false },
        )
        assertEquals(CapsuleFallbackAction.Message("切换 Wi-Fi 失败"), wifiFailure)
    }

    @Test
    fun throwingWriteReportsFailureAndInvokesErrorHook() {
        var caught: Throwable? = null
        val result = CapsuleFallbackPolicy.afterWrite(
            label = "自动旋转",
            beforeActive = false,
            write = { throw IllegalStateException("settings denied") },
            readActive = { true },
            onError = { caught = it },
        )

        assertEquals(CapsuleFallbackAction.Message("切换自动旋转失败"), result)
        assertTrue(caught is IllegalStateException)
    }

    @Test
    fun acceptedWriteWaitsForStableConfirmedState() {
        val action = CapsuleFallbackPolicy.afterWrite(
            label = "Wi-Fi",
            beforeActive = false,
            write = { true },
            readActive = { true },
        ) as CapsuleFallbackAction.Confirm
        val enabled = CapsuleOutcomeConfirmation(
            label = action.label,
            beforeActive = action.beforeActive,
            startedAtMs = 0L,
        )
        assertEquals(Wait(80L), enabled.poll(80L, action.readActive))
        assertEquals(Toast("Wi-Fi已开启"), enabled.poll(160L, action.readActive))

        val disabled = CapsuleOutcomeConfirmation(
            label = "蓝牙",
            beforeActive = true,
            startedAtMs = 0L,
        )
        assertEquals(Wait(80L), disabled.poll(80L) { false })
        assertEquals(Toast("蓝牙已关闭"), disabled.poll(160L) { false })
    }

    @Test
    fun unconfirmedOrUnreadableFallbackStateEndsNeutralAtDeadline() {
        val unchanged = CapsuleOutcomeConfirmation("蓝牙", beforeActive = false, startedAtMs = 0L)
        val (unchangedDecision, unchangedAt) = pollToFinish(unchanged) { false }
        assertEquals(Toast("蓝牙切换已触发"), unchangedDecision)
        assertEquals(900L, unchangedAt)

        val unreadable = CapsuleOutcomeConfirmation("移动数据", beforeActive = false, startedAtMs = 0L)
        val (unreadableDecision, unreadableAt) = pollToFinish(unreadable) {
            throw IllegalStateException("unavailable")
        }
        assertEquals(Toast("移动数据切换已触发"), unreadableDecision)
        assertEquals(900L, unreadableAt)
    }

    @Test
    fun oscillatingFallbackConfirmationEndsNeutralAtDeadline() {
        val confirmation = CapsuleOutcomeConfirmation("省电模式", beforeActive = false, startedAtMs = 0L)
        var now = 0L
        var step = 0
        var decision: Decision = Wait(0L)
        while (decision is Wait) {
            now += decision.delayMs
            val after = when {
                now >= 900L -> true
                step % 2 == 0 -> true
                else -> null
            }
            decision = confirmation.poll(now) { after }
            step++
            assertTrue("poll must not continue past the hard deadline", now <= 900L)
        }
        assertEquals(Toast("省电模式切换已触发"), decision)
        assertEquals(900L, now)
    }

    @Test
    fun unknownBeforeStateUsesNeutralWithoutReading() {
        var reads = 0
        val confirmation = CapsuleOutcomeConfirmation("手电筒", beforeActive = null, startedAtMs = 0L)
        val decision = confirmation.poll(80L) {
            reads++
            true
        }
        assertEquals(Toast("手电筒切换已触发"), decision)
        assertEquals(0, reads)
    }

    private fun pollToFinish(
        confirmation: CapsuleOutcomeConfirmation,
        readActive: () -> Boolean?,
    ): Pair<Decision, Long> {
        var now = 0L
        var decision: Decision = Wait(0L)
        var polls = 0
        while (decision is Wait) {
            now += decision.delayMs
            decision = confirmation.poll(now, readActive)
            polls++
            assertTrue(polls < 100)
        }
        return decision to now
    }
}
