package cn.ianzb.hyperrefine.hook.safemode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeModePolicyTest {

    @Test
    fun securityCenterColdStartCountsOnlyTheMainProcess() {
        val pkg = "com.miui.securitycenter"
        val processes = listOf("$pkg:ui", "$pkg.remote", "$pkg.power", "$pkg.cache", pkg)
        assertEquals(1, processes.count { SafeModePolicy.shouldCountStart(pkg, it) })
        assertFalse(SafeModePolicy.shouldCountStart("android", "android.process.media"))
        assertFalse(SafeModePolicy.shouldCountStart(pkg, ""))
    }

    @Test
    fun whitelistCoversFrameworkSystemUiHomePhoneAndSecurityCenter() {
        for (pkg in listOf(
            "system",
            "android",
            "com.android.systemui",
            "com.miui.home",
            "com.android.phone",
            "com.miui.securitycenter",
        )) {
            assertTrue("$pkg should be protected by safe mode", SafeModePolicy.isWhitelisted(pkg))
        }
        assertFalse(SafeModePolicy.isWhitelisted("com.example.app"))
    }

    @Test
    fun frameworkAliasesShareOneCanonicalKeyAndSubprocessesAreIgnored() {
        assertEquals("system", SafeModePolicy.canonical("android"))
        assertEquals("system", SafeModePolicy.canonical("system"))
        assertTrue(SafeModePolicy.shouldCountStart("android", "system_server"))
        assertTrue(SafeModePolicy.shouldCountStart("system", "system_server"))
        assertTrue(SafeModePolicy.shouldCountStart("com.miui.securitycenter", "com.miui.securitycenter"))
        assertFalse(
            SafeModePolicy.shouldCountStart(
                "com.android.systemui",
                "com.android.systemui:plugin",
            ),
        )
        assertFalse(SafeModePolicy.shouldCountStart("com.android.phone", "com.android.phone:remote"))
        assertFalse(SafeModePolicy.shouldCountStart("com.example.app", "com.example.app"))
        assertEquals(3, SafeModePolicy.thresholdFor("system"))
        assertEquals(3, SafeModePolicy.thresholdFor("com.android.phone"))
    }
}
