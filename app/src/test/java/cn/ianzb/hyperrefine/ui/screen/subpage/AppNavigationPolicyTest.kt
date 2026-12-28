package cn.ianzb.hyperrefine.ui.screen.subpage

import cn.ianzb.hyperrefine.ui.component.pref.normalizeSearchTarget
import cn.ianzb.hyperrefine.ui.screen.features.FeatureCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import top.yukonga.miuix.kmp.nav.core.NavBackStack
import top.yukonga.miuix.kmp.nav.core.navBackStackOf
import kotlin.random.Random

class AppNavigationPolicyTest {

    private val pageIds = FeatureCatalog.pages.map { it.id }.filter { it != FeatureCatalog.SB_ICON_DETAIL_ID }
    private val pageA = pageIds[0]
    private val pageB = pageIds[1]
    private val pageC = pageIds[2]
    private val pageD = pageIds[3]

    private fun route(
        pageId: String,
        searchTarget: String? = null,
        argument: String? = null,
    ) = AppPageRoute.SubPage(AppSubPage(pageId), searchTarget, argument)

    private fun contentKeys(stack: NavBackStack): List<Any> =
        stack.map { if (it is AppPageRoute.SubPage) it.entryKey() else it }

    private enum class ReconcileKind { NONE, PUSH, MULTI_PUSH, POP, MULTI_POP, REPLACE, REPLACE_ALL }

    private fun reconcileKind(oldKeys: List<Any>, newKeys: List<Any>): ReconcileKind {
        val limit = minOf(oldKeys.size, newKeys.size)
        var common = 0
        while (common < limit && oldKeys[common] == newKeys[common]) common++
        val removed = oldKeys.size - common
        val added = newKeys.size - common
        return when {
            removed == 0 && added == 0 -> ReconcileKind.NONE
            removed == 0 && added == 1 -> ReconcileKind.PUSH
            removed == 0 -> ReconcileKind.MULTI_PUSH
            added == 0 && removed == 1 -> ReconcileKind.POP
            added == 0 -> ReconcileKind.MULTI_POP
            common == newKeys.size - 1 && removed == 1 && added == 1 -> ReconcileKind.REPLACE
            else -> ReconcileKind.REPLACE_ALL
        }
    }

    private fun assertContentKeyInvariants(stack: NavBackStack) {
        assertTrue(stack.isNotEmpty())
        assertSame(AppPageRoute.Main, stack.first())
        assertEquals(1, stack.count { it == AppPageRoute.Main })
        val keys = contentKeys(stack)
        assertEquals(keys.size, keys.toSet().size)
        val saveableNames = keys.map { it.toString() }
        assertEquals(saveableNames.size, saveableNames.toSet().size)
        stack.subPagesOfStack().forEach { sub ->
            assertTrue(AppSubPage.isKnown(sub.page.id))
            assertEquals(normalizeSearchTarget(sub.searchTarget), sub.searchTarget)
        }
    }

    @Test
    fun normalParentChildPushAndPopReturnsExactSourceInstance() {
        val source = route(pageA)
        val target = route(pageB)
        val current = listOf(source)

        val pushed = pushAppSubPage(current, target)
        assertEquals(2, pushed.size)
        assertSame(source, pushed[0])
        assertEquals(target, pushed[1])

        val popped = popAppSubPage(pushed)
        assertEquals(1, popped.size)
        assertSame(source, popped[0])
        assertTrue(popAppSubPage(popped).isEmpty())
        assertTrue(popAppSubPage(emptyList()).isEmpty())
    }

