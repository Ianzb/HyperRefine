package cn.ianzb.hyperrefine.ui.component.pref

import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SearchLandingTargetTest {

    private fun spec(
        key: String,
        masterKey: String? = null,
        groupSpecs: List<OptionSpec> = emptyList(),
    ) = OptionSpec(
        key = key,
        type = OptionType.SWITCH,
        titleRes = 0,
        masterKey = masterKey,
        groupSpecs = groupSpecs,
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
    fun blankSearchTargetNeverAppearsInTargetMap() {
        val section = HookSection(
            titleRes = 1,
            specs = listOf(spec("primary_switch")),
        )
        val targets = buildSearchTargets(listOf(section), emptyList())

        assertNull(targets[normalizeSearchTarget(null) ?: ""])
        assertNull(targets[normalizeSearchTarget("   ") ?: ""])
        assertEquals(SearchTarget.Section(section, "primary_switch"), targets["primary_switch"])
    }

    @Test
    fun firstCardSentinelResolvesToFirstRenderedCardInASection() {
        val first = spec("first")
        val second = spec("second")
        val section = HookSection(titleRes = 1, specs = listOf(first, second))
        val targets = buildSearchTargets(listOf(section), emptyList())

        val resolved = resolveSearchLandingTarget(SEARCH_TARGET_FIRST_CARD, targets, listOf(section))

        assertEquals(SearchTarget.Section(section, "first"), resolved)
    }

    @Test
    fun firstCardSentinelSkipsSectionsWithoutSpecs() {
        val emptyHeader = HookSection(titleRes = 1, specs = emptyList())
        val content = HookSection(titleRes = 2, specs = listOf(spec("content_card")))
        val sections = listOf(emptyHeader, content)
        val targets = buildSearchTargets(sections, emptyList())

        val resolved = resolveSearchLandingTarget(SEARCH_TARGET_FIRST_CARD, targets, sections)

        assertEquals(SearchTarget.Section(content, "content_card"), resolved)
    }

    @Test
    fun firstCardSentinelFallsBackToFirstSectionWhenPageHasNoSpecs() {
        val addSection = HookSection(titleRes = 0, specs = emptyList())
        val sections = listOf(addSection)

        val resolved = resolveSearchLandingTarget(SEARCH_TARGET_FIRST_CARD, emptyMap(), sections)

        assertNotNull(resolved)
        assertEquals(SearchTarget.Section(addSection, SEARCH_TARGET_FIRST_CARD), resolved)
    }

    @Test
    fun landingResolutionFollowsAliasAndMultiSelectChildToOwningCard() {
        val slider = spec("slider", masterKey = "slider_master")
        val combo = OptionSpec(
            key = "combo",
            type = OptionType.MULTI_SELECT,
            titleRes = 0,
            groupSpecs = listOf(spec("combo_child")),
        )
        val section = HookSection(titleRes = 1, specs = listOf(slider, combo))
        val targets = buildSearchTargets(listOf(section), emptyList())

        // 命中 masterKey 别名或 MULTI_SELECT 子配置键时，落点归属到对应配置项卡片。
        assertEquals(
            SearchTarget.Section(section, "slider"),
            resolveSearchLandingTarget("slider_master", targets, listOf(section)),
        )
        assertEquals(
            SearchTarget.Section(section, "combo"),
            resolveSearchLandingTarget("combo_child", targets, listOf(section)),
        )
    }

    @Test
    fun ordinaryNavigationAndUnknownTargetsDoNotResolve() {
        val section = HookSection(titleRes = 1, specs = listOf(spec("known")))
        val targets = buildSearchTargets(listOf(section), emptyList())

        assertNull(resolveSearchLandingTarget(null, targets, listOf(section)))
        assertNull(resolveSearchLandingTarget("  ", targets, listOf(section)))
        assertNull(resolveSearchLandingTarget("missing_key", targets, listOf(section)))
        assertNull(resolveSearchLandingTarget(SEARCH_TARGET_FIRST_CARD, emptyMap(), emptyList()))
    }
}
