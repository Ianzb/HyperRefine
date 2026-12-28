package cn.ianzb.hyperrefine.hook.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketFilterTabsPolicyTest {

    private fun config(
        enabled: Boolean = true,
        ignoreRestrict: Boolean = false,
        showHome: Boolean = true,
        showGame: Boolean = true,
        showRank: Boolean = true,
        showAgent: Boolean = true,
        showAppAssemble: Boolean = true,
        showMiniGame: Boolean = true,
        showMine: Boolean = true,
        showOthers: Boolean = true,
    ): MarketTabFilterConfig = MarketTabFilterConfig(
        enabled = enabled,
        ignoreRestrict = ignoreRestrict,
        showHome = showHome,
        showGame = showGame,
        showRank = showRank,
        showAgent = showAgent,
        showAppAssemble = showAppAssemble,
        showMiniGame = showMiniGame,
        showMine = showMine,
        showOthers = showOthers,
    )

    @Test
    fun defaultConfigKeepsAllTabsAndReturnsOriginalList() {
        val items = listOf(
            "native_market_home",
            "native_market_game",
            "native_market_rank",
            "native_market_agent",
            "native_market_video",
            "native_market_quick_game",
            "native_market_mine",
            "custom_tab",
        )
        assertNull(MarketTabFilterPolicy.filter(items, config()) { it })
        items.forEach { assertTrue(MarketTabFilterPolicy.shouldKeepTag(it, config())) }
    }

    @Test
    fun eachHideSwitchHidesOnlyItsOwnCategory() {
        assertFalse(MarketTabFilterPolicy.shouldKeepTag("native_market_game", config(showGame = false)))
        assertTrue(MarketTabFilterPolicy.shouldKeepTag("native_market_home", config(showGame = false)))

        assertFalse(MarketTabFilterPolicy.shouldKeepTag("native_market_rank", config(showRank = false)))
        assertFalse(MarketTabFilterPolicy.shouldKeepTag("native_market_agent", config(showAgent = false)))
        assertFalse(MarketTabFilterPolicy.shouldKeepTag("native_app_assemble", config(showAppAssemble = false)))
        assertFalse(MarketTabFilterPolicy.shouldKeepTag("native_market_video", config(showAppAssemble = false)))
        assertFalse(
            MarketTabFilterPolicy.shouldKeepTag("native_market_quick_game", config(showMiniGame = false)),
        )
        assertTrue(
            MarketTabFilterPolicy.shouldKeepTag(
                "native_market_quick_game",
                config(showGame = false, showMiniGame = true),
            ),
        )
        assertFalse(MarketTabFilterPolicy.shouldKeepTag("native_market_others", config(showOthers = false)))
    }

    @Test
    fun homeAndMineFollowIgnoreRestrictSwitch() {
        assertTrue(
            MarketTabFilterPolicy.shouldKeepTag(
                "native_market_home",
                config(ignoreRestrict = false, showHome = false),
            ),
        )
        assertTrue(
            MarketTabFilterPolicy.shouldKeepTag(
                "native_market_mine",
                config(ignoreRestrict = false, showMine = false),
            ),
        )
        assertFalse(
            MarketTabFilterPolicy.shouldKeepTag(
                "native_market_home",
                config(ignoreRestrict = true, showHome = false),
            ),
        )
        assertFalse(
            MarketTabFilterPolicy.shouldKeepTag(
                "native_market_mine",
                config(ignoreRestrict = true, showMine = false),
            ),
        )
        assertTrue(
            MarketTabFilterPolicy.shouldKeepTag(
                "native_market_home",
                config(ignoreRestrict = true, showHome = true),
            ),
        )
    }

    @Test
    fun hidingAllTabsFallsBackToOriginalNonEmptyList() {
        val allHidden = config(
            ignoreRestrict = true,
            showHome = false,
            showGame = false,
            showRank = false,
            showAgent = false,
            showAppAssemble = false,
            showMiniGame = false,
            showMine = false,
            showOthers = false,
        )
        val items = listOf("native_market_home", "native_market_game", "custom_tab")
        assertNull(MarketTabFilterPolicy.filter(items, allHidden) { it })
        assertEquals(3, items.size)
    }

    @Test
    fun unknownNullableAndUnreadableTagsAreHandled() {
        assertTrue(MarketTabFilterPolicy.shouldKeepTag(null, config(showOthers = false)))
        assertTrue(MarketTabFilterPolicy.shouldKeepTag("unknown_tag", config(showOthers = true)))
        assertFalse(MarketTabFilterPolicy.shouldKeepTag("unknown_tag", config(showOthers = false)))

        val items = listOf("unreadable", "unknown_tag")
        val filtered = MarketTabFilterPolicy.filter(items, config(showOthers = false)) { item ->
            if (item == "unreadable") null else item
        }
        assertEquals(listOf("unreadable"), filtered)
    }

    @Test
    fun emptyListAndNoRemovalReturnNull() {
        val config = config(showGame = false)
        assertNull(MarketTabFilterPolicy.filter(emptyList<String>(), config) { it })
        assertNull(
            MarketTabFilterPolicy.filter(listOf("native_market_home", "custom_tab"), config) { it },
        )
    }

    @Test
    fun dynamicConfigChangeReusesOriginalItemsAndKeepsOrder() {
        val items = listOf("native_market_home", "native_market_game", "native_market_rank")
        val hideGame = config(showGame = false)
        assertEquals(
            listOf("native_market_home", "native_market_rank"),
            MarketTabFilterPolicy.filter(items, hideGame) { it },
        )
        assertNull(MarketTabFilterPolicy.filter(items, config(showGame = true)) { it })
        assertEquals(3, items.size)
        assertEquals("native_market_game", items[1])
    }

    @Test
    fun disabledConfigDoesNotFilter() {
        val disabled = config(enabled = false, ignoreRestrict = true, showGame = false, showOthers = false)
        assertNull(
            MarketTabFilterPolicy.filter(listOf("native_market_game", "custom_tab"), disabled) { it },
        )
        assertFalse(MarketTabFilterPolicy.shouldHideTabContainer(disabled, 1))
    }

    @Test
    fun containerVisibilityFollowsActualCountAndRestoresOnDisable() {
        val ignore = config(ignoreRestrict = true)
        assertTrue(MarketTabFilterPolicy.shouldHideTabContainer(ignore, 1))
        assertFalse(MarketTabFilterPolicy.shouldHideTabContainer(ignore, 0))
        assertFalse(MarketTabFilterPolicy.shouldHideTabContainer(ignore, 2))
        assertFalse(MarketTabFilterPolicy.shouldHideTabContainer(config(ignoreRestrict = false), 1))

        assertEquals(
            MarketTabFilterAction.HIDE,
            MarketTabFilterPolicy.containerAction(ignore, 1, hiddenByHook = false),
        )
        assertEquals(
            MarketTabFilterAction.NONE,
            MarketTabFilterPolicy.containerAction(ignore, 1, hiddenByHook = true),
        )
        assertEquals(
            MarketTabFilterAction.RESTORE,
            MarketTabFilterPolicy.containerAction(ignore, 2, hiddenByHook = true),
        )
        assertEquals(
            MarketTabFilterAction.RESTORE,
            MarketTabFilterPolicy.containerAction(config(enabled = false, ignoreRestrict = true), 1, true),
        )
        assertEquals(
            MarketTabFilterAction.RESTORE,
            MarketTabFilterPolicy.containerAction(config(ignoreRestrict = false), 1, true),
        )
        assertEquals(
            MarketTabFilterAction.NONE,
            MarketTabFilterPolicy.containerAction(ignore, 2, hiddenByHook = false),
        )
    }
}
