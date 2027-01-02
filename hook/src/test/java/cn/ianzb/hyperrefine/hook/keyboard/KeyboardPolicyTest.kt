package cn.ianzb.hyperrefine.hook.keyboard

import android.view.InputDevice
import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardPolicyTest {
    private fun config(
        masterEnabled: Boolean = true,
        whitelist: Set<String> = setOf("com.example.remote"),
        inputMode: String = KeyboardKeys.MODE_COMPATIBILITY,
        allShortcutsEnabled: Boolean = true,
        autoImeEnabled: Boolean = false,
        autoImeId: String = "",
        notificationsEnabled: Boolean = true,
        notifyAppOpen: Boolean = true,
    ) = KeyboardConfigSnapshot(
        masterEnabled = masterEnabled,
        whitelist = whitelist,
        inputMode = inputMode,
        allShortcutsEnabled = allShortcutsEnabled,
        autoImeEnabled = autoImeEnabled,
        autoImeId = autoImeId,
        autoImeSwitchOnce = false,
        notificationsEnabled = notificationsEnabled,
        notifyAppOpen = notifyAppOpen,
        notifyAutoIme = true,
    )

    @Test
    fun whitelistParsingSplitsCommonSeparatorsAndDeduplicates() {
        assertEquals(
            setOf("com.a", "com.b", "com.c"),
            parseKeyboardWhitelist(" com.a, com.b；com.c\ncom.a\t"),
        )
        assertEquals(emptySet<String>(), parseKeyboardWhitelist("  \n\t"))
    }

    @Test
    fun physicalKeyboardClassificationRequiresValidDeviceAndKeyboardSource() {
        val keyboard = InputDevice.SOURCE_KEYBOARD
        assertTrue(KeyboardPolicy.isPhysicalKeyboard(3, keyboard))
        assertTrue(KeyboardPolicy.isPhysicalKeyboard(3, keyboard or InputDevice.SOURCE_MOUSE))
        assertFalse(KeyboardPolicy.isPhysicalKeyboard(-1, keyboard))
        assertFalse(KeyboardPolicy.isPhysicalKeyboard(3, InputDevice.SOURCE_GAMEPAD))
        assertFalse(KeyboardPolicy.isPhysicalKeyboard(0, InputDevice.SOURCE_TOUCHSCREEN))
    }

    @Test
    fun shortcutCandidatesCoverModifierKeysCombinationsAndFunctionKeys() {
        assertTrue(KeyboardPolicy.isShortcutCandidate(KeyEvent.KEYCODE_META_LEFT, 0))
        assertTrue(KeyboardPolicy.isShortcutCandidate(KeyEvent.KEYCODE_ALT_RIGHT, 0))
        assertTrue(KeyboardPolicy.isShortcutCandidate(KeyEvent.KEYCODE_CTRL_LEFT, 0))
        assertTrue(KeyboardPolicy.isShortcutCandidate(KeyEvent.KEYCODE_TAB, KeyEvent.META_ALT_ON))
        assertTrue(KeyboardPolicy.isShortcutCandidate(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON))
        assertTrue(KeyboardPolicy.isShortcutCandidate(KeyEvent.KEYCODE_A, KeyEvent.META_META_ON))
        assertTrue(KeyboardPolicy.isShortcutCandidate(KeyEvent.KEYCODE_F1, 0))
        assertTrue(KeyboardPolicy.isShortcutCandidate(KeyEvent.KEYCODE_F12, 0))
        assertFalse(KeyboardPolicy.isShortcutCandidate(KeyEvent.KEYCODE_F13, 0))
        assertFalse(KeyboardPolicy.isShortcutCandidate(KeyEvent.KEYCODE_A, 0))
        assertFalse(KeyboardPolicy.isShortcutCandidate(KeyEvent.KEYCODE_ENTER, 0))
        assertTrue(KeyboardPolicy.isAltTab(KeyEvent.KEYCODE_TAB, KeyEvent.META_ALT_ON))
        assertFalse(KeyboardPolicy.isAltTab(KeyEvent.KEYCODE_TAB, 0))
    }

    @Test
    fun compatibilityTakeoverRequiresMasterModeWhitelistAndShortcutCandidate() {
        val keyboard = InputDevice.SOURCE_KEYBOARD
        val metaLeft = KeyEvent.KEYCODE_META_LEFT
        assertTrue(
            KeyboardPolicy.shouldTakeOverCompatibility(
                config(), 1, keyboard, metaLeft, 0, "com.example.remote",
            ),
        )
        assertFalse(
            KeyboardPolicy.shouldTakeOverCompatibility(
                config(masterEnabled = false), 1, keyboard, metaLeft, 0, "com.example.remote",
            ),
        )
        assertFalse(
            KeyboardPolicy.shouldTakeOverCompatibility(
                config(inputMode = KeyboardKeys.MODE_DIRECT), 1, keyboard, metaLeft, 0, "com.example.remote",
            ),
        )
        assertFalse(
            KeyboardPolicy.shouldTakeOverCompatibility(
                config(allShortcutsEnabled = false), 1, keyboard, metaLeft, 0, "com.example.remote",
            ),
        )
        assertFalse(
            KeyboardPolicy.shouldTakeOverCompatibility(
                config(), 1, keyboard, metaLeft, 0, "com.example.other",
            ),
        )
        assertFalse(
            KeyboardPolicy.shouldTakeOverCompatibility(
                config(), 1, keyboard, metaLeft, 0, null,
            ),
        )
        assertFalse(
            KeyboardPolicy.shouldTakeOverCompatibility(
                config(), -1, keyboard, metaLeft, 0, "com.example.remote",
            ),
        )
        assertFalse(
            KeyboardPolicy.shouldTakeOverCompatibility(
                config(), 1, InputDevice.SOURCE_GAMEPAD, metaLeft, 0, "com.example.remote",
            ),
        )
        assertFalse(
            KeyboardPolicy.shouldTakeOverCompatibility(
                config(), 1, keyboard, KeyEvent.KEYCODE_A, 0, "com.example.remote",
            ),
        )
    }

    @Test
    fun directBypassRequiresMasterDirectModeWhitelistAndPhysicalKeyboard() {
        val keyboard = InputDevice.SOURCE_KEYBOARD
        assertTrue(
            KeyboardPolicy.shouldBypassDirect(
                config(inputMode = KeyboardKeys.MODE_DIRECT), 1, keyboard, "com.example.remote",
            ),
        )
        // 直通模式不依赖快捷键候选，普通字符键也直接送往应用。
        assertTrue(
            KeyboardPolicy.shouldBypassDirect(
                config(inputMode = KeyboardKeys.MODE_DIRECT), 1, keyboard, "com.example.remote",
            ),
        )
        assertFalse(
            KeyboardPolicy.shouldBypassDirect(
                config(), 1, keyboard, "com.example.remote",
            ),
        )
        assertFalse(
            KeyboardPolicy.shouldBypassDirect(
                config(inputMode = KeyboardKeys.MODE_DIRECT, masterEnabled = false),
                1,
                keyboard,
                "com.example.remote",
            ),
        )
        assertFalse(
            KeyboardPolicy.shouldBypassDirect(
                config(inputMode = KeyboardKeys.MODE_DIRECT),
                1,
                keyboard,
                "com.example.other",
            ),
        )
        assertFalse(
            KeyboardPolicy.shouldBypassDirect(
                config(inputMode = KeyboardKeys.MODE_DIRECT),
                -1,
                keyboard,
                "com.example.remote",
            ),
        )
    }

    @Test
    fun autoSwitchAndNotificationsFollowMasterWhitelistAndSubSwitches() {
        val auto = config(autoImeEnabled = true, autoImeId = "com.example.ime/.Service")
        assertTrue(KeyboardPolicy.shouldAutoSwitch(auto, "com.example.remote"))
        assertFalse(KeyboardPolicy.shouldAutoSwitch(auto, "com.example.other"))
        assertFalse(KeyboardPolicy.shouldAutoSwitch(auto, null))
        assertFalse(KeyboardPolicy.shouldAutoSwitch(auto.copy(masterEnabled = false), "com.example.remote"))
        assertFalse(KeyboardPolicy.shouldAutoSwitch(auto.copy(autoImeEnabled = false), "com.example.remote"))
        assertFalse(KeyboardPolicy.shouldAutoSwitch(auto.copy(autoImeId = "  "), "com.example.remote"))

        assertTrue(KeyboardPolicy.shouldNotifyAppOpen(config(), null, "com.example.remote"))
        assertFalse(KeyboardPolicy.shouldNotifyAppOpen(config(), "com.example.remote", "com.example.remote"))
        assertFalse(KeyboardPolicy.shouldNotifyAppOpen(config(), null, "com.example.other"))
        assertFalse(
            KeyboardPolicy.shouldNotifyAppOpen(
                config(notificationsEnabled = false), null, "com.example.remote",
            ),
        )
        assertFalse(
            KeyboardPolicy.shouldNotifyAppOpen(
                config(notifyAppOpen = false), null, "com.example.remote",
            ),
        )
    }
}
