package cn.ianzb.hyperrefine.hook.safemode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeModeStartPolicyTest {

    private val pkg = "com.android.systemui"
    private val identity = SafeModeStartPolicy.PackageIdentity(
        packageVersionCode = 100L,
        packageLastUpdateTime = 1_000L,
        moduleVersionCode = 31L,
    )

    private fun start(
        state: SafeModeStartPolicy.State,
        now: Long,
        token: String? = "t$now",
        process: String = pkg,
        packageName: String = pkg,
        identity: SafeModeStartPolicy.PackageIdentity? = this.identity,
    ) = SafeModeStartPolicy.evaluate(
        packageName = packageName,
        processName = process,
        startToken = token,
        nowMs = now,
        state = state,
        identity = identity,
    )

    @Test
    fun rapidStartsAccumulateUntilThresholdWithoutWeakeningProtection() {
        var state = SafeModeStartPolicy.State()
        val first = start(state, 1_000L)
        assertFalse(first.ignore)
        assertFalse(first.enterSafeMode)
        assertEquals(1, first.nextState.count)
        state = first.nextState

        val second = start(state, 6_000L)
        assertEquals(2, second.nextState.count)
        assertFalse(second.enterSafeMode)
        state = second.nextState

        val third = start(state, 11_000L)
        assertEquals(3, third.nextState.count)
        assertTrue(third.enterSafeMode)
    }

    @Test
    fun startsOutsideSurvivalWindowRestartCountAtOne() {
        var state = start(SafeModeStartPolicy.State(), 1_000L).nextState
        state = start(state, 6_000L).nextState
        assertEquals(2, state.count)

        val later = start(state, 6_000L + SafeModePolicy.SURVIVE_WINDOW_MS + 1L)
        assertEquals(1, later.nextState.count)
        assertFalse(later.enterSafeMode)
    }

    @Test
    fun duplicateStartTokenIsIgnored() {
        val first = start(SafeModeStartPolicy.State(), 1_000L, token = "same")
        val duplicate = start(first.nextState, 1_100L, token = "same")
        assertTrue(duplicate.ignore)
        assertEquals(first.nextState, duplicate.nextState)
        assertFalse(duplicate.enterSafeMode)
    }

    @Test
    fun manualRestartGraceRecordsOneNormalStartAndDoesNotMaskLaterCrashLoop() {
        val stateAfterTwoCrashes = start(
            start(SafeModeStartPolicy.State(), 1_000L).nextState,
            5_000L,
        ).nextState
        assertEquals(2, stateAfterTwoCrashes.count)

        val noted = stateAfterTwoCrashes.copy(userRestartAtMs = 8_000L)
        val afterManualRestart = start(noted, 12_000L, token = "manual")
        assertEquals(1, afterManualRestart.nextState.count)
        assertEquals(0L, afterManualRestart.nextState.userRestartAtMs)
        assertFalse(afterManualRestart.enterSafeMode)

        val crashTwo = start(afterManualRestart.nextState, 13_000L, token = "crash2")
        assertEquals(2, crashTwo.nextState.count)
        assertFalse(crashTwo.enterSafeMode)
        val crashThree = start(crashTwo.nextState, 14_000L, token = "crash3")
        assertEquals(3, crashThree.nextState.count)
        assertTrue(crashThree.enterSafeMode)
    }

    @Test
    fun repeatedManualRestartsStayNormal() {
        var state = SafeModeStartPolicy.State()
        repeat(4) { index ->
            val notedAt = 10_000L + index * 20_000L
            state = state.copy(userRestartAtMs = notedAt)
            val outcome = start(state, notedAt + 2_000L, token = "manual-$index")
            assertEquals(1, outcome.nextState.count)
            assertFalse(outcome.enterSafeMode)
            state = outcome.nextState
        }
    }

    @Test
    fun expiredUserRestartGraceDoesNotApply() {
        val state = SafeModeStartPolicy.State(
            count = 2,
            lastStartAtMs = 1_000L,
            userRestartAtMs = 2_000L,
        )
        val outcome = start(
            state,
            2_000L + SafeModePolicy.USER_RESTART_GRACE_MS + 1L,
            token = "next",
        )
        assertEquals(0L, outcome.nextState.userRestartAtMs)
        assertEquals(1, outcome.nextState.count)
    }

    @Test
    fun packageUpdateResetsCrashCounterAndStoresNewIdentity() {
        val state = start(
            start(SafeModeStartPolicy.State(), 1_000L).nextState,
            5_000L,
        ).nextState
        assertEquals(2, state.count)

        val updatedIdentity = identity.copy(
            packageVersionCode = 101L,
            packageLastUpdateTime = 9_000L,
        )
        val outcome = start(state, 10_000L, token = "updated", identity = updatedIdentity)
        assertTrue(outcome.resetForIdentityChange)
        assertEquals(1, outcome.nextState.count)
        assertEquals(updatedIdentity, outcome.nextState.identity)
        assertFalse(outcome.enterSafeMode)
    }

    @Test
    fun moduleUpdateAndLegacyDataResetCountWithoutWeakeningThreshold() {
        val moduleUpdated = identity.copy(moduleVersionCode = 32L)
        val legacyState = SafeModeStartPolicy.State(
            count = 2,
            lastStartAtMs = 5_000L,
            lastStartToken = "old",
        )
        val outcome = start(legacyState, 6_000L, token = "new", identity = moduleUpdated)
        assertTrue(outcome.resetForIdentityChange)
        assertEquals(1, outcome.nextState.count)
        assertFalse(outcome.enterSafeMode)

        var state = outcome.nextState
        state = start(state, 7_000L, token = "next1", identity = moduleUpdated).nextState
        assertEquals(2, state.count)
        val third = start(state, 8_000L, token = "next2", identity = moduleUpdated)
        assertEquals(3, third.nextState.count)
        assertTrue(third.enterSafeMode)
    }

    @Test
    fun unavailableIdentityPreservesExistingCount() {
        val state = SafeModeStartPolicy.State(
            count = 2,
            lastStartAtMs = 5_000L,
            lastStartToken = "old",
            identity = identity,
        )
        val outcome = start(state, 6_000L, token = "next", identity = null)
        assertFalse(outcome.resetForIdentityChange)
        assertEquals(3, outcome.nextState.count)
        assertTrue(outcome.enterSafeMode)
        assertEquals(identity, outcome.nextState.identity)
    }

    @Test
    fun subprocessesAndNonWhitelistedPackagesAreIgnored() {
        val state = SafeModeStartPolicy.State()
        assertTrue(start(state, 1_000L, process = "$pkg:plugin").ignore)
        assertTrue(start(state, 1_000L, process = "com.miui.securitycenter.power", packageName = "com.miui.securitycenter").ignore)
        assertTrue(start(state, 1_000L, packageName = "com.example.app", process = "com.example.app").ignore)
        assertTrue(start(state, 1_000L, packageName = "android", process = "android.process.media").ignore)
        assertFalse(start(state, 1_000L, packageName = "android", process = "system_server").ignore)
    }
}
