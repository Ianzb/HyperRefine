package cn.ianzb.hyperrefine.hook.securitycenter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppMenuAndScorePolicyTest {

    @Test
    fun coreProtectedPackagesContainRequiredEntries() {
        val required = listOf(
            "android",
            "com.android.systemui",
            "com.miui.home",
            "com.android.settings",
            "com.miui.securitycenter",
            "com.miui.packageinstaller",
            "com.android.providers.settings",
            "com.android.phone",
            "com.android.incallui",
            "com.miui.telecom",
            "com.android.permissioncontroller",
            "cn.ianzb.hyperrefine",
            "com.lbe.security.miui",
        )
        for (pkg in required) {
            assertTrue("Missing protected package: $pkg", pkg in AppDisablePolicy.DEFAULT_CORE_PROTECTED_PACKAGES)
            assertTrue(AppDisablePolicy.isProtectedCorePackage(pkg))
        }
    }

    @Test
    fun protectedCorePackageRespectsBlankCustomSetAndNormalPackages() {
        assertTrue(AppDisablePolicy.isProtectedCorePackage(null))
        assertTrue(AppDisablePolicy.isProtectedCorePackage(""))
        assertTrue(AppDisablePolicy.isProtectedCorePackage("   "))
        assertTrue(AppDisablePolicy.isProtectedCorePackage("  com.android.systemui  "))
        assertFalse(AppDisablePolicy.isProtectedCorePackage("com.example.normalapp"))

        val custom = setOf("com.example.onlythis")
        assertTrue(AppDisablePolicy.isProtectedCorePackage("com.example.onlythis", custom))
        assertFalse(AppDisablePolicy.isProtectedCorePackage("android", custom))
    }

    @Test
    fun ownedMenuItemMatchesOnlyOwnExpectedIdAndRecordedIds() {
        val ownedIds = setOf(0x481101)
        assertTrue(AppMenuPolicy.isOwnedMenuItem(0x481101, ownedIds, 0x481101))
        assertFalse(AppMenuPolicy.isOwnedMenuItem(0x481102, ownedIds, 0x481101))
        assertFalse(AppMenuPolicy.isOwnedMenuItem(0x481101, emptySet(), 0x481101))
        for (hostId in listOf(0, 2, 6, 666)) {
            assertFalse(AppMenuPolicy.isOwnedMenuItem(hostId, ownedIds + hostId, 0x481101))
        }
        assertNotEquals(0x481101, 0x481102)
    }

    @Test
    fun menuTitleAndPackageFallbackAreClean() {
        assertEquals("停用应用", AppDisablePolicy.menuTitle(true))
        assertEquals("启用应用", AppDisablePolicy.menuTitle(false))

        assertEquals(
            "com.test.app",
            AppMenuPolicy.firstValidPackageName(listOf(null, "", "   ", "  com.test.app ", "com.other")),
        )
        assertNull(AppMenuPolicy.firstValidPackageName(emptyList()))
        assertNull(AppMenuPolicy.firstValidPackageName(listOf(null, "", "  ")))
    }

    @Test
    fun scoreLockOnlyAllowsSAndJForHundred() {
        assertEquals(100, ScoreLockPolicy.returnValueForMethod("s"))
        assertEquals(100, ScoreLockPolicy.returnValueForMethod("j"))
        for (forbidden in listOf("q", "f", "l", "r", "w", "y", "z", "C", "onClick", "addRiskApp")) {
            assertNull("Must not override $forbidden", ScoreLockPolicy.returnValueForMethod(forbidden))
        }
    }

    @Test
    fun scoreLockSignatureFilterRejectsWrongTypeParamAbstractOrName() {
        assertTrue(ScoreLockPolicy.isEligibleScoreMethod("s", isIntReturn = true, paramCount = 0, isAbstract = false))
        assertTrue(ScoreLockPolicy.isEligibleScoreMethod("j", isIntReturn = true, paramCount = 0, isAbstract = false))
        assertFalse(ScoreLockPolicy.isEligibleScoreMethod("s", isIntReturn = false, paramCount = 0, isAbstract = false))
        assertFalse(ScoreLockPolicy.isEligibleScoreMethod("s", isIntReturn = true, paramCount = 1, isAbstract = false))
        assertFalse(ScoreLockPolicy.isEligibleScoreMethod("s", isIntReturn = true, paramCount = 0, isAbstract = true))
        assertFalse(ScoreLockPolicy.isEligibleScoreMethod("r", isIntReturn = true, paramCount = 0, isAbstract = false))
    }

    @Test
    fun signaturePolicyZeroParamAndSingleStringChecks() {
        val boolPrim = Boolean::class.javaPrimitiveType!!
        assertTrue(SignaturePolicy.isZeroParamBoolean(boolPrim, 0, isAbstract = false))
        assertFalse(SignaturePolicy.isZeroParamBoolean(boolPrim, 1, isAbstract = false))
        assertFalse(SignaturePolicy.isZeroParamBoolean(String::class.java, 0, isAbstract = false))
        assertFalse(SignaturePolicy.isZeroParamBoolean(boolPrim, 0, isAbstract = true))

        assertTrue(SignaturePolicy.isSingleStringParamBoolean(boolPrim, listOf(String::class.java), isAbstract = false))
        assertFalse(SignaturePolicy.isSingleStringParamBoolean(boolPrim, emptyList(), isAbstract = false))
        assertFalse(SignaturePolicy.isSingleStringParamBoolean(boolPrim, listOf(Int::class.java), isAbstract = false))
        assertFalse(SignaturePolicy.isSingleStringParamBoolean(boolPrim, listOf(String::class.java), isAbstract = true))
    }
}
