package cn.ianzb.hyperrefine.hook.market

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketPackageMonitorPolicyTest {

    @Test
    fun packageMonitorHooksOnlyWhenEnabled() {
        assertFalse(MarketPackageMonitorPolicy.shouldInstallHook(false))
        assertTrue(MarketPackageMonitorPolicy.shouldInstallHook(true))
        assertFalse(MarketPackageMonitorPolicy.shouldSuppressInit(false))
        assertTrue(MarketPackageMonitorPolicy.shouldSuppressInit(true))
    }
}
