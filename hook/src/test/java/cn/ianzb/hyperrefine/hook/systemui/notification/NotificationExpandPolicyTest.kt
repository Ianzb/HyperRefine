package cn.ianzb.hyperrefine.hook.systemui.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationExpandPolicyTest {

    @Test
    fun modeAndFieldSelection_coverKnownAndUnknownModes() {
        assertEquals(AutoExpandField.NONE, NotificationExpandPolicy.fieldFor(null))
        assertEquals(AutoExpandField.NONE, NotificationExpandPolicy.fieldFor(""))
        assertEquals(AutoExpandField.NONE, NotificationExpandPolicy.fieldFor(NotificationExtraKeys.AUTO_EXPAND_DEFAULT))
        assertEquals(AutoExpandField.NONE, NotificationExpandPolicy.fieldFor("3"))
        assertEquals(AutoExpandField.FIRST, NotificationExpandPolicy.fieldFor(NotificationExtraKeys.AUTO_EXPAND_FIRST))
        assertEquals(AutoExpandField.UNGROUPED, NotificationExpandPolicy.fieldFor(NotificationExtraKeys.AUTO_EXPAND_UNGROUPED))
        assertEquals(AutoExpandField.FIRST, NotificationExpandPolicy.fieldFor(" 1 "))

        assertTrue(NotificationExpandPolicy.shouldSetAutoExpandFirst(NotificationExtraKeys.AUTO_EXPAND_FIRST))
        assertFalse(NotificationExpandPolicy.shouldSetAutoExpandFirst(NotificationExtraKeys.AUTO_EXPAND_UNGROUPED))
        assertFalse(NotificationExpandPolicy.shouldSetAutoExpandFirst(NotificationExtraKeys.AUTO_EXPAND_DEFAULT))
        assertTrue(NotificationExpandPolicy.shouldSetAlwaysExpandNonGrouped(NotificationExtraKeys.AUTO_EXPAND_UNGROUPED))
        assertFalse(NotificationExpandPolicy.shouldSetAlwaysExpandNonGrouped(NotificationExtraKeys.AUTO_EXPAND_FIRST))
        assertFalse(NotificationExpandPolicy.shouldSetAlwaysExpandNonGrouped(null))
    }

    @Test
    fun shouldFilterFocus_onlyFirstModeAndIgnoreEnabled() {
        assertTrue(NotificationExpandPolicy.shouldFilterFocus(NotificationExtraKeys.AUTO_EXPAND_FIRST, true))
        assertFalse(NotificationExpandPolicy.shouldFilterFocus(NotificationExtraKeys.AUTO_EXPAND_FIRST, false))
        assertFalse(NotificationExpandPolicy.shouldFilterFocus(NotificationExtraKeys.AUTO_EXPAND_UNGROUPED, true))
        assertFalse(NotificationExpandPolicy.shouldFilterFocus(NotificationExtraKeys.AUTO_EXPAND_DEFAULT, true))
        assertFalse(NotificationExpandPolicy.shouldFilterFocus("unknown", true))
        assertFalse(NotificationExpandPolicy.shouldFilterFocus(null, true))
    }

    @Test
    fun filterFocusedEntries_returnsNullWhenDisabledOrNoFocusRemoved() {
        val items = listOf("focus", "normal")
        val extractor: (String) -> Boolean? = { if (it == "focus") true else false }
        assertNull(
            NotificationExpandPolicy.filterFocusedEntries(
                NotificationExtraKeys.AUTO_EXPAND_UNGROUPED,
                true,
                items,
                extractor,
            ),
        )
        assertNull(
            NotificationExpandPolicy.filterFocusedEntries(
                NotificationExtraKeys.AUTO_EXPAND_FIRST,
                false,
                items,
                extractor,
            ),
        )
        assertNull(
            NotificationExpandPolicy.filterFocusedEntries(
                NotificationExtraKeys.AUTO_EXPAND_FIRST,
                true,
                listOf("normal", "unknown"),
                extractor,
            ),
        )
        assertNull(
            NotificationExpandPolicy.filterFocusedEntries(
                NotificationExtraKeys.AUTO_EXPAND_FIRST,
                true,
                emptyList<String>(),
                extractor,
            ),
        )
    }

    @Test
    fun filterFocusedEntries_dropsOnlyFocusedAndPreservesOrderAndOtherItems() {
        val items: List<Any?> = listOf("focus", null, "normal", 42, "focus2")
        val extractor: (Any?) -> Boolean? = { item ->
            when (item) {
                "focus", "focus2" -> true
                "normal" -> false
                else -> null
            }
        }
        val filtered = NotificationExpandPolicy.filterFocusedEntries(
            NotificationExtraKeys.AUTO_EXPAND_FIRST,
            true,
            items,
            extractor,
        )
        assertEquals(listOf<Any?>(null, "normal", 42), filtered)
        // Original list must not be mutated.
        assertEquals(5, items.size)
    }

    @Test
    fun filterFocusedEntries_allFocusedReturnsEmptyList() {
        val filtered = NotificationExpandPolicy.filterFocusedEntries(
            NotificationExtraKeys.AUTO_EXPAND_FIRST,
            true,
            listOf("focus"),
        ) { true }
        assertEquals(emptyList<String>(), filtered)
    }
}
