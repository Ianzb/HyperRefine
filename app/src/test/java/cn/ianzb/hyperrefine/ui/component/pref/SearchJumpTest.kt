package cn.ianzb.hyperrefine.ui.component.pref

import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchJumpTest {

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
    fun targetsTheMatchedCardInsideMultiCardSection() {
        val first = spec("first")
        val second = spec("second")
        val section = HookSection(titleRes = 1, specs = listOf(first, second))

        val targets = buildSearchTargets(listOf(section), emptyList())

        assertEquals(SearchTarget.Section(section, "first"), targets["first"])
        assertEquals(SearchTarget.Section(section, "second"), targets["second"])
    }

    @Test
    fun mapsDirectKeyAndMasterKeyToOwningCard() {
        val slider = spec("slider", masterKey = "slider_enable")
        val section = HookSection(titleRes = 1, specs = listOf(slider))

        val targets = buildSearchTargets(listOf(section), emptyList())

        assertEquals(SearchTarget.Section(section, "slider"), targets["slider"])
        assertEquals(SearchTarget.Section(section, "slider"), targets["slider_enable"])
    }

    @Test
    fun directKeyWinsOverMasterKeyAlias() {
        val direct = spec("shared")
        val directSection = HookSection(titleRes = 2, specs = listOf(direct))
        val aliasOwner = spec("owner", masterKey = "shared")
        val ownerSection = HookSection(titleRes = 1, specs = listOf(aliasOwner))

        val targets = buildSearchTargets(listOf(directSection, ownerSection), emptyList())

        assertEquals(SearchTarget.Section(directSection, "shared"), targets["shared"])
        assertEquals(SearchTarget.Section(ownerSection, "owner"), targets["owner"])
    }

    @Test
    fun firstMasterKeyAliasWins() {
        val first = spec("first", masterKey = "alias")
        val second = spec("second", masterKey = "alias")
        val section = HookSection(titleRes = 1, specs = listOf(first, second))

        val targets = buildSearchTargets(listOf(section), emptyList())

        assertEquals(SearchTarget.Section(section, "first"), targets["alias"])
    }

    @Test
    fun mapsSubPageSpecsToSubPageTarget() {
        val subPage = HookSubPage(titleRes = 10, specs = listOf(spec("sub_item", masterKey = "sub_master")), onOpen = {})

        val targets = buildSearchTargets(emptyList(), flattenSubPages(listOf(subPage)))

        // 子页面目标同样精确到命中的配置项卡片（别名归到引用它的卡片）。
        assertEquals(SearchTarget.SubPage(subPage, listOf(10), "sub_item"), targets["sub_item"])
        assertEquals(SearchTarget.SubPage(subPage, listOf(10), "sub_item"), targets["sub_master"])
        assertSame(subPage, (targets["sub_item"] as SearchTarget.SubPage).subPage)
    }

    @Test
    fun keepsNestedSubPagePath() {
        val child = HookSubPage(titleRes = 20, specs = listOf(spec("child")), onOpen = {})
        val parent = HookSubPage(
            titleRes = 10,
            specs = listOf(spec("parent")),
            onOpen = {},
            subPages = listOf(child),
        )

        val targets = buildSearchTargets(emptyList(), flattenSubPages(listOf(parent)))

        val target = targets["child"] as SearchTarget.SubPage
        assertEquals(listOf(10, 20), target.path)
        assertEquals("child", target.specKey)
        assertSame(child, target.subPage)
    }

    @Test
    fun visibilityDeltaCoversMainCases() {
        // 已完整可见：不滚动。
        assertEquals(0f, searchJumpVisibilityDelta(cardTop = 100f, cardHeight = 200f, viewportHeight = 1000f))
        // 底边越过可视区底部：向下滚动到卡片底边对齐可视区底部。
        assertEquals(200f, searchJumpVisibilityDelta(cardTop = 900f, cardHeight = 300f, viewportHeight = 1000f))
        // 顶边越过可视区顶部：向上回滚到顶边对齐。
        assertEquals(-120f, searchJumpVisibilityDelta(cardTop = -120f, cardHeight = 200f, viewportHeight = 1000f))
        // 卡片高于可视区：顶边对齐可视区顶部。
        assertEquals(150f, searchJumpVisibilityDelta(cardTop = 150f, cardHeight = 1400f, viewportHeight = 1000f))
    }

    @Test
    fun visibilityDeltaIgnoresDegenerateSizes() {
        assertEquals(0f, searchJumpVisibilityDelta(cardTop = 50f, cardHeight = 200f, viewportHeight = 0f))
        assertEquals(0f, searchJumpVisibilityDelta(cardTop = 50f, cardHeight = 0f, viewportHeight = 1000f))
    }

    @Test
    fun multiSelectGroupSpecsMapToOwningCard() {
        val childA = spec("combo_child_a")
        val childB = spec("combo_child_b")
        val combo = OptionSpec(
            key = "combo",
            type = OptionType.MULTI_SELECT,
            titleRes = 1,
            groupSpecs = listOf(childA, childB),
        )
        val section = HookSection(titleRes = 1, specs = listOf(combo))

        val targets = buildSearchTargets(listOf(section), emptyList())

        assertEquals(SearchTarget.Section(section, "combo"), targets["combo"])
        assertEquals(SearchTarget.Section(section, "combo"), targets["combo_child_a"])
        assertEquals(SearchTarget.Section(section, "combo"), targets["combo_child_b"])
    }

    @Test
    fun nestedGroupSpecsAndAliasesMapToOwningCard() {
        val leaf = spec("leaf")
        val group = spec("group", masterKey = "group_master", groupSpecs = listOf(leaf))
        val top = OptionSpec(
            key = "top",
            type = OptionType.MULTI_SELECT,
            titleRes = 1,
            masterKey = "top_master",
            groupSpecs = listOf(group),
        )
        val section = HookSection(titleRes = 1, specs = listOf(top))

        val targets = buildSearchTargets(listOf(section), emptyList())

        assertEquals(SearchTarget.Section(section, "top"), targets["top"])
        assertEquals(SearchTarget.Section(section, "top"), targets["top_master"])
        assertEquals(SearchTarget.Section(section, "top"), targets["group"])
        assertEquals(SearchTarget.Section(section, "top"), targets["group_master"])
        assertEquals(SearchTarget.Section(section, "top"), targets["leaf"])
    }

    @Test
    fun directGroupSpecKeyWinsOverAnotherCardsMasterKeyAlias() {
        val owner = spec("owner", masterKey = "group_child")
        val ownerSection = HookSection(titleRes = 1, specs = listOf(owner))
        val combo = OptionSpec(
            key = "combo",
            type = OptionType.MULTI_SELECT,
            titleRes = 2,
            groupSpecs = listOf(spec("group_child")),
        )
        val comboSection = HookSection(titleRes = 2, specs = listOf(combo))

        val targets = buildSearchTargets(listOf(ownerSection, comboSection), emptyList())

        assertEquals(SearchTarget.Section(comboSection, "combo"), targets["group_child"])
        assertEquals(SearchTarget.Section(ownerSection, "owner"), targets["owner"])
    }

    @Test
    fun clearsRequestWhenCurrentAndContextActive() {
        // 当前请求且协程仍活跃（正常完成或用户手势打断滚动等内部取消）：清理请求。
        assertTrue(shouldClearSearchJumpRequest(isCurrentRequest = true, contextActive = true))
    }

    @Test
    fun keepsRequestWhenContextCancelledExternally() {
        // 当前请求但协程因组合生命周期被外部取消（contextActive=false）：保留请求与锚点供新效应重试。
        assertFalse(shouldClearSearchJumpRequest(isCurrentRequest = true, contextActive = false))
    }

    @Test
    fun doesNotClearReplacedRequestWhileActive() {
        // 请求已被新请求替换且协程活跃：不处理，避免误清空新请求。
        assertFalse(shouldClearSearchJumpRequest(isCurrentRequest = false, contextActive = true))
    }

    @Test
    fun doesNotClearReplacedRequestWhenCancelled() {
        // 请求已被替换且协程被外部取消：同样不处理。
        assertFalse(shouldClearSearchJumpRequest(isCurrentRequest = false, contextActive = false))
    }
}
