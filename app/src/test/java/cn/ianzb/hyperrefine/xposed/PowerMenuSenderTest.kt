package cn.ianzb.hyperrefine.xposed

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerMenuSenderTest {
    private val systemUi = "com.android.systemui"
    private val packages = listOf(systemUi, "example.other")

    @Test fun requiresActualSenderEvenForSharedUid() {
        assertTrue(trustedPowerMenuSender(true, 12345, systemUi, packages))
        assertFalse(trustedPowerMenuSender(true, 12345, "example.other", packages))
        assertFalse(trustedPowerMenuSender(false, 12345, systemUi, packages))
    }

    @Test fun rejectsMissingOrInconsistentIdentity() {
        assertFalse(trustedPowerMenuSender(true, -1, systemUi, packages))
        assertFalse(trustedPowerMenuSender(true, 12345, null, packages))
        assertFalse(trustedPowerMenuSender(true, 12345, systemUi, null))
        assertFalse(trustedPowerMenuSender(true, 12345, systemUi, listOf("example.other")))
    }
}
