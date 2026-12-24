package cn.ianzb.hyperrefine.hook.systemserver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CorePatchPolicyTest {

    @Test
    fun minSchemeOverrideFollowsMasterAndLoadTimeDisableIntegrity() {
        assertFalse(CorePatchPolicy.shouldInstallMinSchemeOverride(true, disableIntegrityAtLoad = false))
        assertTrue(CorePatchPolicy.shouldInstallMinSchemeOverride(true, disableIntegrityAtLoad = true))
        assertFalse(CorePatchPolicy.shouldInstallMinSchemeOverride(false, disableIntegrityAtLoad = true))
    }

    @Test
    fun frameworkMinSchemeResolutionPrioritizesAuthCreakOverIntegrityFallback() {
        assertEquals(1, CorePatchPolicy.resolveFrameworkMinScheme(disableIntegrityForced = true, authCreakNow = false))
        assertEquals(0, CorePatchPolicy.resolveFrameworkMinScheme(disableIntegrityForced = true, authCreakNow = true))
        assertEquals(0, CorePatchPolicy.resolveFrameworkMinScheme(disableIntegrityForced = false, authCreakNow = true))
        assertNull(CorePatchPolicy.resolveFrameworkMinScheme(disableIntegrityForced = false, authCreakNow = false))
    }

    @Test
    fun combinedSubSwitchSemanticsMatchReferenceHelpers() {
        assertTrue(CorePatchPolicy.isUsePreSignatureEnabled(digestCreak = true, usePreSignature = true))
        assertFalse(CorePatchPolicy.isUsePreSignatureEnabled(digestCreak = false, usePreSignature = true))
        assertFalse(CorePatchPolicy.isUsePreSignatureEnabled(digestCreak = true, usePreSignature = false))

        assertTrue(CorePatchPolicy.isSharedUserEnabled(digestCreak = true, sharedUser = true))
        assertFalse(CorePatchPolicy.isSharedUserEnabled(digestCreak = false, sharedUser = true))
        assertFalse(CorePatchPolicy.isSharedUserEnabled(digestCreak = true, sharedUser = false))
    }

    @Test
    fun checkCapabilitySkipsPermissionAndAuthorizationCapabilities() {
        assertTrue(CorePatchPolicy.shouldBypassCapability(digestCreakEnabled = true, capability = 0))
        assertTrue(CorePatchPolicy.shouldBypassCapability(digestCreakEnabled = true, capability = 2))
        assertFalse(CorePatchPolicy.shouldBypassCapability(digestCreakEnabled = true, capability = 4))
        assertFalse(CorePatchPolicy.shouldBypassCapability(digestCreakEnabled = true, capability = 16))
        assertFalse(CorePatchPolicy.shouldBypassCapability(digestCreakEnabled = true, capability = null))
        assertFalse(CorePatchPolicy.shouldBypassCapability(digestCreakEnabled = false, capability = 0))
    }

    @Test
    fun hiddenApiWhitelistAndStackPredicatesAreScoped() {
        val flagSystem = 1
        val flagUpdated = 1 shl 7
        assertTrue(CorePatchPolicy.shouldBypassHiddenApis(true, flagSystem, flagSystem, flagUpdated))
        assertTrue(CorePatchPolicy.shouldBypassHiddenApis(true, flagUpdated, flagSystem, flagUpdated))
        assertFalse(CorePatchPolicy.shouldBypassHiddenApis(true, 0, flagSystem, flagUpdated))
        assertFalse(CorePatchPolicy.shouldBypassHiddenApis(false, flagSystem, flagSystem, flagUpdated))

        assertTrue(CorePatchPolicy.isPreparePackageFrame("preparePackage"))
        assertTrue(CorePatchPolicy.isPreparePackageFrame("preparePackageLI"))
        assertTrue(CorePatchPolicy.isPreparePackageFrame("reconcileInstallPackages"))
        assertTrue(CorePatchPolicy.isPreparePackageFrame("installPackageLI"))
        assertFalse(CorePatchPolicy.isPreparePackageFrame("preparePackageExtra"))

        assertTrue(CorePatchPolicy.isVerifySignaturesFrame("verifySignatures"))
        assertFalse(CorePatchPolicy.isVerifySignaturesFrame("verifySignaturesV2"))
    }

    @Test
    fun upgradeKeySetBypassOnlyAppliesDuringInstallWhenDigestCreakEnabled() {
        assertTrue(CorePatchPolicy.shouldBypassUpgradeKeySetCheck(digestCreakEnabled = true, inPreparePackage = true))
        assertFalse(CorePatchPolicy.shouldBypassUpgradeKeySetCheck(digestCreakEnabled = false, inPreparePackage = true))
        assertFalse(CorePatchPolicy.shouldBypassUpgradeKeySetCheck(digestCreakEnabled = true, inPreparePackage = false))
    }

    @Test
    fun minSdkVersionClampOnlyWhenCodenameAbsentAndHigherThanPlatform() {
        assertTrue(CorePatchPolicy.shouldClampMinSdkVersion(36, null, 35))
        assertFalse(CorePatchPolicy.shouldClampMinSdkVersion(35, null, 35))
        assertFalse(CorePatchPolicy.shouldClampMinSdkVersion(34, null, 35))
        assertFalse(CorePatchPolicy.shouldClampMinSdkVersion(36, "Baklava", 35))
    }

    @Test
    fun permissionSignatureMatchRequiresSamePackageName() {
        assertTrue(CorePatchPolicy.shouldOverridePermissionSignatureMatch(true, currentResult = false, "com.example.a", "com.example.a"))
        assertFalse(CorePatchPolicy.shouldOverridePermissionSignatureMatch(true, currentResult = true, "com.example.a", "com.example.a"))
        assertFalse(CorePatchPolicy.shouldOverridePermissionSignatureMatch(true, currentResult = false, "com.example.a", "com.example.b"))
        assertFalse(CorePatchPolicy.shouldOverridePermissionSignatureMatch(false, currentResult = false, "com.example.a", "com.example.a"))
        assertFalse(CorePatchPolicy.shouldOverridePermissionSignatureMatch(true, currentResult = false, null, "com.example.a"))
    }

    @Test
    fun fingerprintAndVerificationTargetsMatchSdkGates() {
        assertFalse(CorePatchPolicy.shouldKeepFingerprint(35, enabled = true))
        assertTrue(CorePatchPolicy.shouldKeepFingerprint(36, enabled = true))
        assertFalse(CorePatchPolicy.shouldKeepFingerprint(36, enabled = false))

        assertEquals("com.android.server.pm.VerifyingSession", CorePatchPolicy.verificationClassName(36))
        assertEquals("com.android.server.pm.VerifyingSession", CorePatchPolicy.verificationClassName(34))
        assertEquals("com.android.server.pm.VerificationParams", CorePatchPolicy.verificationClassName(33))
        assertEquals("com.android.server.pm.PackageManagerService", CorePatchPolicy.verificationClassName(31))
    }

    @Test
    fun downgradeSignatureMatchingAcceptsKnownOverloadsOnly() {
        assertTrue(
            CorePatchPolicy.downgradeSignatureMatches(
                listOf("com.android.server.pm.PackageSetting", "android.content.pm.PackageInfoLite"),
            ),
        )
        assertTrue(
            CorePatchPolicy.downgradeSignatureMatches(
                listOf("com.android.server.pm.pkg.AndroidPackage", "android.content.pm.PackageInfoLite"),
            ),
        )
        assertTrue(
            CorePatchPolicy.downgradeSignatureMatches(
                listOf("com.android.server.pm.parsing.pkg.AndroidPackage", "android.content.pm.PackageInfoLite"),
            ),
        )
        assertFalse(CorePatchPolicy.downgradeSignatureMatches(listOf("java.lang.String")))
        assertFalse(
            CorePatchPolicy.downgradeSignatureMatches(
                listOf("java.lang.String", "android.content.pm.PackageInfoLite"),
            ),
        )
        assertFalse(
            CorePatchPolicy.downgradeSignatureMatches(
                listOf("com.android.server.pm.PackageSetting", "java.lang.String"),
            ),
        )
    }

    @Test
    fun noSignatureSchemeErrorCodeConstantMatchesPackageParser() {
        assertTrue(CorePatchPolicy.isNoSignatureSchemeError(-103))
        assertFalse(CorePatchPolicy.isNoSignatureSchemeError(-102))
        assertFalse(CorePatchPolicy.isNoSignatureSchemeError(null))
    }

    private interface FakeParseResult

    private class FakeParseResultImpl : FakeParseResult

    @Test
    fun resultValueGuardRejectsNullForPrimitivesAndMismatchedObjects() {
        assertTrue(CorePatchPolicy.isResultValueCompatible(Void.TYPE, null))
        assertTrue(CorePatchPolicy.isResultValueCompatible(Void.TYPE, "ignored"))
        assertTrue(CorePatchPolicy.isResultValueCompatible(java.lang.Integer.TYPE, 1))
        assertFalse(CorePatchPolicy.isResultValueCompatible(java.lang.Integer.TYPE, null))
        assertFalse(CorePatchPolicy.isResultValueCompatible(java.lang.Integer.TYPE, 1L))
        assertFalse(CorePatchPolicy.isResultValueCompatible(java.lang.Boolean.TYPE, 1))

        assertTrue(CorePatchPolicy.isResultValueCompatible(FakeParseResult::class.java, FakeParseResultImpl()))
        assertTrue(CorePatchPolicy.isResultValueCompatible(FakeParseResult::class.java, null))
        assertFalse(CorePatchPolicy.isResultValueCompatible(FakeParseResult::class.java, Any()))
        assertFalse(CorePatchPolicy.isResultValueCompatible(FakeParseResult::class.java, "not a parse result"))

        assertTrue(CorePatchPolicy.isResultValueCompatible(Array<Any>::class.java, arrayOf("a")))
        assertFalse(CorePatchPolicy.isResultValueCompatible(Array<String>::class.java, arrayOf(1)))
    }
}
