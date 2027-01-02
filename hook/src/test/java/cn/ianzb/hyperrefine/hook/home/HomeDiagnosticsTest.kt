package cn.ianzb.hyperrefine.hook.home

import org.junit.Assert.assertEquals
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
            features = List(6) {
                HomeFeatureDiagnostic("n".repeat(400), "k".repeat(400), true, 1, "APPLIED".repeat(300))
            },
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

    @Test
    fun formatsFourteenHomeFeaturesWithinRaisedBound() {
        val features = listOf(
            HomeFeatureDiagnostic("world_circulate", HomeKeys.HIDE_RECENTS_WORLD_CIRCULATE, false, 5, "DISABLED"),
            HomeFeatureDiagnostic("drawer_titles", HomeKeys.SHOW_DRAWER_TITLES_IN_NO_WORD, false, 5, "DISABLED"),
            HomeFeatureDiagnostic("hide_report", HomeKeys.HIDE_REPORT_TEXT, false, 5, "DISABLED"),
            HomeFeatureDiagnostic("share_app", HomeKeys.LONG_PRESS_SHARE_APP, true, 1, "APPLIED"),
            HomeFeatureDiagnostic("hide_app_details", HomeKeys.SHORTCUT_HIDE_APP_DETAILS, true, 1, "APPLIED"),
            HomeFeatureDiagnostic("hide_uninstall", HomeKeys.SHORTCUT_HIDE_UNINSTALL, true, 1, "APPLIED"),
            HomeFeatureDiagnostic("hide_small_window", HomeKeys.SHORTCUT_HIDE_SMALL_WINDOW, true, 1, "APPLIED"),
            HomeFeatureDiagnostic("hide_split_screen", HomeKeys.SHORTCUT_HIDE_SPLIT_SCREEN, true, 1, "APPLIED"),
            HomeFeatureDiagnostic("hide_icon_size", HomeKeys.SHORTCUT_HIDE_ICON_SIZE, true, 1, "APPLIED"),
            HomeFeatureDiagnostic("hide_edit", HomeKeys.SHORTCUT_HIDE_EDIT, true, 1, "APPLIED"),
            HomeFeatureDiagnostic("hide_delete", HomeKeys.SHORTCUT_HIDE_DELETE, true, 1, "APPLIED"),
            HomeFeatureDiagnostic("shortcut_glass", HomeKeys.SHORTCUT_MENU_SOFT_GLASS, true, 2, "WAITING_LIBAPP"),
            HomeFeatureDiagnostic("dock_fixed_apps", HomeKeys.TABLET_DOCK_UNLOCK_APPS, true, 3, "UNSUPPORTED_HOME_BUILD"),
            HomeFeatureDiagnostic("dock_recent_apps", HomeKeys.TABLET_DOCK_UNLOCK_RECENTS, true, 4, "PATCH_FAILED"),
        )
        val line = HomeDiagnosticFormatter.format(
            version = "8.01.03.1383 (801031383)",
            pid = 4321,
            nativeLoaded = true,
            module = "base.apk:12345:1700000000000",
            features = features,
        )
        assertEquals(14, features.size)
        assertTrue(line.length <= HomeDiagnosticFormatter.MAX_LENGTH)
        assertFalse(line.endsWith("..."))
        for (feature in features) {
            assertTrue(
                line,
                line.contains("feature=${feature.name} key=${feature.key}"),
            )
        }
        assertTrue(HomeDiagnosticFormatter.MAX_LENGTH >= 2400)
    }
}
