package cn.ianzb.hyperrefine.hook.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeDiagnosticsTest {

    @Test
    fun formatsAllFeaturePrefsAndNativeStatuses() {
        val line = HomeDiagnosticFormatter.format(
            version = "8.01.03.1383 (801031383)",
            pid = 4321,
            nativeLoaded = true,
            module = "base.apk:12345:1700000000000",
            features = listOf(
                HomeFeatureDiagnostic("world_circulate", HomeKeys.HIDE_RECENTS_WORLD_CIRCULATE, true, 1, "APPLIED"),
                HomeFeatureDiagnostic("drawer_titles", HomeKeys.SHOW_DRAWER_TITLES_IN_NO_WORD, true, 4, "PATCH_FAILED"),
                HomeFeatureDiagnostic("hide_report", HomeKeys.HIDE_REPORT_TEXT, false, -1, "BRIDGE_UNAVAILABLE"),
            ),
        )

        assertTrue(line.contains("version=8.01.03.1383 (801031383) pid=4321 native_loaded=1 module=base.apk:12345:1700000000000"))
        assertTrue(line.contains("feature=world_circulate key=home_hide_recents_world_circulate pref=1 status=1(APPLIED)"))
        assertTrue(line.contains("feature=drawer_titles key=home_show_drawer_titles_in_no_word pref=1 status=4(PATCH_FAILED)"))
        assertTrue(line.contains("feature=hide_report key=home_title_hide_report_text pref=0 status=-1(BRIDGE_UNAVAILABLE)"))
    }

    @Test
    fun sanitizesControlCharactersAndBoundsOutput() {
        val line = HomeDiagnosticFormatter.format(
            version = "v1\nfeature=fake",
            pid = 7,
            nativeLoaded = false,
            module = "a\tb",
            features = listOf(
                HomeFeatureDiagnostic("x\r\ny", "k", false, 5, "DISABLED\nforged"),
            ),
        )

        assertFalse(line.contains("\n"))
        assertFalse(line.contains("\r"))
        assertFalse(line.contains("\t"))
        assertTrue(line.contains("version=v1 feature=fake"))
        assertTrue(line.contains("module=a b"))
        assertTrue(line.contains("feature=x y key=k pref=0 status=5(DISABLED forged)"))
        assertTrue(line.contains("native_loaded=0"))

        val huge = HomeDiagnosticFormatter.format(
            version = "v".repeat(400),
            pid = 1,
            nativeLoaded = false,
            module = "m".repeat(400),
            features = listOf(
                HomeFeatureDiagnostic("n".repeat(400), "k".repeat(400), true, 1, "APPLIED".repeat(50)),
            ),
        )
        assertTrue(huge.length <= HomeDiagnosticFormatter.MAX_LENGTH)
        assertTrue(huge.endsWith("..."))
    }

    @Test
    fun emptyFeatureListKeepsHeaderOnly() {
        val line = HomeDiagnosticFormatter.format(
            version = "1.0 (1)",
            pid = 1,
            nativeLoaded = false,
            module = "unknown",
            features = emptyList(),
        )
        assertTrue(line.endsWith("module=unknown"))
    }
}
