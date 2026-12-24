package cn.ianzb.hyperrefine.xposed

import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HookStatusTrustPolicyTest {

    private fun spec(key: String, targets: List<String>, type: OptionType = OptionType.SWITCH) =
        OptionSpec(key = key, type = type, titleRes = 0, targetPackages = targets)

    private val specs = mapOf(
        "sysui_key" to spec("sysui_key", listOf("com.android.systemui")),
        "settings_key" to spec("settings_key", listOf("com.android.settings")),
        "system_key" to spec("system_key", listOf("system")),
        "shared_key" to spec("shared_key", listOf("com.android.systemui", "com.android.settings")),
        "untargeted_key" to spec("untargeted_key", emptyList()),
    )

    @Test
    fun senderIdentityRequiresVerifiedUidAndOwnedPackage() {
        assertEquals(
            "com.android.systemui",
            HookStatusTrustPolicy.verifiedSource(
                senderUid = 1000,
                senderPackages = listOf("com.android.systemui"),
                declaredSource = "com.android.systemui",
            ),
        )
        assertEquals(
            "android",
            HookStatusTrustPolicy.verifiedSource(
                senderUid = 1000,
                senderPackages = listOf("android", "com.android.providers.settings"),
                declaredSource = "android",
            ),
        )
        assertEquals(
            "com.example.shared",
            HookStatusTrustPolicy.verifiedSource(
                senderUid = 10123,
                senderPackages = listOf("  com.example.shared ", "com.example.other"),
                declaredSource = " com.example.shared ",
            ),
        )
    }

    @Test
    fun senderIdentityFailsClosedWhenIdentityUnavailableOrMismatched() {
        assertNull(
            HookStatusTrustPolicy.verifiedSource(
                senderUid = -1,
                senderPackages = listOf("com.android.systemui"),
                declaredSource = "com.android.systemui",
            ),
        )
        assertNull(
            HookStatusTrustPolicy.verifiedSource(
                senderUid = 10123,
                senderPackages = null,
                declaredSource = "com.android.systemui",
            ),
        )
        assertNull(
            HookStatusTrustPolicy.verifiedSource(
                senderUid = 10123,
                senderPackages = emptyList(),
                declaredSource = "com.android.systemui",
            ),
        )
        assertNull(
            HookStatusTrustPolicy.verifiedSource(
                senderUid = 10123,
                senderPackages = listOf("com.example.other"),
                declaredSource = "com.android.systemui",
            ),
        )
        assertNull(
            HookStatusTrustPolicy.verifiedSource(
                senderUid = 10123,
                senderPackages = listOf("com.example.app"),
                declaredSource = null,
            ),
        )
        assertNull(
            HookStatusTrustPolicy.verifiedSource(
                senderUid = 10123,
                senderPackages = listOf("com.example.app"),
                declaredSource = "com.example.app;reboot",
            ),
        )
    }

    @Test
    fun reportedKeysAreBoundToSourceTargets() {
        assertEquals(
            listOf("sysui_key", "shared_key"),
            HookStatusTrustPolicy.filterAllowedKeys(
                listOf("sysui_key", "shared_key", "settings_key", "system_key", "unknown_key", "sysui_key"),
                specs,
                "com.android.systemui",
            ),
        )
        assertEquals(
            listOf("system_key"),
            HookStatusTrustPolicy.filterAllowedKeys(
                listOf("system_key", "sysui_key"),
                specs,
                "android",
            ),
        )
        assertEquals(
            listOf("untargeted_key"),
            HookStatusTrustPolicy.filterAllowedKeys(
                listOf("untargeted_key"),
                specs,
                "com.android.systemui",
            ),
        )
        assertEquals(
            emptyList<String>(),
            HookStatusTrustPolicy.filterAllowedKeys(
                listOf("sysui_key"),
                specs,
                "com.example.untrusted",
            ),
        )
        assertTrue(
            HookStatusTrustPolicy.filterAllowedKeys(
                listOf("sysui_key"),
                specs,
                "com.example.untrusted",
            ).isEmpty()
        )
        assertTrue(
            HookStatusTrustPolicy.filterAllowedKeys(
                List(HookStatusTrustPolicy.MAX_REPORTED_KEYS + 1) { "sysui_key" },
                specs,
                "com.android.systemui",
            ).isEmpty()
        )
    }

    @Test
    fun processAndStartTokenInputsAreBounded() {
        assertTrue(HookStatusTrustPolicy.isValidProcessName("system_server"))
        assertTrue(HookStatusTrustPolicy.isValidProcessName("com.android.systemui"))
        assertTrue(HookStatusTrustPolicy.isValidProcessName("com.miui.securitycenter:ui"))
        assertFalse(HookStatusTrustPolicy.isValidProcessName(""))
        assertFalse(HookStatusTrustPolicy.isValidProcessName("com.example.app;reboot"))
        assertFalse(HookStatusTrustPolicy.isValidProcessName("x".repeat(300)))
        assertTrue(HookStatusTrustPolicy.isValidStartToken(null))
        assertTrue(HookStatusTrustPolicy.isValidStartToken("6f0c1ab2-3c4d-4e5f-8a9b-0123456789ab"))
        assertFalse(HookStatusTrustPolicy.isValidStartToken(""))
        assertFalse(HookStatusTrustPolicy.isValidStartToken("token with spaces"))
        assertFalse(HookStatusTrustPolicy.isValidStartToken("x".repeat(200)))
    }
}
