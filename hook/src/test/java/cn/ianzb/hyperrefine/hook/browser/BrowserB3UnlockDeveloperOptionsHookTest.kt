package cn.ianzb.hyperrefine.hook.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class BrowserB3UnlockDeveloperOptionsHookTest {

    @Test
    fun keyAndTargetPackageMatchApprovedItem() {
        assertEquals("b3_browser_unlock_developer_options", BrowserB3Keys.UNLOCK_DEVELOPER_OPTIONS)
        assertEquals("com.android.browser", BrowserB3Keys.TARGET_PACKAGE)
        assertEquals(BrowserB3Keys.UNLOCK_DEVELOPER_OPTIONS, BrowserB3UnlockDeveloperOptionsHook().key)
    }

    @Test
    fun forcedValueOnlyOverridesWhenEnabled() {
        assertEquals(true, BrowserB3UnlockDeveloperOptionsHook.forcedDebugValue(true))
        assertNull(BrowserB3UnlockDeveloperOptionsHook.forcedDebugValue(false))
    }

    @Test
    fun preferenceKeysMatchCurrentVersionAnchors() {
        assertEquals("pref_key_debug_mode_200803900", BrowserB3UnlockDeveloperOptionsHook.PREF_DEBUG_MODE_VERSIONED)
        assertEquals("pref_key_debug_mode_formal", BrowserB3UnlockDeveloperOptionsHook.PREF_DEBUG_MODE_FORMAL)
        assertEquals("pref_key_debug_mode", BrowserB3UnlockDeveloperOptionsHook.PREF_DEBUG_MODE_LEGACY)
    }

    @Test
    fun acceptsNoArgBooleanInstanceGetters() {
        val fake = FakeSettings::class.java
        BrowserB3UnlockDeveloperOptionsHook.verifyBooleanGetter(fake.getDeclaredMethod("getDebugMode"))
        BrowserB3UnlockDeveloperOptionsHook.verifyBooleanGetter(fake.getDeclaredMethod("isInDeveloperMode"))
    }

    @Test
    fun rejectsInvalidGetterShapes() {
        val fake = FakeSettings::class.java
        assertThrows(IllegalArgumentException::class.java) {
            BrowserB3UnlockDeveloperOptionsHook.verifyBooleanGetter(fake.getDeclaredMethod("withParam", String::class.java))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BrowserB3UnlockDeveloperOptionsHook.verifyBooleanGetter(fake.getDeclaredMethod("intGetter"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BrowserB3UnlockDeveloperOptionsHook.verifyBooleanGetter(fake.getDeclaredMethod("staticGetter"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BrowserB3UnlockDeveloperOptionsHook.verifyBooleanGetter(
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
