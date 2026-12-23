package cn.ianzb.hyperrefine.hook.systemserver

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DisplayAndProtectedPolicyTest {

    @Test
    fun darkModeThirdPartyAppCheckHonorsSystemFlagAndUidBoundary() {
        assertTrue(DarkModePolicy.shouldAllowThirdPartyApp(flags = 0, uid = 10000))
        assertTrue(DarkModePolicy.shouldAllowThirdPartyApp(flags = 2, uid = 10500))
        assertFalse(DarkModePolicy.shouldAllowThirdPartyApp(flags = 0, uid = 9999))
        assertFalse(DarkModePolicy.shouldAllowThirdPartyApp(flags = 0, uid = 1000))
        assertFalse(DarkModePolicy.shouldAllowThirdPartyApp(flags = 1, uid = 10100))
        assertFalse(DarkModePolicy.shouldAllowThirdPartyApp(flags = 3, uid = 10100))
    }

    @Test
    fun darkModeListCandidateFiltersVendorPrefixesAndBlank() {
        assertTrue(DarkModePolicy.isThirdPartyListCandidate("com.example.thirdapp"))
        assertFalse(DarkModePolicy.isThirdPartyListCandidate("com.miui.home"))
        assertFalse(DarkModePolicy.isThirdPartyListCandidate("com.xiaomi.market"))
        assertFalse(DarkModePolicy.isThirdPartyListCandidate("com.mi.health"))
        assertFalse(DarkModePolicy.isThirdPartyListCandidate("com.google.android.gms"))
        assertFalse(DarkModePolicy.isThirdPartyListCandidate(""))
        assertFalse(DarkModePolicy.isThirdPartyListCandidate(null))
    }

    @Test
    fun protectedDisableBothOffNeverBypasses() {
        val disableStack = listOf("com.android.server.pm.ProtectedPackages.isPackageStateProtected", "com.android.server.pm.PackageManagerService.setEnabledSettings")
        assertFalse(ProtectedPolicy.shouldBypassProtectedCheck(disableStack, narrowEnabled = false, wideEnabled = false))
        assertFalse(ProtectedPolicy.shouldBypassProtectedCheck(emptyList(), narrowEnabled = false, wideEnabled = false))
    }

    @Test
    fun protectedDisableNarrowOnlyHitsSettingsDisableStack() {
        val direct = listOf("com.android.server.pm.PackageManagerService.setEnabledSettings")
        val nestBridge = listOf("com.android.server.pm.PackageManagerService.-\$\$Nest\$msetEnabledSettings")
        val apiImpl = listOf("com.android.server.pm.PackageManagerService\$IPackageManagerImpl.setApplicationEnabledSetting")
        val queryStack = listOf("com.android.server.pm.PackageManagerInternalBase.isPackageStateProtected", "com.android.server.pm.PackageManagerService\$IPackageManagerImpl.isPackageStateProtected")

        assertTrue(ProtectedPolicy.shouldBypassProtectedCheck(direct, narrowEnabled = true, wideEnabled = false))
        assertTrue(ProtectedPolicy.shouldBypassProtectedCheck(nestBridge, narrowEnabled = true, wideEnabled = false))
        assertTrue(ProtectedPolicy.shouldBypassProtectedCheck(apiImpl, narrowEnabled = true, wideEnabled = false))
        assertFalse(ProtectedPolicy.shouldBypassProtectedCheck(queryStack, narrowEnabled = true, wideEnabled = false))
        assertFalse(ProtectedPolicy.shouldBypassProtectedCheck(emptyList(), narrowEnabled = true, wideEnabled = false))
    }

    @Test
    fun protectedDisableWideCoversQueryStackButExcludesSuspendAndInstall() {
        val queryStack = listOf("com.android.server.pm.PackageManagerInternalBase.isPackageStateProtected")
        val suspendStack = listOf(
            "com.android.server.pm.ProtectedPackages.isPackageStateProtected",
            "com.android.server.pm.SuspendPackageHelper.canSuspendPackageForUser",
        )
        val installStack = listOf(
            "com.android.server.pm.ProtectedPackages.isPackageStateProtected",
            "com.android.server.pm.InstallPackageHelper.installExistingPackageAsUser",
        )

        assertTrue(ProtectedPolicy.shouldBypassProtectedCheck(queryStack, narrowEnabled = false, wideEnabled = true))
        assertTrue(ProtectedPolicy.shouldBypassProtectedCheck(queryStack, narrowEnabled = true, wideEnabled = true))
        assertFalse(ProtectedPolicy.shouldBypassProtectedCheck(suspendStack, narrowEnabled = false, wideEnabled = true))
        assertFalse(ProtectedPolicy.shouldBypassProtectedCheck(suspendStack, narrowEnabled = true, wideEnabled = true))
        assertFalse(ProtectedPolicy.shouldBypassProtectedCheck(installStack, narrowEnabled = true, wideEnabled = true))
    }

    @Test
    fun protectedStackMatchingIgnoresFramesBeyondLimit() {
        val deepFrames = List(120) { "java.lang.Thread.run" } + "com.android.server.pm.SuspendPackageHelper.canSuspendPackageForUser"
        assertFalse(ProtectedPolicy.isProtectedSuspendOrInstallStack(deepFrames))
        val shallow = listOf("com.android.server.pm.SuspendPackageHelper.canSuspendPackageForUser")
        assertTrue(ProtectedPolicy.isProtectedSuspendOrInstallStack(shallow))
        assertFalse(ProtectedPolicy.isProtectedSuspendOrInstallStack(emptyList()))
    }
}
