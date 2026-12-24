package cn.ianzb.hyperrefine.hook.status

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HookStatusReportPolicyTest {

    @Test
    fun systemServerUsesInitialDelayWhileAppsReportImmediately() {
        assertEquals(5_000L, HookStatusReportPolicy.initialDelayMs("android", "system_server"))
        assertEquals(5_000L, HookStatusReportPolicy.initialDelayMs("system", "system_server"))
        assertEquals(0L, HookStatusReportPolicy.initialDelayMs("com.android.systemui", "com.android.systemui"))
        assertTrue(HookStatusReportPolicy.isSystemServer("android", "system_server"))
        assertFalse(HookStatusReportPolicy.isSystemServer("com.android.systemui", "com.android.systemui"))
        assertFalse(HookStatusReportPolicy.isSystemServer("android", "android.process.media"))
    }

    @Test
    fun readySystemServerSkipsFallbackDelay() {
        assertEquals(0L, HookStatusReportPolicy.initialDelayMs("android", "system_server", ready = true))
    }

    @Test
    fun retriesAreBoundedAndBackOff() {
        val delays = (0 until HookStatusReportPolicy.MAX_RETRIES).mapNotNull {
            HookStatusReportPolicy.retryDelayMs(it)
        }
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L), delays)
        assertNull(HookStatusReportPolicy.retryDelayMs(-1))
        assertNull(HookStatusReportPolicy.retryDelayMs(HookStatusReportPolicy.MAX_RETRIES))
    }

    @Test
    fun systemServerWaitsForBothServices() {
        assertTrue(HookStatusReportPolicy.shouldAttemptSend(false, false, false))
        assertFalse(HookStatusReportPolicy.shouldAttemptSend(true, false, true))
        assertFalse(HookStatusReportPolicy.shouldAttemptSend(true, true, false))
        assertFalse(HookStatusReportPolicy.shouldAttemptSend(true, false, false))
        assertTrue(HookStatusReportPolicy.shouldAttemptSend(true, true, true))
    }
}
