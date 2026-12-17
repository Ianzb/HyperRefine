package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import org.junit.Assert.assertEquals
import org.junit.Test

class CapsuleHookContractTest {

    @Test fun hookBindingUsesMasterSwitchKey() {
        val hook = CapsuleBarHook()
        assertEquals(CapsuleBarKeys.ENABLED, hook.key)
        assertEquals(listOf(CapsuleBarKeys.ENABLED), hook.keys)
    }
}
