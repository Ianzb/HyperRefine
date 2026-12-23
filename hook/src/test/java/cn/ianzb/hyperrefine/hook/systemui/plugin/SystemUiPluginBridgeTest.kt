package cn.ianzb.hyperrefine.hook.systemui.plugin

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemUiPluginBridgeTest {

    @Test
    fun gateClaimsOncePerLoaderAndReleasesOnFailure() {
        val gate = PluginDispatchGate()
        val loaderA = Any()
        val loaderB = Any()
        assertTrue(gate.tryClaim("k1", loaderA, true))
        assertFalse(gate.tryClaim("k1", loaderA, true))
        assertTrue(gate.tryClaim("k2", loaderA, true))
        assertTrue(gate.tryClaim("k1", loaderB, true))

        gate.release("k2", loaderA)
        assertTrue(gate.tryClaim("k2", loaderA, true))
        assertFalse(gate.tryClaim("k1", loaderA, true))
    }

    @Test
    fun nonOnceModeAlwaysClaims() {
        val gate = PluginDispatchGate()
        val loader = Any()
        assertTrue(gate.tryClaim("k", loader, false))
        assertTrue(gate.tryClaim("k", loader, false))
    }
}
