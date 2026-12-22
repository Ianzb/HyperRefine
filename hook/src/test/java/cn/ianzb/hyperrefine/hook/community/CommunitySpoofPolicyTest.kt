package cn.ianzb.hyperrefine.hook.community

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommunitySpoofPolicyTest {

    @Test
    fun keysUseExpectedPrefixAndValues() {
        assertEquals("com.xiaomi.vipaccount", CommunityKeys.TARGET_PACKAGE)
        assertEquals("b3_community_spoof_model", CommunityKeys.SPOOF_MODEL)
        assertEquals("b3_community_spoof_device", CommunityKeys.SPOOF_DEVICE)
        assertEquals("b3_community_spoof_manufacturer", CommunityKeys.SPOOF_MANUFACTURER)
        assertTrue(
            listOf(
                CommunityKeys.SPOOF_MODEL,
                CommunityKeys.SPOOF_DEVICE,
                CommunityKeys.SPOOF_MANUFACTURER,
            ).all { it.startsWith("b3_community_") }
        )
    }

    @Test
    fun sanitizeTrimsAndRejectsBlankAndControlChars() {
        assertNull(CommunitySpoofPolicy.sanitize(null))
        assertNull(CommunitySpoofPolicy.sanitize(""))
        assertNull(CommunitySpoofPolicy.sanitize("   "))
        assertNull(CommunitySpoofPolicy.sanitize("Xiaomi\n14"))
        assertNull(CommunitySpoofPolicy.sanitize("Xiaomi\u000014"))
        assertNull(CommunitySpoofPolicy.sanitize("Xiaomi\u007F14"))
        assertEquals("Xiaomi 14 Pro", CommunitySpoofPolicy.sanitize("  Xiaomi 14 Pro  "))
        assertEquals("houji", CommunitySpoofPolicy.sanitize(" houji "))
    }

    @Test
    fun hasAnyOverrideRequiresAtLeastOneUsableValue() {
        assertFalse(CommunitySpoofPolicy.hasAnyOverride(null, null, null))
        assertFalse(CommunitySpoofPolicy.hasAnyOverride("", "  ", "\t"))
        assertTrue(CommunitySpoofPolicy.hasAnyOverride(" 14 ", "", ""))
        assertTrue(CommunitySpoofPolicy.hasAnyOverride("", "houji", ""))
        assertTrue(CommunitySpoofPolicy.hasAnyOverride("", "", "Xiaomi"))
    }

    @Test
    fun overridePropertyMapsOnlyKnownKeysAndSkipsBlankValues() {
        assertNull(CommunitySpoofPolicy.overrideProperty("ro.product.brand", "14", "houji", "Xiaomi"))
        assertNull(CommunitySpoofPolicy.overrideProperty(null, "14", "houji", "Xiaomi"))

        assertEquals(
            "14",
            CommunitySpoofPolicy.overrideProperty(
                CommunitySpoofPolicy.PROP_MODEL,
                " 14 ",
                "houji",
                "Xiaomi",
            ),
        )
        assertEquals(
            "houji",
            CommunitySpoofPolicy.overrideProperty(
                CommunitySpoofPolicy.PROP_MOD_DEVICE,
                "14",
                " houji ",
                "Xiaomi",
            ),
        )
        assertEquals(
            "houji",
            CommunitySpoofPolicy.overrideProperty(
                CommunitySpoofPolicy.PROP_DEVICE,
                "14",
                "houji",
                "Xiaomi",
            ),
        )
        assertEquals(
            "Xiaomi",
            CommunitySpoofPolicy.overrideProperty(
                CommunitySpoofPolicy.PROP_MANUFACTURER,
                "14",
                "houji",
                " Xiaomi ",
            ),
        )

        assertNull(
            CommunitySpoofPolicy.overrideProperty(
                CommunitySpoofPolicy.PROP_MODEL,
                "  ",
                "houji",
                "Xiaomi",
            )
        )
        assertNull(
            CommunitySpoofPolicy.overrideProperty(
                CommunitySpoofPolicy.PROP_MOD_DEVICE,
                "14",
                "\t",
                "Xiaomi",
            )
        )
        assertNull(
            CommunitySpoofPolicy.overrideProperty(
                CommunitySpoofPolicy.PROP_MANUFACTURER,
                "14",
                "houji",
                "",
            )
        )
    }

    @Test
    fun applyRequestFieldsReplacesOnlyExistingStringEntries() {
        val params = mutableMapOf<String, Any?>(
            CommunitySpoofPolicy.FIELD_MODEL to "old-model",
            CommunitySpoofPolicy.FIELD_DEVICE to "old-device",
            "product" to "product",
            "count" to 1,
        )
        CommunitySpoofPolicy.applyRequestFields(params, " new-model ", " new-device ")
        assertEquals("new-model", params[CommunitySpoofPolicy.FIELD_MODEL])
        assertEquals("new-device", params[CommunitySpoofPolicy.FIELD_DEVICE])
        assertEquals("product", params["product"])
        assertEquals(1, params["count"])

        val missing = mutableMapOf<String, Any?>("product" to "product")
        CommunitySpoofPolicy.applyRequestFields(missing, "new-model", "new-device")
        assertFalse(missing.containsKey(CommunitySpoofPolicy.FIELD_MODEL))
        assertFalse(missing.containsKey(CommunitySpoofPolicy.FIELD_DEVICE))
        assertEquals("product", missing["product"])

        val nonString = mutableMapOf<String, Any?>(
            CommunitySpoofPolicy.FIELD_MODEL to 123,
            CommunitySpoofPolicy.FIELD_DEVICE to null,
        )
        CommunitySpoofPolicy.applyRequestFields(nonString, "new-model", "new-device")
        assertEquals(123, nonString[CommunitySpoofPolicy.FIELD_MODEL])
        assertNull(nonString[CommunitySpoofPolicy.FIELD_DEVICE])

        val partial = mutableMapOf<String, Any?>(
            CommunitySpoofPolicy.FIELD_MODEL to "old-model",
            CommunitySpoofPolicy.FIELD_DEVICE to "old-device",
        )
        CommunitySpoofPolicy.applyRequestFields(partial, "  ", "new-device")
        assertEquals("old-model", partial[CommunitySpoofPolicy.FIELD_MODEL])
        assertEquals("new-device", partial[CommunitySpoofPolicy.FIELD_DEVICE])
    }
}