    @Test
    fun crossCategoryJumpNeverInsertsParentChainOrDropsVisitHistory() {
        val cc = route("feature_control_center")
        val glass = route("feature_glass")
        val ccRadius = route("feature_cc_radius")
        val glassParent = FeatureCatalog["feature_glass"]!!.parentId
        assertEquals("feature_system_ui_root", glassParent)

        var list = listOf(cc)
        list = pushAppSubPage(list, glass)
        assertEquals(listOf(cc, glass), list)
        list = pushAppSubPage(list, ccRadius)
        assertEquals(listOf(cc, glass, ccRadius), list)
        assertTrue(list.none { it.page.id == glassParent })

        list = popRetainingReferences(list)
        assertEquals(listOf(cc, glass), list)
        list = popRetainingReferences(list)
        assertEquals(listOf(cc), list)
        assertSame(cc, list.single())
    }

    private fun popRetainingReferences(current: List<AppPageRoute.SubPage>): List<AppPageRoute.SubPage> {
        val popped = popAppSubPage(current)
        assertEquals(current.dropLast(1), popped)
        popped.forEachIndexed { index, item -> assertSame(current[index], item) }
        return popped
    }

    @Test
    fun multiLevelCrossCategoryJumpsReverseExactRealVisitOrder() {
        val sequence = listOf(pageA, pageC, pageB, pageD, pageIds[4], pageIds[5]).map { route(it) }
        var list = emptyList<AppPageRoute.SubPage>()
        sequence.forEach { next ->
            val before = list
            list = pushAppSubPage(list, next)
            assertEquals(before.size + 1, list.size)
            assertEquals(before, list.dropLast(1))
            before.forEachIndexed { index, item -> assertSame(item, list[index]) }
        }
        for (index in sequence.indices.reversed()) {
            assertEquals(sequence[index], list.last())
            list = popRetainingReferences(list)
            assertEquals(sequence.take(index), list)
        }
    }

    @Test
    fun repeatClickOnTopWithoutNewSearchTargetKeepsStackAndHighlightUnchanged() {
        val top = route(pageA, searchTarget = "highlighted_key")
        val current = listOf(route(pageB), top)

        val sameTarget = pushAppSubPage(current, route(pageA, searchTarget = "highlighted_key"))
        assertSame(current, sameTarget)

        val nullTarget = pushAppSubPage(current, route(pageA, searchTarget = null))
        assertSame(current, nullTarget)

        val blankTarget = pushAppSubPage(current, route(pageA, searchTarget = "  \t"))
        assertSame(current, blankTarget)
        assertEquals("highlighted_key", nullTarget.last().searchTarget)
    }

    @Test
    fun topWithNewSearchTargetUpdatesInPlaceOnStackWithoutLayerChange() {
        val top = route(pageA, searchTarget = "old_target")
        val stack = navBackStackOf(AppPageRoute.Main, route(pageB), top)
        val keysBefore = contentKeys(stack)

        applyAppSubPagePush(stack, route(pageA, searchTarget = "new_target"))
        assertEquals(3, stack.size)
        assertEquals(ReconcileKind.NONE, reconcileKind(keysBefore, contentKeys(stack)))
        val updatedTop = stack.last() as AppPageRoute.SubPage
        assertEquals("new_target", updatedTop.searchTarget)
        assertEquals(top.entryKey(), updatedTop.entryKey())

        applyAppSubPagePush(stack, route(pageA, searchTarget = null))
        assertEquals("new_target", (stack.last() as AppPageRoute.SubPage).searchTarget)
    }

    @Test
    fun existingInStackPopsAboveAndReusesOriginalRouteWithoutHighlightFlash() {
        val a = route(pageA, searchTarget = null)
        val b = route(pageB, searchTarget = "b_focus")
        val c = route(pageC)
        val current = listOf(a, b, c)

        val toA = pushAppSubPage(current, route(pageA, searchTarget = null))
        assertEquals(1, toA.size)
        assertSame(a, toA.single())

        // 复用已在栈内的非栈顶页面且未携带新目标时，清除旧定位目标，避免返回重放定位与闪烁。
        val toBNull = pushAppSubPage(current, route(pageB, searchTarget = null))
        assertEquals(2, toBNull.size)
        assertSame(a, toBNull.first())
        assertEquals(b.entryKey(), toBNull.last().entryKey())
        assertNull(toBNull.last().searchTarget)
        assertEquals("b_focus", b.searchTarget)

        // 显式携带相同目标仍原地更新该实例（结果等价，目标保留）。
        val toBExplicitSame = pushAppSubPage(current, route(pageB, searchTarget = "b_focus"))
        assertEquals(2, toBExplicitSame.size)
        assertEquals(b, toBExplicitSame.last())

        val toBNewTarget = pushAppSubPage(current, route(pageB, searchTarget = "b_new_focus"))
        assertEquals(2, toBNewTarget.size)
        assertSame(a, toBNewTarget.first())
        assertEquals("b_new_focus", toBNewTarget.last().searchTarget)
        assertEquals(b.entryKey(), toBNewTarget.last().entryKey())
    }

