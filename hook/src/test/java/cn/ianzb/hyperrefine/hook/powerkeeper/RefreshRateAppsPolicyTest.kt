package cn.ianzb.hyperrefine.hook.powerkeeper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RefreshRateAppsPolicyTest {

    @Test
    fun parsePackagesSupportsSeparatorsAndDeduplicates() {
        val raw = """
            com.example.app
            com.example.other,com.example.third，com.example.fourth;
            com.example.fifth；com.example.sixth	com.example.seventh
            com.example.app
            com.example.other
        """.trimIndent()

        assertEquals(
            setOf(
                "com.example.app",
                "com.example.other",
                "com.example.third",
                "com.example.fourth",
                "com.example.fifth",
                "com.example.sixth",
                "com.example.seventh",
            ),
            RefreshRateAppsPolicy.parsePackages(raw),
        )
    }

    @Test
    fun parsePackagesHandlesEmptyAndBlankInput() {
        assertEquals(emptySet<String>(), RefreshRateAppsPolicy.parsePackages(null))
        assertEquals(emptySet<String>(), RefreshRateAppsPolicy.parsePackages(""))
        assertEquals(emptySet<String>(), RefreshRateAppsPolicy.parsePackages("  \n\t ,，;； "))
    }

    @Test
    fun parsePackagesSkipsInvalidTokens() {
        val raw = listOf(
            "com.example.valid",
            "nodot",
            ".leading.dot",
            "trailing.dot.",
            "double..dot",
            "bad-hyphen.app",
            "com.example.valid",
            "com.example.longer_than_limit",
        ).joinToString("\n")
        val longPackage = "com." + "a".repeat(260)
        val result = RefreshRateAppsPolicy.parsePackages("$raw\n$longPackage")

        assertEquals(setOf("com.example.valid", "com.example.longer_than_limit"), result)
    }

    @Test
    fun resolveTargetFpsRaisesToCap() {
        assertEquals(120, RefreshRateAppsPolicy.resolveTargetFps(60, 120, 120))
        assertEquals(90, RefreshRateAppsPolicy.resolveTargetFps(60, 120, 90))
        assertEquals(120, RefreshRateAppsPolicy.resolveTargetFps(90, 240, 120))
    }

    @Test
    fun resolveTargetFpsReturnsNullWhenNoRaiseNeeded() {
        assertNull(RefreshRateAppsPolicy.resolveTargetFps(120, 120, 120))
        assertNull(RefreshRateAppsPolicy.resolveTargetFps(90, 120, 60))
        assertNull(RefreshRateAppsPolicy.resolveTargetFps(60, 120, 60))
    }

    @Test
    fun resolveTargetFpsRejectsInvalidValues() {
        assertNull(RefreshRateAppsPolicy.resolveTargetFps(0, 120, 120))
        assertNull(RefreshRateAppsPolicy.resolveTargetFps(-60, 120, 120))
        assertNull(RefreshRateAppsPolicy.resolveTargetFps(60, 10, 120))
        assertNull(RefreshRateAppsPolicy.resolveTargetFps(60, 500, 120))
        assertNull(RefreshRateAppsPolicy.resolveTargetFps(60, 120, 10))
        assertNull(RefreshRateAppsPolicy.resolveTargetFps(60, 120, 500))
    }
}
