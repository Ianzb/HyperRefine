package cn.ianzb.hyperrefine.prefs

import cn.ianzb.hyperrefine.hook.appfont.AppFontKeys
import cn.ianzb.hyperrefine.hook.device.DeviceType
import cn.ianzb.hyperrefine.hook.misound.AppVolumeKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigBackupValidatorTest {

    private fun spec(
        key: String,
        type: OptionType,
        entryValues: List<String> = emptyList(),
        min: Float = 0f,
        max: Float = 100f,
        validator: ((String) -> Boolean)? = null,
    ) = OptionSpec(
        key = key,
        type = type,
        titleRes = 0,
        entryValues = entryValues,
        sliderMin = min,
        sliderMax = max,
        textValidator = validator,
    )

    private val specs = mapOf(
        "switch_key" to spec("switch_key", OptionType.SWITCH),
        "slider_key" to spec("slider_key", OptionType.SLIDER, min = 0f, max = 100f),
        "choice_key" to spec("choice_key", OptionType.DROPDOWN, entryValues = listOf("a", "b")),
        "text_key" to spec("text_key", OptionType.TEXT, validator = { it.length <= 10 }),
        "packages_key" to spec("packages_key", OptionType.PACKAGE_LIST),
        AppVolumeKeys.SIDE_LONGPRESS to spec(
            AppVolumeKeys.SIDE_LONGPRESS,
            OptionType.DROPDOWN,
            entryValues = listOf(
                AppVolumeKeys.SIDE_MODE_OFF,
                AppVolumeKeys.SIDE_MODE_HIDE,
                AppVolumeKeys.SIDE_MODE_LONG_PRESS,
            ),
        ),
        StatusBarIconKeys.speedStyle(StatusBarIconRegistry.NETWORK_SPEED) to spec(
            StatusBarIconKeys.speedStyle(StatusBarIconRegistry.NETWORK_SPEED),
            OptionType.DROPDOWN,
            entryValues = listOf("system", "arrow"),
        ),
        "cc_volume_font_weight" to spec(
            "cc_volume_font_weight",
            OptionType.SLIDER,
            min = 100f,
            max = 900f,
        ),
        "arrow_flag" to spec("arrow_flag", OptionType.ARROW),
        "arrow_color" to OptionSpec(
            key = "arrow_color",
            type = OptionType.ARROW,
            titleRes = 0,
            defaultString = "#4ADE80",
        ),
        "speed_interval" to spec("speed_interval", OptionType.SLIDER, min = 1f, max = 10f),
    )

    private fun versioned(
        appSettings: Map<String, Any?> = mapOf("themeMode" to "Dark"),
        features: Map<String, Any?> = emptyMap(),
        safePackages: List<Any?> = emptyList(),
        version: Any? = 1,
    ) = ConfigBackupValidator.RawBackup(
        hasVersion = true,
        version = version,
        appSettings = appSettings,
        features = features,
        safeModePackages = safePackages,
    )

    @Test
    fun normalBackupIsValidatedAndNormalized() {
        val result = ConfigBackupValidator.validate(
            ConfigBackupValidator.RawBackup(
                hasVersion = true,
                version = 1,
                appSettings = mapOf(
                    "themeMode" to "MonetDark",
                    "monetColor" to 0xFF123456.toInt(),
                    "bottomBarStyle" to 2,
                    "railStyle" to 1,
                    "isBlurEnabled" to false,
                    "checkUpdateOnLaunch" to false,
                    "language" to "zh-CN",
                    "hideLauncherIcon" to true,
                    "hideUninstalledFeatures" to true,
                ),
                features = mapOf(
                    "switch_key" to true,
                    "slider_key" to 42,
                    "choice_key" to "b",
                    "text_key" to "hello",
                    "packages_key" to listOf("com.example.one", "com.example.two"),
                    "legacy_scalar" to "kept",
                    "legacy_number" to 7,
                    "legacy_flag" to false,
                    "legacy_list" to listOf("x", "x", "y"),
                ),
                safeModePackages = listOf("com.android.systemui", "android", "com.android.systemui"),
            ),
            specs,
        )
        assertTrue(result.versioned)
        val settings = result.appSettings!!
        assertEquals("MonetDark", settings.themeMode)
        assertEquals(0xFF123456.toInt(), settings.monetColor)
        assertEquals(2, settings.bottomBarStyle)
        assertEquals(1, settings.railStyle)
        assertEquals(false, settings.isBlurEnabled)
        assertEquals("zh-CN", settings.language)

        assertEquals(true, result.features["switch_key"])
        assertEquals(42f, result.features["slider_key"])
        assertEquals("b", result.features["choice_key"])
        assertEquals("hello", result.features["text_key"])
        assertEquals("com.example.one\ncom.example.two", result.features["packages_key"])
        assertEquals("kept", result.features["legacy_scalar"])
        assertEquals(7, result.features["legacy_number"])
        assertEquals(false, result.features["legacy_flag"])
        assertEquals(setOf("x", "y"), result.features["legacy_list"])

        assertEquals(setOf("com.android.systemui", "system"), result.safeModePackages)
    }

    @Test
    fun arrowTextAndLegacyNumericSliderValuesAreAccepted() {
        val result = ConfigBackupValidator.validate(
            versioned(
                features = mapOf(
                    "arrow_flag" to true,
                    "arrow_color" to "#4ade80",
                    "speed_interval" to "1",
                ),
            ),
            specs,
        )
        assertEquals(true, result.features["arrow_flag"])
        assertEquals("#4ADE80", result.features["arrow_color"])
        assertEquals(1f, result.features["speed_interval"])

        val invalid = listOf(
            mapOf("arrow_flag" to "#4ADE80"),
            mapOf("arrow_color" to true),
            mapOf("arrow_color" to "#12345"),
            mapOf("arrow_color" to "red"),
            mapOf("arrow_color" to 42),
            mapOf("speed_interval" to "abc"),
            mapOf("speed_interval" to "11"),
            mapOf("speed_interval" to "NaN"),
        )
        invalid.forEach { features ->
            try {
                ConfigBackupValidator.validate(versioned(features = features), specs)
                throw AssertionError("expected rejection for $features")
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    @Test
    fun historicalBackupsRemainCompatible() {
        val result = ConfigBackupValidator.validate(
            ConfigBackupValidator.RawBackup(
                hasVersion = false,
                version = null,
                appSettings = null,
                features = mapOf(
                    AppVolumeKeys.SIDE_LONGPRESS to true,
                    StatusBarIconKeys.speedStyle(StatusBarIconRegistry.NETWORK_SPEED) to "inline",
                    "cc_volume_font_weight" to "bold",
                    "old_removed_switch" to true,
                    "old_package_array" to listOf("com.example.app"),
                    "explicit_null" to null,
                ),
                safeModePackages = null,
            ),
            specs,
        )
        assertEquals(false, result.versioned)
        assertNull(result.appSettings)
        assertNull(result.safeModePackages)
        assertEquals(AppVolumeKeys.SIDE_MODE_LONG_PRESS, result.features[AppVolumeKeys.SIDE_LONGPRESS])
        assertEquals(
            "system",
            result.features[StatusBarIconKeys.speedStyle(StatusBarIconRegistry.NETWORK_SPEED)],
        )
        assertEquals(700f, result.features["cc_volume_font_weight"])
        assertEquals(true, result.features["old_removed_switch"])
        assertEquals(setOf("com.example.app"), result.features["old_package_array"])
        assertTrue(result.features.containsKey("explicit_null"))
        assertNull(result.features["explicit_null"])
    }

    @Test
    fun legacyAppSettingsFieldsAreSupported() {
        val result = ConfigBackupValidator.validate(
            versioned(
                appSettings = mapOf(
                    "isFloatingNavbar" to true,
                    "isLiquidGlass" to true,
                ),
            ),
            specs,
        )
        val settings = result.appSettings!!
        assertEquals(2, settings.bottomBarStyle)
        assertEquals(2, settings.railStyle)
        assertEquals("System", settings.themeMode)
        assertEquals(true, settings.isBlurEnabled)
        assertEquals("", settings.language)
    }

    @Test
    fun packageListsKeepComponentOrderAndDeduplicateAcrossItems() {
        val raw = listOf("com.one/.Main，com.two", "com.two;com.three")
        val result = ConfigBackupValidator.validate(versioned(features = mapOf("packages_key" to raw)), specs)
        assertEquals("com.one/.Main\ncom.two\ncom.three", result.features["packages_key"])
    }

    @Test
    fun invalidValuesRejectWholeBackup() {
        val badFeatures = listOf<Map<String, Any?>>(
            mapOf("switch_key" to "true"),
            mapOf("slider_key" to 101),
            mapOf("slider_key" to -1),
            mapOf("slider_key" to "not-a-number"),
            mapOf("choice_key" to "z"),
            mapOf("text_key" to "this text is too long"),
            mapOf("packages_key" to "com.example.app;rm -rf /"),
            mapOf("packages_key" to listOf("ok.package", 3)),
            mapOf("packages_key" to "a.".repeat(20_000) + "b"),
            mapOf("packages_key" to "com.one/.Main/other"),
            mapOf("packages_key" to (0..ConfigBackupValidator.MAX_LIST_ITEMS).joinToString(",") { "com.app$it" }),
            mapOf("runtime_tile" to "ignored-no-more"),
            mapOf("prefs_key_switch_key" to true),
            mapOf("bad key" to true),
            mapOf("nested" to mapOf("x" to 1)),
            mapOf("huge" to "x".repeat(ConfigBackupValidator.MAX_STRING_LENGTH + 1)),
            mapOf("nan_like" to Double.NaN),
        )
        badFeatures.forEach { features ->
            try {
                ConfigBackupValidator.validate(versioned(features = features), specs)
                throw AssertionError("expected rejection for $features")
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    @Test
    fun invalidSchemaAndAppSettingsAreRejected() {
        val badBackups = listOf(
            versioned(version = 2),
            versioned(version = "1"),
            versioned(version = 1.0),
            versioned(appSettings = mapOf("themeMode" to "Neon")),
            versioned(appSettings = mapOf("themeMode" to 1)),
            versioned(appSettings = mapOf("monetColor" to "red")),
            versioned(appSettings = mapOf("monetColor" to 1.5)),
            versioned(appSettings = mapOf("bottomBarStyle" to 3)),
            versioned(appSettings = mapOf("railStyle" to 9)),
            versioned(appSettings = mapOf("isBlurEnabled" to "yes")),
            versioned(appSettings = mapOf("language" to "fr")),
            versioned(appSettings = mapOf("isFloatingNavbar" to 1)),
            versioned(safePackages = listOf("not a package")),
            versioned(safePackages = listOf(1)),
            versioned(safePackages = List(ConfigBackupValidator.MAX_SAFE_MODE_PACKAGES + 1) { "com.example.app" }),
            ConfigBackupValidator.RawBackup(
                hasVersion = true,
                version = 1,
                appSettings = null,
                features = emptyMap(),
                safeModePackages = emptyList(),
            ),
            ConfigBackupValidator.RawBackup(
                hasVersion = true,
                version = 1,
                appSettings = emptyMap(),
                features = null,
                safeModePackages = emptyList(),
            ),
        )
        badBackups.forEach { raw ->
            try {
                ConfigBackupValidator.validate(raw, specs)
                throw AssertionError("expected rejection for $raw")
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    @Test
    fun recoveryPathAcceptsValidBackupAfterRejectedOneWithoutMutation() {
        val badFeatures = mapOf<String, Any?>("switch_key" to "broken")
        val plain = LinkedHashMap(badFeatures)
        try {
            ConfigBackupValidator.validate(versioned(features = plain), specs)
            throw AssertionError("expected rejection")
        } catch (_: IllegalArgumentException) {
        }
        assertEquals(plain, badFeatures)

        val recovered = ConfigBackupValidator.validate(
            versioned(
                features = mapOf(
                    "switch_key" to false,
                    DeviceContextKey to DeviceType.PAD.key,
                    AppFontKeys.CONFIGS to "com.example.app|1.25|700\ninvalid line\n",
                ),
                safePackages = listOf("com.android.systemui"),
            ),
            specs,
        )
        assertEquals(false, recovered.features["switch_key"])
        assertEquals(DeviceType.PAD.key, recovered.features[DeviceContextKey])
        assertEquals("com.example.app|1.25|700", recovered.features[AppFontKeys.CONFIGS])
        assertEquals(setOf("com.android.systemui"), recovered.safeModePackages)
    }

    @Test
    fun nestingDepthGuardRejectsDeepJsonAndIgnoresStringBraces() {
        assertFalse(ConfigBackupValidator.exceedsNestingDepth("""{"a":["x","[{}]","b":true}"""))
        assertFalse(ConfigBackupValidator.exceedsNestingDepth("[".repeat(16) + "]".repeat(16)))
        assertTrue(ConfigBackupValidator.exceedsNestingDepth("[".repeat(17) + "]".repeat(17)))
        assertTrue(ConfigBackupValidator.exceedsNestingDepth("""{"a":${"[".repeat(17)}1${"]".repeat(17)}}"""))
    }

    private companion object {
        const val DeviceContextKey = "device_type"
    }
}