    @Test
    fun searchTargetIsConsumedOnceWhenLeavingOrReturningToPage() {
        // A(k) → B：离开 A 时清除其定位目标；pop 回 A 后不再携带旧目标。
        val onA = pushAppSubPage(emptyList(), route(pageA, searchTarget = "target_a"))
        assertEquals("target_a", onA.single().searchTarget)
        val onB = pushAppSubPage(onA, route(pageB))
        assertEquals(listOf(route(pageA), route(pageB)), onB)
        val backToA = popAppSubPage(onB)
        assertEquals(listOf(route(pageA)), backToA)
        assertNull(backToA.single().searchTarget)

        // A(k) → B → C → 回到 A（multi-pop）同样不残留旧目标。
        val stacked = pushAppSubPage(pushAppSubPage(onB, route(pageC)), route(pageA))
        assertEquals(listOf(route(pageA)), stacked)
        assertNull(stacked.single().searchTarget)
    }

    @Test
    fun applyPopToExistingProducesPurePopOrMultiPopContentKeyChange() {
        val stack = navBackStackOf(
            AppPageRoute.Main,
            route(pageA),
            route(pageB),
            route(pageC),
        )
        val beforeMulti = contentKeys(stack)
        applyAppSubPagePush(stack, route(pageA))
        assertEquals(2, stack.size)
        assertEquals(ReconcileKind.MULTI_POP, reconcileKind(beforeMulti, contentKeys(stack)))

        val singleStack = navBackStackOf(AppPageRoute.Main, route(pageA), route(pageB))
        val beforeSingle = contentKeys(singleStack)
        applyAppSubPagePop(singleStack)
        assertEquals(ReconcileKind.POP, reconcileKind(beforeSingle, contentKeys(singleStack)))

        val singleBackStack = navBackStackOf(AppPageRoute.Main, route(pageA), route(pageB))
        val beforeJump = contentKeys(singleBackStack)
        applyAppSubPagePush(singleBackStack, route(pageA))
        assertEquals(ReconcileKind.POP, reconcileKind(beforeJump, contentKeys(singleBackStack)))
    }

    @Test
    fun iconDetailIdentityIncludesArgumentAndDistinctIconsCoexist() {
        val sbRoot = route("feature_statusbar")
        val wifi = route(FeatureCatalog.SB_ICON_DETAIL_ID, searchTarget = null, argument = "wifi")
        val mobile = route(FeatureCatalog.SB_ICON_DETAIL_ID, searchTarget = null, argument = "mobile")
        val clock = route(FeatureCatalog.SB_ICON_DETAIL_ID, searchTarget = null, argument = "clock")
        assertNotEquals(wifi.entryKey(), mobile.entryKey())

        var list = listOf(sbRoot)
        list = pushAppSubPage(list, wifi)
        val storedWifi = list.last()
        list = pushAppSubPage(list, mobile)
        list = pushAppSubPage(list, clock)
        assertEquals(4, list.size)
        assertNull(list[1].searchTarget)

        list = pushAppSubPage(list, route(FeatureCatalog.SB_ICON_DETAIL_ID, searchTarget = null, argument = "wifi"))
        assertEquals(2, list.size)
        assertSame(storedWifi, list.last())
        assertEquals(wifi, list.last())

        val encoded = encodeAppSubPageRoute(clock)
        assertEquals(clock, decodeAppSubPageRoute(encoded))
    }

