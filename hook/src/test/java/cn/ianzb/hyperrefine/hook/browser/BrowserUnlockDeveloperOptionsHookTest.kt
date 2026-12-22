package cn.ianzb.hyperrefine.hook.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class BrowserUnlockDeveloperOptionsHookTest {

    @Test
    fun keyAndTargetPackageMatchApprovedItem() {
        assertEquals("b3_browser_unlock_developer_options", BrowserEnhancementKeys.UNLOCK_DEVELOPER_OPTIONS)
        assertEquals("com.android.browser", BrowserEnhancementKeys.TARGET_PACKAGE)
        assertEquals(BrowserEnhancementKeys.UNLOCK_DEVELOPER_OPTIONS, BrowserUnlockDeveloperOptionsHook().key)
    }

    @Test
    fun forcedValueOnlyOverridesWhenEnabled() {
        assertEquals(true, BrowserUnlockDeveloperOptionsHook.forcedDebugValue(true))
        assertNull(BrowserUnlockDeveloperOptionsHook.forcedDebugValue(false))
    }

    @Test
    fun preferenceKeysMatchCurrentVersionAnchors() {
        assertEquals("pref_key_debug_mode_200803900", BrowserUnlockDeveloperOptionsHook.PREF_DEBUG_MODE_VERSIONED)
        assertEquals("pref_key_debug_mode_formal", BrowserUnlockDeveloperOptionsHook.PREF_DEBUG_MODE_FORMAL)
        assertEquals("pref_key_debug_mode", BrowserUnlockDeveloperOptionsHook.PREF_DEBUG_MODE_LEGACY)
    }

    @Test
    fun acceptsNoArgBooleanInstanceGetters() {
        val fake = FakeSettings::class.java
        BrowserUnlockDeveloperOptionsHook.verifyBooleanGetter(fake.getDeclaredMethod("getDebugMode"))
        BrowserUnlockDeveloperOptionsHook.verifyBooleanGetter(fake.getDeclaredMethod("isInDeveloperMode"))
    }

    @Test
    fun rejectsInvalidGetterShapes() {
        val fake = FakeSettings::class.java
        assertThrows(IllegalArgumentException::class.java) {
            BrowserUnlockDeveloperOptionsHook.verifyBooleanGetter(fake.getDeclaredMethod("withParam", String::class.java))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BrowserUnlockDeveloperOptionsHook.verifyBooleanGetter(fake.getDeclaredMethod("intGetter"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BrowserUnlockDeveloperOptionsHook.verifyBooleanGetter(fake.getDeclaredMethod("staticGetter"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BrowserUnlockDeveloperOptionsHook.verifyBooleanGetter(
                FakeInterface::class.java.getDeclaredMethod("isInDeveloperMode")
            )
        }
    }

    private class FakeSettings {
        fun getDebugMode(): Boolean = false

        fun isInDeveloperMode(): Boolean = true

        fun withParam(key: String): Boolean = key.isNotEmpty()

        fun intGetter(): Int = 0

        companion object {
            @JvmStatic
            fun staticGetter(): Boolean = true
        }
    }

    private interface FakeInterface {
        fun isInDeveloperMode(): Boolean
    }
}
