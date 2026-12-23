package cn.ianzb.hyperrefine.hook.systemserver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageAndDeviceNamePolicyTest {

    private class FakeContextParam

    @Test
    fun unknownSourcesAllowsOnlyInstallPackagesOp66() {
        assertEquals(66, UnknownSourcesPolicy.OP_REQUEST_INSTALL_PACKAGES)
        assertTrue(UnknownSourcesPolicy.isInstallPackagesOp(66))
        assertFalse(UnknownSourcesPolicy.isInstallPackagesOp(0))
        assertFalse(UnknownSourcesPolicy.isInstallPackagesOp(24))
        assertFalse(UnknownSourcesPolicy.isInstallPackagesOp(65))
        assertFalse(UnknownSourcesPolicy.isInstallPackagesOp(67))
        assertFalse(UnknownSourcesPolicy.isInstallPackagesOp(-1))
    }

    @Test
    fun unknownSourcesModeResolutionOnlyTouchesOp66() {
        assertEquals(0, UnknownSourcesPolicy.resolveCheckMode(originalMode = 1, opCode = 66))
        assertEquals(0, UnknownSourcesPolicy.resolveCheckMode(originalMode = 2, opCode = 66))
        assertEquals(0, UnknownSourcesPolicy.resolveCheckMode(originalMode = 0, opCode = 66))
        assertEquals(1, UnknownSourcesPolicy.resolveCheckMode(originalMode = 1, opCode = 24))
        assertEquals(5, UnknownSourcesPolicy.resolveCheckMode(originalMode = 5, opCode = 100))
    }

    @Test
    fun unknownSourcesCanRequestInstallsRequiresNonBlankPackage() {
        assertTrue(UnknownSourcesPolicy.shouldAllowCanRequestInstalls("com.example.installer"))
        assertFalse(UnknownSourcesPolicy.shouldAllowCanRequestInstalls(null))
        assertFalse(UnknownSourcesPolicy.shouldAllowCanRequestInstalls(""))
        assertFalse(UnknownSourcesPolicy.shouldAllowCanRequestInstalls("   "))
    }

    @Test
    fun deviceNamePolicyFindsStringArgIndexAndSelectsOriginalString() {
        assertEquals(
            2,
            ServerDeviceNamePolicy.stringArgIndex(listOf(FakeContextParam::class.java, Int::class.javaPrimitiveType!!, String::class.java)),
        )
        assertEquals(0, ServerDeviceNamePolicy.stringArgIndex(listOf(String::class.java, Int::class.javaPrimitiveType!!)))
        assertEquals(-1, ServerDeviceNamePolicy.stringArgIndex(listOf(Int::class.javaPrimitiveType!!)))
        assertEquals(-1, ServerDeviceNamePolicy.stringArgIndex(emptyList()))

        assertEquals("MyCustomP2P", ServerDeviceNamePolicy.selectOriginalName("MyCustomP2P", "REDMI Default"))
        assertEquals("REDMI Default", ServerDeviceNamePolicy.selectOriginalName(null, "REDMI Default"))
        assertNull(ServerDeviceNamePolicy.selectOriginalName(null, null))
    }

    @Test
    fun deviceNameWifiServiceClassMatcherNarrowsTriggerClassNames() {
        assertTrue(ServerDeviceNamePolicy.isWifiServiceClassName("com.android.server.wifi.WifiService"))
        assertTrue(ServerDeviceNamePolicy.isWifiServiceClassName("com.android.server.wifi.MiuiWifiService"))
        assertTrue(ServerDeviceNamePolicy.isWifiServiceClassName("com.android.server.wifi.WifiServiceImpl"))
        assertFalse(ServerDeviceNamePolicy.isWifiServiceClassName("com.android.server.am.ActivityManagerService"))
        assertFalse(ServerDeviceNamePolicy.isWifiServiceClassName(null))
    }
}
