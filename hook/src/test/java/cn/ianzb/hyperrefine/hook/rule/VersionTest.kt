package cn.ianzb.hyperrefine.hook.rule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionTest {

    @Test
    fun caseInsensitiveTextTokensCompareEqualAndShareHashCode() {
        val upper = Version.of("OS4.0.0.33.XPMCNXM")
        val lower = Version.of("os4.0.0.33.xpmcnxm")

        assertEquals(0, upper.compareTo(lower))
        assertEquals(upper, lower)
        assertEquals(upper.hashCode(), lower.hashCode())
    }

    @Test
    fun comparesNumericSegmentsNumericallyAndIgnoresSeparators() {
        assertTrue(Version.of("8.01.02.7722") == Version.of("8.1.2.7722"))
        assertTrue(Version.of("1.10") > Version.of("1.9"))
        assertTrue(Version.of("35") < Version.of("36"))
        assertTrue(Version.of("OS4.0") > Version.of("OS3.9"))
    }

    @Test
    fun emptyAndNullInputsAreSafe() {
        assertEquals(Version.of(null), Version.of(""))
        assertTrue(Version.of("") < Version.of("1"))
    }
}
