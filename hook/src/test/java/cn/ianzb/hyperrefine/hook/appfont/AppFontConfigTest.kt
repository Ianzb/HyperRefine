package cn.ianzb.hyperrefine.hook.appfont

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppFontConfigTest {

    @Test fun encodeAndParseRoundTripPreservesEntries() {
        val encoded = AppFontConfig.encode(
            listOf(
                AppFontEntry("com.example.one", 1.25f, 600),
                AppFontEntry("com.example.two", 0.8f, 300),
            )
        )
        val parsed = AppFontConfig.parse(encoded)
        assertEquals(2, parsed.size)
        assertEquals(AppFontEntry("com.example.one", 1.25f, 600), parsed["com.example.one"])
        assertEquals(AppFontEntry("com.example.two", 0.8f, 300), parsed["com.example.two"])
    }

    @Test fun parseIgnoresInvalidLinesAndClampsValues() {
        val parsed = AppFontConfig.parse(
            """
            bad line
            com.example.ok|3.5|1200
            com.example.low|0.1|50
            com.example.badscale|abc|500
            com.example.badweight|1.2|heavy
            a|b|c|d
            |1.0|400
            com.example.other|1.1|500
            """.trimIndent()
        )
        assertEquals(3, parsed.size)
        assertEquals(AppFontEntry("com.example.ok", 2.0f, 900), parsed["com.example.ok"])
        assertEquals(AppFontEntry("com.example.low", 0.5f, 100), parsed["com.example.low"])
        assertEquals(AppFontEntry("com.example.other", 1.1f, 500), parsed["com.example.other"])
        assertNull(parsed["com.example.badscale"])
        assertNull(parsed["com.example.badweight"])
    }

    @Test fun entryForReturnsOnlyExactPackage() {
        val raw = "com.example.one|1.2|500\ncom.example.two|1.0|400"
        assertEquals(AppFontEntry("com.example.one", 1.2f, 500), AppFontConfig.entryFor(raw, "com.example.one"))
        assertTrue(AppFontConfig.isDefault(AppFontConfig.entryFor(raw, "com.example.two")!!))
        assertNull(AppFontConfig.entryFor(raw, "com.example.one.extra"))
        assertNull(AppFontConfig.entryFor(raw, ""))
    }

    @Test fun defaultDetectionAndSanitize() {
        assertTrue(AppFontConfig.isDefault(AppFontEntry("com.example", 1.0f, 400)))
        assertFalse(AppFontConfig.isDefault(AppFontEntry("com.example", 1.1f, 400)))
        assertFalse(AppFontConfig.isDefault(AppFontEntry("com.example", 1.0f, 500)))
        assertEquals(AppFontEntry("com.example", 2.0f, 900), AppFontConfig.sanitize(AppFontEntry("com.example", 9f, 2000)))
        assertEquals(
            AppFontEntry("com.example", 1.0f, 400),
            AppFontConfig.sanitize(AppFontEntry("com.example", Float.NaN, 400)),
        )
    }

    @Test fun encodeDeduplicatesAndSkipsInvalidPackageNames() {
        val encoded = AppFontConfig.encode(
            listOf(
                AppFontEntry("com.example.dup", 1.1f, 500),
                AppFontEntry("com.example.dup", 1.3f, 700),
                AppFontEntry("bad pkg|name", 1.2f, 600),
                AppFontEntry("", 1.2f, 600),
            )
        )
        assertEquals("com.example.dup|1.30|700", encoded)
    }
}
