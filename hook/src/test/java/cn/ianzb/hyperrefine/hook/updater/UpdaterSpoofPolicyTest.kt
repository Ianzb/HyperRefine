package cn.ianzb.hyperrefine.hook.updater

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterSpoofPolicyTest {

    @Test
    fun keysUseExpectedPrefixAndDefaults() {
        assertEquals("com.android.updater", UpdaterKeys.TARGET_PACKAGE)
        val keys = listOf(
            UpdaterKeys.REMOVE_AUTO_UPDATE_DIALOG,
            UpdaterKeys.DISABLE_OTA_VALIDATION,
            UpdaterKeys.BIG_VERSION,
            UpdaterKeys.XMS_VERSION,
            UpdaterKeys.MIUI_VERSION,
            UpdaterKeys.ANDROID_VERSION,
            UpdaterKeys.DEVICE,
        )
        assertTrue(keys.all { it.startsWith("b3_updater_") })
        assertEquals(keys.size, keys.toSet().size)
        assertEquals("b3_updater_big_version", UpdaterKeys.BIG_VERSION)
        assertEquals("b3_updater_xms_version", UpdaterKeys.XMS_VERSION)
        assertEquals("b3_updater_miui_version", UpdaterKeys.MIUI_VERSION)
        assertEquals("b3_updater_android_version", UpdaterKeys.ANDROID_VERSION)
        assertEquals("b3_updater_device", UpdaterKeys.DEVICE)
    }

    @Test
    fun sanitizeTreatsBlankAsUnset() {
        assertNull(UpdaterSpoofPolicy.sanitize(null))
        assertNull(UpdaterSpoofPolicy.sanitize(""))
        assertNull(UpdaterSpoofPolicy.sanitize("   "))
        assertEquals("OS4.0.1", UpdaterSpoofPolicy.sanitize("  OS4.0.1  "))
    }

    @Test
    fun parseAndActiveKeysOnlyIncludeNonBlankFields() {
        val empty = UpdaterSpoofPolicy.parse(null, "", "  ", null, " ")
        assertEquals(UpdaterSpoofValues(), empty)
        assertEquals(emptyList<String>(), UpdaterSpoofPolicy.activeKeys(null, "", "  ", null, " "))

        val values = UpdaterSpoofPolicy.parse(" V150 ", " 16 ", " 2.0.100.0 ", "15", " device1 ")
        assertEquals(
            UpdaterSpoofValues(
                bigVersion = "V150",
                xmsVersion = "16",
                miuiVersion = "2.0.100.0",
                androidVersion = "15",
                device = "device1",
            ),
            values,
        )
        assertEquals(
            listOf(
                UpdaterKeys.BIG_VERSION,
                UpdaterKeys.XMS_VERSION,
                UpdaterKeys.MIUI_VERSION,
                UpdaterKeys.ANDROID_VERSION,
                UpdaterKeys.DEVICE,
            ),
            UpdaterSpoofPolicy.activeKeys("V150", "16", "2.0.100.0", "15", "device1"),
        )
        assertEquals(
            listOf(UpdaterKeys.MIUI_VERSION, UpdaterKeys.DEVICE),
            UpdaterSpoofPolicy.activeKeys(" ", "", "2.0.100.0", null, "device1"),
        )
    }

    @Test
    fun osCodeRequiresThreeVersionSegments() {
        assertNull(UpdaterSpoofPolicy.osCodeFromVersion(null))
        assertNull(UpdaterSpoofPolicy.osCodeFromVersion("  "))
        assertNull(UpdaterSpoofPolicy.osCodeFromVersion("2.0"))
        assertNull(UpdaterSpoofPolicy.osCodeFromVersion("2..3"))
        assertEquals("2.0.100", UpdaterSpoofPolicy.osCodeFromVersion(" 2.0.100.5 "))
    }

    @Test
    fun propertyOverrideMapsKnownPropertiesOnly() {
        val values = UpdaterSpoofValues(
            bigVersion = "V150",
            xmsVersion = "16",
            miuiVersion = "2.0.100.0",
            androidVersion = "15",
            device = "mod_device",
        )
        assertEquals("V150", UpdaterSpoofPolicy.propertyOverride(UpdaterSpoofPolicy.PROP_BIG_VERSION, values))
        assertEquals("16", UpdaterSpoofPolicy.propertyOverride(UpdaterSpoofPolicy.PROP_XMS_VERSION, values))
        assertEquals("16", UpdaterSpoofPolicy.propertyOverride(UpdaterSpoofPolicy.PROP_XMS_INCREMENTAL, values))
        assertEquals(
            "2.0.100.0",
            UpdaterSpoofPolicy.propertyOverride(UpdaterSpoofPolicy.PROP_MIUI_VERSION, values),
        )
        assertEquals(
            "2.0.100.0",
            UpdaterSpoofPolicy.propertyOverride(UpdaterSpoofPolicy.PROP_BUILD_INCREMENTAL, values),
        )
        assertEquals(
            "2.0.100",
            UpdaterSpoofPolicy.propertyOverride(UpdaterSpoofPolicy.PROP_OS_VERSION_NAME, values),
        )
        assertEquals("mod_device", UpdaterSpoofPolicy.propertyOverride(UpdaterSpoofPolicy.PROP_DEVICE, values))
        assertNull(UpdaterSpoofPolicy.propertyOverride("ro.build.version.release", values))
        assertNull(UpdaterSpoofPolicy.propertyOverride(null, values))

        val empty = UpdaterSpoofValues()
        assertNull(UpdaterSpoofPolicy.propertyOverride(UpdaterSpoofPolicy.PROP_BIG_VERSION, empty))
        assertNull(UpdaterSpoofPolicy.propertyOverride(UpdaterSpoofPolicy.PROP_XMS_VERSION, empty))
        assertNull(UpdaterSpoofPolicy.propertyOverride(UpdaterSpoofPolicy.PROP_MIUI_VERSION, empty))
        assertNull(UpdaterSpoofPolicy.propertyOverride(UpdaterSpoofPolicy.PROP_OS_VERSION_NAME, empty))
        assertNull(UpdaterSpoofPolicy.propertyOverride(UpdaterSpoofPolicy.PROP_DEVICE, empty))
    }
}
