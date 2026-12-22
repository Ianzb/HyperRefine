package cn.ianzb.hyperrefine.hook.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketDeviceSpoofPolicyTest {

    @Test
    fun keysUseExpectedPrefixAndBindings() {
        assertEquals("com.xiaomi.market", MarketKeys.TARGET_PACKAGE)
        assertEquals("b3_market_spoof_device", MarketKeys.SPOOF_DEVICE)
        assertEquals("b3_market_spoof_model", MarketKeys.SPOOF_MODEL)
        assertEquals("b3_market_spoof_manufacturer", MarketKeys.SPOOF_MANUFACTURER)

        val keys = listOf(
            MarketKeys.DISABLE_ADS,
            MarketKeys.DISABLE_PACKAGE_MONITOR,
            MarketKeys.DISABLE_PUSH_DIALOG,
            MarketKeys.FORCE_SECURITY_EXCELLENT,
            MarketKeys.SPOOF_DEVICE,
            MarketKeys.SPOOF_MODEL,
            MarketKeys.SPOOF_MANUFACTURER,
        )
        assertTrue(keys.all { it.startsWith("b3_market_") })
        assertEquals(keys.size, keys.toSet().size)

        assertEquals(
            listOf(
                MarketDeviceSpoofPolicy.FieldBinding("DEVICE", MarketKeys.SPOOF_DEVICE),
                MarketDeviceSpoofPolicy.FieldBinding("MODEL", MarketKeys.SPOOF_MODEL),
                MarketDeviceSpoofPolicy.FieldBinding("MANUFACTURER", MarketKeys.SPOOF_MANUFACTURER),
            ),
            MarketDeviceSpoofPolicy.FIELDS,
        )
        assertEquals(MarketDeviceSpoofPolicy.FIELDS[0], MarketDeviceSpoofPolicy.bindingFor("DEVICE"))
        assertEquals(MarketDeviceSpoofPolicy.FIELDS[1], MarketDeviceSpoofPolicy.bindingFor("MODEL"))
        assertEquals(MarketDeviceSpoofPolicy.FIELDS[2], MarketDeviceSpoofPolicy.bindingFor("MANUFACTURER"))
        assertNull(MarketDeviceSpoofPolicy.bindingFor("BRAND"))
    }

    @Test
    fun sanitizeTreatsBlankAsUnset() {
        assertNull(MarketDeviceSpoofPolicy.sanitize(null))
        assertNull(MarketDeviceSpoofPolicy.sanitize(""))
        assertNull(MarketDeviceSpoofPolicy.sanitize("  "))
        assertEquals("Xiaomi", MarketDeviceSpoofPolicy.sanitize(" Xiaomi "))
    }

    @Test
    fun activeKeysIncludeOnlyNonBlankPrefs() {
        assertEquals(emptyList<String>(), MarketDeviceSpoofPolicy.activeKeys(emptyMap()))
        assertEquals(
            emptyList<String>(),
            MarketDeviceSpoofPolicy.activeKeys(
                mapOf(
                    MarketKeys.SPOOF_DEVICE to "",
                    MarketKeys.SPOOF_MODEL to "  ",
                    MarketKeys.SPOOF_MANUFACTURER to null,
                ),
            ),
        )
        assertEquals(
            listOf(MarketKeys.SPOOF_DEVICE, MarketKeys.SPOOF_MANUFACTURER),
            MarketDeviceSpoofPolicy.activeKeys(
                mapOf(
                    MarketKeys.SPOOF_DEVICE to " device1 ",
                    MarketKeys.SPOOF_MODEL to " ",
                    MarketKeys.SPOOF_MANUFACTURER to "Xiaomi",
                ),
            ),
        )
        assertEquals(
            listOf(MarketKeys.SPOOF_MODEL),
            MarketDeviceSpoofPolicy.activeKeys(mapOf(MarketKeys.SPOOF_MODEL to "14")),
        )
    }

    @Test
    fun plannedOverridesTrimValuesAndSkipBlanks() {
        assertEquals(emptyMap<String, String>(), MarketDeviceSpoofPolicy.plannedOverrides(emptyMap()))
        assertEquals(
            mapOf("DEVICE" to "device1", "MANUFACTURER" to "Xiaomi"),
            MarketDeviceSpoofPolicy.plannedOverrides(
                mapOf(
                    "DEVICE" to "  device1 ",
                    "MODEL" to "   ",
                    "MANUFACTURER" to "Xiaomi",
                ),
            ),
        )
        assertEquals(
            mapOf("MODEL" to "14"),
            MarketDeviceSpoofPolicy.plannedOverrides(mapOf("MODEL" to " 14 ", "UNKNOWN" to "ignored")),
        )
    }
}
