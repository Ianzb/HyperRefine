package cn.ianzb.hyperrefine.hook.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LegendaryMomentDexKitTest {
    @Test
    fun methodIdentityKeepsSameSignatureInDifferentClassesDistinct() {
        val base = CameraGateDexKit.methodIdentity("C1362", "i5", "()Z")
        val impl = CameraGateDexKit.methodIdentity("C1384", "i5", "()Z")
        assertNotEquals(base, impl)
    }

    @Test
    fun methodIdentityDistinguishesOverloadsAndNames() {
        assertNotEquals(
            CameraGateDexKit.methodIdentity("C1362", "i5", "()Z"),
            CameraGateDexKit.methodIdentity("C1362", "i5", "(I)Z"),
        )
        assertNotEquals(
            CameraGateDexKit.methodIdentity("C1362", "i5", "()Z"),
            CameraGateDexKit.methodIdentity("C1362", "i6", "()Z"),
        )
        assertEquals(
            CameraGateDexKit.methodIdentity("C1362", "i5", "()Z"),
            CameraGateDexKit.methodIdentity("C1362", "i5", "()Z"),
        )
    }

    @Test
    fun ensureLegendaryModeAppendsOnlyOnce() {
        val modes = arrayListOf(163, 171)
        assertTrue(ensureLegendaryMode(modes))
        assertEquals(listOf(163, 171, LEGENDARY_MODE_ID), modes)
        assertFalse(ensureLegendaryMode(modes))
        assertEquals(listOf(163, 171, LEGENDARY_MODE_ID), modes)
    }
}
