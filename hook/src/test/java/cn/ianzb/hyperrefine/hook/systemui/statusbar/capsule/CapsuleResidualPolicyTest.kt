package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapsuleResidualPolicyTest {

    @Test fun clipScopeTouchesNativelyClippedContainer() {
        assertFalse(CapsuleResidualPolicy.needsClipDisable(false, false))
        assertTrue(CapsuleResidualPolicy.needsClipDisable(true, false))
        assertTrue(CapsuleResidualPolicy.needsClipDisable(false, true))
        assertTrue(CapsuleResidualPolicy.needsClipDisable(true, true))
    }
}
