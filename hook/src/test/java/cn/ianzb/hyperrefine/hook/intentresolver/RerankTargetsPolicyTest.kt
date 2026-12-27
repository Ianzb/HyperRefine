package cn.ianzb.hyperrefine.hook.intentresolver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RerankTargetsPolicyTest {

    private data class Item(val name: String, val pkg: String?)

    private val packageOf: (Any) -> String? = { (it as? Item)?.pkg }

    private fun transform(
        items: List<Any?>,
        mode: String = IntentResolverKeys.RERANK_SIMPLE,
        strict: Boolean = false,
        rules: Map<String, Int> = emptyMap(),
    ): List<Any?>? = RerankTargetsPolicy.transform(items, mode, strict, rules, packageOf)

    private fun labels(items: List<Any?>?): List<String>? =
        items?.map { item -> (item as? Item)?.name ?: item.toString() }

    @Test
    fun disabledOrEmptyReturnsNull() {
        val items = listOf<Any?>(Item("a", "pkg.a"))
        val rules = mapOf("pkg.a" to 0)
        assertNull(transform(items, mode = IntentResolverKeys.RERANK_DISABLED, rules = rules))
        assertNull(transform(items, mode = "9", rules = rules))
        assertNull(transform(emptyList(), rules = rules))
        assertNull(transform(items, rules = rules))
    }

    @Test
    fun simpleSortIsStableAndKeepsUnconfiguredLast() {
        val a1 = Item("a1", "pkg.a")
        val b = Item("b", "pkg.b")
        val c1 = Item("c1", "pkg.c")
        val d = Item("d", "pkg.d")
        val a2 = Item("a2", "pkg.a")
        val c2 = Item("c2", "pkg.c")
        val items = listOf<Any?>(a1, b, c1, d, a2, c2)
        val rules = mapOf("pkg.b" to 0, "pkg.a" to 1)

        val result = transform(items, rules = rules)
        assertEquals(listOf("b", "a1", "a2", "c1", "d", "c2"), labels(result))
        assertSame(b, result!![0])
        assertSame(a1, result[1])
        assertSame(a2, result[2])

        val strictResult = transform(items, mode = IntentResolverKeys.RERANK_SIMPLE, strict = true, rules = rules)
        assertEquals(listOf("b", "a1", "c1", "d", "a2", "c2"), labels(strictResult))
    }

    @Test
    fun enhancedNonStrictBehavesLikeSimpleSort() {
        val a = Item("a", "pkg.a")
        val b = Item("b", "pkg.b")
        val c = Item("c", "pkg.c")
        val items = listOf<Any?>(a, b, c)
        val rules = mapOf("pkg.c" to 0, "pkg.a" to 1)
        assertEquals(
            listOf("c", "a", "b"),
            labels(transform(items, mode = IntentResolverKeys.RERANK_ENHANCED, strict = false, rules = rules)),
        )
    }

    @Test
    fun hidesConfiguredHiddenEntriesAndDropsNulls() {
        val a = Item("a", "pkg.a")
        val hidden1 = Item("hidden1", "pkg.hidden")
        val b = Item("b", "pkg.b")
        val hidden2 = Item("hidden2", "pkg.hidden2")
        val items = listOf<Any?>(a, null, hidden1, b, hidden2)
        val rules = mapOf("pkg.hidden" to -1, "pkg.hidden2" to -1, "pkg.b" to 0)
        assertEquals(listOf("b", "a"), labels(transform(items, rules = rules)))
    }

    @Test
    fun itemsWithoutExtractablePackageSortLast() {
        val unknown = Item("unknown", null)
        val nonItem: Any = "not-an-item"
        val a = Item("a", "pkg.a")
        val b = Item("b", "pkg.b")
        val items = listOf<Any?>(unknown, a, nonItem, b)
        val rules = mapOf("pkg.a" to 2, "pkg.b" to 1)

        val simple = transform(items, rules = rules)
        assertEquals(listOf("b", "a", "unknown", "not-an-item"), labels(simple))
        assertSame(unknown, simple!![2])
        assertSame(nonItem, simple[3])

        val strict = transform(items, mode = IntentResolverKeys.RERANK_ENHANCED, strict = true, rules = mapOf("pkg.a" to 0, "pkg.b" to 1))
        assertEquals(listOf("a", "b", "unknown", "not-an-item"), labels(strict))
        assertSame(unknown, strict!![2])
        assertSame(nonItem, strict[3])
    }

    @Test
    fun enhancedStrictPlacesAbsoluteSlotsAndFillsGaps() {
        val a = Item("a", "pkg.a")
        val b = Item("b", "pkg.b")
        val c = Item("c", "pkg.c")
        val d = Item("d", "pkg.d")
        val items = listOf<Any?>(a, b, c, d)
        val rules = mapOf("pkg.a" to 1, "pkg.c" to 3)

        val result = transform(items, mode = IntentResolverKeys.RERANK_ENHANCED, strict = true, rules = rules)
        assertEquals(listOf("b", "a", "d", "c"), labels(result))
        assertSame(b, result!![0])
        assertSame(a, result[1])
        assertSame(d, result[2])
        assertSame(c, result[3])
    }

    @Test
    fun enhancedStrictDuplicateIndexFirstWinsAndOverflowFloats() {
        val a = Item("a", "pkg.a")
        val b = Item("b", "pkg.b")
        val c = Item("c", "pkg.c")
        val d = Item("d", "pkg.d")
        val items = listOf<Any?>(a, b, c, d)
        val rules = mapOf("pkg.a" to 2, "pkg.b" to 2)

        val result = transform(items, mode = IntentResolverKeys.RERANK_ENHANCED, strict = true, rules = rules)
        assertEquals(listOf("b", "c", "a", "d"), labels(result))
        assertSame(a, result!![2])
    }

    @Test
    fun enhancedStrictDuplicatePackageOccurrencesFloat() {
        val a1 = Item("a1", "pkg.a")
        val a2 = Item("a2", "pkg.a")
        val b = Item("b", "pkg.b")
        val items = listOf<Any?>(a1, a2, b)
        val rules = mapOf("pkg.a" to 1)

        val result = transform(items, mode = IntentResolverKeys.RERANK_ENHANCED, strict = true, rules = rules)
        assertEquals(listOf("a2", "a1", "b"), labels(result))
        assertSame(a1, result!![1])
    }

    @Test
    fun enhancedStrictRemovesHiddenBeforeFillingSlots() {
        val hidden = Item("hidden", "pkg.hidden")
        val a = Item("a", "pkg.a")
        val b = Item("b", "pkg.b")
        val items = listOf<Any?>(hidden, a, b)
        val rules = mapOf("pkg.hidden" to -1, "pkg.a" to 1)

        assertEquals(
            listOf("b", "a"),
            labels(transform(items, mode = IntentResolverKeys.RERANK_ENHANCED, strict = true, rules = rules)),
        )
    }

    @Test
    fun unchangedListReturnsNull() {
        val a = Item("a", "pkg.a")
        val b = Item("b", "pkg.b")
        val items = listOf<Any?>(a, b)
        val rules = mapOf("pkg.a" to 0, "pkg.b" to 1)

        assertNull(transform(items, rules = rules))
        assertNull(transform(items, mode = IntentResolverKeys.RERANK_ENHANCED, strict = false, rules = rules))
        assertNull(transform(items, mode = IntentResolverKeys.RERANK_ENHANCED, strict = true, rules = rules))
        assertNull(transform(items, rules = emptyMap()))
    }

    @Test
    fun enhancedStrictSupportsHighAbsoluteIndexWithinRange() {
        val a = Item("a", "pkg.a")
        val b = Item("b", "pkg.b")
        val c = Item("c", "pkg.c")
        val items = listOf<Any?>(a, b, c)
        val rules = mapOf("pkg.a" to 100, "pkg.c" to 0)

        val result = transform(items, mode = IntentResolverKeys.RERANK_ENHANCED, strict = true, rules = rules)
        assertEquals(listOf("c", "b", "a"), labels(result))
        assertSame(c, result!![0])
        assertSame(b, result[1])
        assertSame(a, result[2])
    }

    @Test
    fun outOfRangeIndexIsTreatedAsUnconfigured() {
        val a = Item("a", "pkg.a")
        val b = Item("b", "pkg.b")
        val items = listOf<Any?>(a, b)
        // -2 既不会被隐藏，也不会固定到任何槽位。
        val rules = mapOf("pkg.a" to -2, "pkg.b" to -3)
        assertNull(transform(items, rules = rules))
        assertNull(transform(items, mode = IntentResolverKeys.RERANK_ENHANCED, strict = true, rules = rules))
    }

    @Test
    fun blocksRelocationOnlyInEnhancedMode() {
        assertFalse(RerankTargetsPolicy.shouldBlockRelocation(IntentResolverKeys.RERANK_DISABLED))
        assertFalse(RerankTargetsPolicy.shouldBlockRelocation(IntentResolverKeys.RERANK_SIMPLE))
        assertTrue(RerankTargetsPolicy.shouldBlockRelocation(IntentResolverKeys.RERANK_ENHANCED))
        assertFalse(RerankTargetsPolicy.shouldBlockRelocation("unknown"))
    }

    @Test
    fun modeHelpersNormalizeUnknownValues() {
        assertEquals(IntentResolverKeys.RERANK_DISABLED, RerankTargetsPolicy.parseMode(null))
        assertEquals(IntentResolverKeys.RERANK_DISABLED, RerankTargetsPolicy.parseMode("9"))
        assertEquals(IntentResolverKeys.RERANK_SIMPLE, RerankTargetsPolicy.parseMode(IntentResolverKeys.RERANK_SIMPLE))
        assertEquals(IntentResolverKeys.RERANK_ENHANCED, RerankTargetsPolicy.parseMode(IntentResolverKeys.RERANK_ENHANCED))
        assertTrue(RerankTargetsPolicy.isActive(IntentResolverKeys.RERANK_SIMPLE))
        assertTrue(RerankTargetsPolicy.isActive(IntentResolverKeys.RERANK_ENHANCED))
        assertFalse(RerankTargetsPolicy.isActive(IntentResolverKeys.RERANK_DISABLED))
    }
}
