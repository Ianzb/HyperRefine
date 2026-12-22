package cn.ianzb.hyperrefine.ui.component.pref

import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchLandingTargetTest {

    private val section = HookSection(
        titleRes = 1,
        specs = listOf(
            OptionSpec(
                key = "primary_switch",
                type = OptionType.SWITCH,
                titleRes = 1,
            ),
            OptionSpec(
                key = "dependent_switch",
                type = OptionType.SWITCH,
                titleRes = 1,
                masterKey = "primary_master",
            ),
        ),
    )

    @Test
    fun normalizeSearchTargetTreatsBlankAsOrdinaryNavigation() {
        assertNull(normalizeSearchTarget(null))
        assertNull(normalizeSearchTarget(""))
        assertNull(normalizeSearchTarget(" \t\n"))
        assertEquals("primary_switch", normalizeSearchTarget("primary_switch"))
        assertEquals("primary_switch", normalizeSearchTarget(" primary_switch "))
    }

    @Test
    fun blankTargetsNeverMatchFirstOrAnySection() {
        assertFalse(sectionMatchesSearchTarget(section, null))
        assertFalse(sectionMatchesSearchTarget(section, ""))
        assertFalse(sectionMatchesSearchTarget(section, "   "))
        assertFalse(sectionMatchesSearchTarget(HookSection(titleRes = 1, specs = emptyList()), ""))
    }

    @Test
    fun sectionMatchesExactKeyAndMasterKeyOnly() {
        assertTrue(sectionMatchesSearchTarget(section, "primary_switch"))
        assertTrue(sectionMatchesSearchTarget(section, " dependent_switch "))
        assertTrue(sectionMatchesSearchTarget(section, "primary_master"))
        assertFalse(sectionMatchesSearchTarget(section, "other_key"))
    }
}
