package cn.ianzb.hyperrefine.hook.sogou

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SogouImeGlassPolicyTest {

    private val options = GlassOptions(enabled = true, blurDp = 32f, cornerDp = 24f)

    private fun signals(
        floatMode: Boolean = false,
        flxFloat: Boolean = false,
        floatSplit: Boolean = false,
        gameMode: Boolean = false,
        inputViewType: String? = "KEYBOARD_VIEW",
        officialCornerRadius: Float = 0f,
        systemBlurEnabled: Boolean = true,
        windowBlurEnabled: Boolean = true,
        themeSafe: Boolean = true,
        panelReady: Boolean = true,
        dockedBottom: Boolean = true,
        fullscreenHandwriting: Boolean = false,
    ) = GlassSignals(
        floatMode = floatMode,
        flxFloat = flxFloat,
        floatSplit = floatSplit,
        gameMode = gameMode,
        inputViewType = inputViewType,
        officialCornerRadius = officialCornerRadius,
        systemBlurEnabled = systemBlurEnabled,
        windowBlurEnabled = windowBlurEnabled,
        themeSafe = themeSafe,
        panelReady = panelReady,
        dockedBottom = dockedBottom,
        fullscreenHandwriting = fullscreenHandwriting,
    )

    @Test
    fun mainKeyboard_appliesBlurAndCorner() {
        val d = SogouGlassPolicy.decide(options, signals())
        assertTrue(d.allowed)
        assertTrue(d.blurActive)
        assertTrue(d.cornerActive)
        assertEquals("blur_corner", d.reason)
    }

    @Test
    fun secondaryPages_areSupported() {
        val pages = listOf(
            "KEYBOARD_VIEW",
            "EDIT_VIEW",
            "KEYBOARD_SWITCH_VIEW",
            "CLIPBOARD_VIEW",
            "SHORTCUT_PHRASE_VIEW",
            "EXPRESSION_VIEW",
            "CLIPBOARD_EXPLODE_VIEW",
            "MINI_VOICE_VIEW",
            "KEYBOARD_BUBBLE",
            "MUSIC_KEYBOARD",
            "PLATFORM_COMPLETE_VIEW",
            null,
        )
        pages.forEach { type ->
            assertTrue("expected $type to be supported", SogouGlassPolicy.isViewTypeAllowed(type))
            val d = SogouGlassPolicy.decide(options, signals(inputViewType = type))
            assertTrue("expected $type to apply", d.blurActive && d.cornerActive)
        }
    }

    @Test
    fun excludedPages_disableEverything() {
        val pages = listOf(
            "KEYBOARD_LOADING_VIEW",
            "FLOAT_ROOT_VIEW",
            "GAME_BLANK_VIEW",
            "FANLINGXI_KEYBOARD_INITIATIVE",
            "FANLINGXI_KEYBOARD",
            "KEYBOARD_SOUOU",
            "STYLUS_BLANK_VIEW",
        )
        pages.forEach { type ->
            assertFalse(SogouGlassPolicy.isViewTypeAllowed(type))
            val d = SogouGlassPolicy.decide(options, signals(inputViewType = type))
            assertFalse("expected $type to restore official", d.allowed || d.blurActive || d.cornerActive)
        }
    }

    @Test
    fun floatingModes_disableEverything() {
        listOf(
            signals(floatMode = true),
            signals(flxFloat = true),
            signals(floatSplit = true),
        ).forEach { s ->
            val d = SogouGlassPolicy.decide(options, s)
            assertFalse(d.allowed || d.blurActive || d.cornerActive)
            assertEquals("float_mode", d.reason)
        }
    }

    @Test
    fun officialCornerAndGameMode_disableEverything() {
        val official = SogouGlassPolicy.decide(options, signals(officialCornerRadius = 24f))
        assertFalse(official.allowed || official.blurActive || official.cornerActive)
        assertEquals("official_corner", official.reason)

        val game = SogouGlassPolicy.decide(options, signals(gameMode = true))
        assertFalse(game.allowed || game.blurActive || game.cornerActive)
        assertEquals("game_mode", game.reason)
    }

    @Test
    fun unsafeThemeAndFullscreenHandwriting_disableEverything() {
        val theme = SogouGlassPolicy.decide(options, signals(themeSafe = false))
        assertFalse(theme.allowed || theme.blurActive || theme.cornerActive)
        assertEquals("unsafe_theme", theme.reason)

        val hw = SogouGlassPolicy.decide(options, signals(fullscreenHandwriting = true))
        assertFalse(hw.allowed || hw.blurActive || hw.cornerActive)
        assertEquals("fullscreen_handwriting", hw.reason)
    }

    @Test
    fun notDockedOrUnavailablePanel_disablesEverything() {
        val undocked = SogouGlassPolicy.decide(options, signals(dockedBottom = false))
        assertFalse(undocked.allowed || undocked.blurActive || undocked.cornerActive)

        val unavailable = SogouGlassPolicy.decide(options, signals(panelReady = false))
        assertFalse(unavailable.allowed || unavailable.blurActive || unavailable.cornerActive)
    }

    @Test
    fun systemBlurOff_keepsCornerOnly() {
        val d = SogouGlassPolicy.decide(options, signals(systemBlurEnabled = false))
        assertTrue(d.allowed)
        assertFalse(d.blurActive)
        assertTrue(d.cornerActive)
        assertEquals("corner_only", d.reason)
    }

    @Test
    fun zeroDp_disablesIndependentParts() {
        val blurZero = SogouGlassPolicy.decide(options.copy(blurDp = 0f), signals())
        assertTrue(blurZero.allowed)
        assertFalse(blurZero.blurActive)
        assertTrue(blurZero.cornerActive)

        val cornerZero = SogouGlassPolicy.decide(options.copy(cornerDp = 0f), signals())
        assertTrue(cornerZero.allowed)
        assertTrue(cornerZero.blurActive)
        assertFalse(cornerZero.cornerActive)

        val bothZero = SogouGlassPolicy.decide(options.copy(blurDp = 0f, cornerDp = 0f), signals())
        assertFalse(bothZero.allowed || bothZero.blurActive || bothZero.cornerActive)
    }

    @Test
    fun probeFailure_failsClosed() {
        val d = SogouGlassPolicy.decide(
            options,
            signals().copy(probeFailed = true),
        )
        assertFalse(d.allowed || d.blurActive || d.cornerActive)
        assertEquals("probe_failed", d.reason)
    }

    @Test
    fun missingPageHook_failsClosedForThatPage() {
        listOf("EDIT_VIEW", "PLATFORM_COMPLETE_VIEW").forEach { type ->
            val d = SogouGlassPolicy.decide(
                options,
                signals(inputViewType = type).copy(pageHookMissing = true),
            )
            assertFalse(d.allowed || d.blurActive || d.cornerActive)
            assertEquals("page_hook_missing", d.reason)
        }
    }

    @Test
    fun disabledSwitch_hasNoEffect() {
        val d = SogouGlassPolicy.decide(GlassOptions.Disabled, signals())
        assertFalse(d.allowed || d.blurActive || d.cornerActive)
        assertEquals("disabled", d.reason)
    }

    @Test
    fun radiusConversions() {
        assertEquals(96, SogouGlassPolicy.blurRadiusPx(32f, 3f))
        assertEquals(400, SogouGlassPolicy.blurRadiusPx(500f, 3f))
        assertEquals(0, SogouGlassPolicy.blurRadiusPx(0f, 3f))
        assertEquals(0, SogouGlassPolicy.blurRadiusPx(Float.NaN, 3f))
        assertEquals(72f, SogouGlassPolicy.cornerRadiusPx(24f, 3f, 1200, 1000), 0.001f)
        assertEquals(20f, SogouGlassPolicy.cornerRadiusPx(24f, 3f, 40, 1000), 0.001f)
        assertEquals(0f, SogouGlassPolicy.cornerRadiusPx(0f, 3f, 1000, 1000), 0.001f)
    }

    @Test
    fun ownershipRestoresOnlyModuleValue() {
        val original = Any()
        val module = Any()
        val official = Any()
        assertTrue(GlassOwnershipPolicy.stillOwned(module, module))
        assertTrue(GlassOwnershipPolicy.shouldRestore(module, module, active = true))
        assertFalse(GlassOwnershipPolicy.shouldRestore(official, module, active = true))
        assertFalse(GlassOwnershipPolicy.shouldRestore(module, module, active = false))
        assertFalse(GlassOwnershipPolicy.shouldRestore(original, module, active = true))
        assertTrue(GlassOwnershipPolicy.needsResnapshot(active = true, current = official, applied = module))
        assertFalse(GlassOwnershipPolicy.needsResnapshot(active = true, current = module, applied = module))
        assertFalse(GlassOwnershipPolicy.needsResnapshot(active = false, current = official, applied = module))
        assertTrue(GlassOwnershipPolicy.backgroundDesired(owned = true, neutralizable = false))
        assertTrue(GlassOwnershipPolicy.backgroundDesired(owned = false, neutralizable = true))
        assertFalse(GlassOwnershipPolicy.backgroundDesired(owned = false, neutralizable = false))
    }
}