    @Test
    fun rootIsNeverRemovedByPolicyOperationsOnBackStack() {
        val rootOnly = navBackStackOf(AppPageRoute.Main)
        repeat(3) { applyAppSubPagePop(rootOnly) }
        assertEquals(1, rootOnly.size)
        assertSame(AppPageRoute.Main, rootOnly.single())

        applyAppSubPagePush(rootOnly, route(pageA))
        applyAppSubPages(rootOnly, emptyList())
        assertEquals(listOf(AppPageRoute.Main), rootOnly.toList())
    }

    @Test
    fun unknownPagesAndBlankTargetsAreHandledSafely() {
        val current = listOf(route(pageA))
        assertSame(current, pushAppSubPage(current, route("not_a_real_page")))
        assertEquals(route(pageA, searchTarget = null), pushAppSubPage(emptyList(), route(pageA, searchTarget = " ")).single())
    }

    @Test
    fun canonicalHistoryRestorationDeduplicatesAndFiltersUnknownRoutes() {
        val encoded = listOf(
            encodeAppSubPageRoute(route(pageA, searchTarget = "k1")),
            encodeAppSubPageRoute(route(pageB)),
            encodeAppSubPageRoute(route(pageC, searchTarget = "  ")),
            encodeAppSubPageRoute(route(pageA, searchTarget = "k1")),
            encodeAppSubPageRoute(route(pageB)),
            encodeAppSubPageRoute(route(pageA, searchTarget = "k2")),
            "unknown_page||",
            "malformed",
            encodeAppSubPageRoute(route(pageD)),
        )
        val restored = canonicalAppSubPageHistory(encoded.mapNotNull(::decodeAppSubPageRoute))

        assertEquals(
            listOf(route(pageA, searchTarget = null), route(pageD)),
            restored,
        )
        assertEquals(restored.map { it.entryKey() }.toSet().size, restored.size)
    }

    @Test
    fun specialPagesRoundTripThroughEncodeDecodeAndStackPolicy() {
        for (special in listOf(AppSubPage.Scope, AppSubPage.SafeMode, AppSubPage.Licenses)) {
            assertTrue(AppSubPage.isKnown(special.id))
            assertTrue(special.standaloneActivity != null)
            val route = AppPageRoute.SubPage(special)
            assertEquals(route, decodeAppSubPageRoute(encodeAppSubPageRoute(route)))
            val pushed = pushAppSubPage(listOf(route(pageA)), route)
            assertEquals(2, pushed.size)
            assertSame(pushed.first(), popAppSubPage(pushed).single())
        }
    }

    @Test
    fun randomizedSequencesAlwaysPreserveRootUniqueKeysAndPureReconcileKinds() {
        val random = Random(20261221)
        val pool = pageIds.take(8)
        val stack = navBackStackOf(AppPageRoute.Main)

        repeat(3_000) {
            val keysBefore = contentKeys(stack)
            when (random.nextInt(5)) {
                0, 1 -> {
                    val id = pool.random(random)
                    val argument = if (id == pageIds[0] && random.nextBoolean()) "wifi" else null
                    val target = if (random.nextInt(3) == 0) "key_${random.nextInt(4)}" else null
                    applyAppSubPagePush(stack, route(id, target, argument))
                }
                2, 3 -> applyAppSubPagePop(stack)
                4 -> if (random.nextInt(12) == 0) applyAppSubPages(stack, emptyList())
            }

            assertContentKeyInvariants(stack)
            val kind = reconcileKind(keysBefore, contentKeys(stack))
            assertTrue(
                "operation produced non-prefix transition $kind: $keysBefore -> ${contentKeys(stack)}",
                kind != ReconcileKind.REPLACE && kind != ReconcileKind.REPLACE_ALL &&
                    kind != ReconcileKind.MULTI_PUSH,
            )
        }
    }
}
