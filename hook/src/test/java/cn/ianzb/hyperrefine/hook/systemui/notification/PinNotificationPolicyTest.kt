package cn.ianzb.hyperrefine.hook.systemui.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinNotificationPolicyTest {

    private fun info(
        tail: Boolean = false,
        warning: Boolean = false,
        focus: Boolean = false,
        priority: Int = Int.MAX_VALUE,
    ) = PinEntryInfo(tail, warning, focus, priority)

    private data class Timed(val info: PinEntryInfo, val time: Int)

    private fun sign(value: Int): Int =
        if (value < 0) -1 else if (value > 0) 1 else 0

    private fun rankKey(entry: PinEntryInfo): List<Int> = listOf(
        if (entry.isShowAtTail) 1 else 0,
        if (entry.isSystemWarning) 0 else 1,
        if (entry.isFocus) 0 else 1,
        entry.pinnedPriority,
    )

    /** 反编译 `miuiRankingComparator` 的行为（参数为通知条目，sbn 非空）。 */
    private fun nativeCompare(a: PinEntryInfo, b: PinEntryInfo): Int {
        val warningOrFocusA = a.isSystemWarning || a.isFocus
        val warningOrFocusB = b.isSystemWarning || b.isFocus
        return when {
            a.isShowAtTail == b.isShowAtTail -> when {
                warningOrFocusA == warningOrFocusB -> 0
                warningOrFocusA -> -1
                else -> 1
            }
            b.isShowAtTail -> -1
            else -> 1
        }
    }

    /** 覆盖尾部 / 警告 / 焦点 / 置顶档 / 未置顶哨兵的全部 48 种代表性组合。 */
    private fun allEntries(): List<PinEntryInfo> {
        val priorities = listOf(
            0,
            PinNotificationPolicy.MAX_PINNED_PRIORITY,
            PinNotificationPolicy.UNPINNED_PRIORITY,
        )
        val entries = ArrayList<PinEntryInfo>(48)
        for (tail in listOf(false, true)) {
            for (warning in listOf(false, true)) {
                for (focus in listOf(false, true)) {
                    for (priority in priorities) {
                        entries += PinEntryInfo(tail, warning, focus, priority)
                    }
                }
            }
        }
        return entries
    }

    /** 穷举自反、反对称、传递（弱序公理）。 */
    private fun <T> assertWeakOrder(items: List<T>, label: String, compare: (T, T) -> Int) {
        val n = items.size
        val results = Array(n) { i -> IntArray(n) { j -> compare(items[i], items[j]) } }
        for (i in 0 until n) {
            assertEquals("$label reflexivity i=$i", 0, sign(results[i][i]))
            for (j in 0 until n) {
                assertEquals(
                    "$label antisymmetry i=$i j=$j",
                    -sign(results[i][j]),
                    sign(results[j][i]),
                )
            }
        }
        for (i in 0 until n) {
            for (j in 0 until n) {
                if (results[i][j] > 0) continue
                for (k in 0 until n) {
                    if (results[j][k] <= 0 && results[i][k] > 0) {
                        assertTrue(
                            "$label transitivity i=$i j=$j k=$k got ${results[i][k]}",
                            false,
                        )
                    }
                }
            }
        }
    }

    /**
     * 模拟真实链路：原生比较器 → 策略（键相同回退原生） → 原生链的时间兜底（新通知在前）。
     * 原生对同键必返回 0，因此该组合比较器应满足弱序公理。
     */
    private fun emulatedHookChain(a: Timed, b: Timed): Int {
        val native = nativeCompare(a.info, b.info)
        val ordered = PinNotificationPolicy.compare(a.info, b.info, native)
        if (ordered != 0) return ordered
        return b.time.compareTo(a.time)
    }

    @Test
    fun defaults_areNeutralUnpinned() {
        val default = PinEntryInfo()
        assertEquals(false, default.isShowAtTail)
        assertEquals(false, default.isSystemWarning)
        assertEquals(false, default.isFocus)
        assertEquals(PinNotificationPolicy.UNPINNED_PRIORITY, default.pinnedPriority)
        assertEquals(PinEntryInfo.DEFAULT, default)
        assertEquals(17, PinNotificationPolicy.compare(default, PinEntryInfo(), 17))
    }

    @Test
    fun tailAlwaysSortedLast() {
        val tail = info(tail = true, warning = true, focus = true, priority = 0)
        val normal = info(tail = false, warning = false, focus = false, priority = 100)
        assertTrue(PinNotificationPolicy.compare(normal, tail, 99) < 0)
        assertTrue(PinNotificationPolicy.compare(tail, normal, -99) > 0)
        // tail differs wins over warning/focus/pinned priority
        assertTrue(
            PinNotificationPolicy.compare(
                info(tail = true, warning = false),
                info(tail = false, warning = true),
                0,
            ) > 0,
        )
    }

    @Test
    fun systemWarningComesBeforeFocusAndPinned() {
        val warning = info(warning = true, priority = 10)
        val focus = info(focus = true, priority = 5)
        assertTrue(PinNotificationPolicy.compare(warning, focus, 1) < 0)
        assertTrue(PinNotificationPolicy.compare(focus, warning, -1) > 0)
        // same warning status -> focus decides
        assertTrue(
            PinNotificationPolicy.compare(
                info(warning = true, focus = true, priority = 50),
                info(warning = true, focus = false, priority = 0),
                5,
            ) < 0,
        )
    }

    @Test
    fun focusComesBeforePinnedPriority() {
        val focus = info(focus = true, priority = 100)
        val plainPinned = info(focus = false, priority = 0)
        assertTrue(PinNotificationPolicy.compare(focus, plainPinned, 12) < 0)
        assertTrue(PinNotificationPolicy.compare(plainPinned, focus, -12) > 0)
    }

    @Test
    fun pinnedPriorityOrdersOnlyWithinEqualTiers() {
        val higher = info(priority = 10)
        val lower = info(priority = 20)
        assertTrue(PinNotificationPolicy.compare(higher, lower, 7) < 0)
        assertTrue(PinNotificationPolicy.compare(lower, higher, -7) > 0)
        // unpinned has MAX priority and comes after pinned
        assertTrue(PinNotificationPolicy.compare(higher, PinEntryInfo(), 3) < 0)
        // pinned priority does not override higher-tier differences
        assertTrue(
            PinNotificationPolicy.compare(
                info(tail = false, priority = 1000),
                info(tail = true, priority = 0),
                1,
            ) < 0,
        )
        assertTrue(
            PinNotificationPolicy.compare(
                info(warning = true, priority = 0),
                info(warning = false, priority = 1000),
                1,
            ) < 0,
        )
        assertTrue(
            PinNotificationPolicy.compare(
                info(focus = true, priority = 0),
                info(focus = false, priority = 1000),
                1,
            ) < 0,
        )
    }

    @Test
    fun tieFallsBackToOriginalComparatorResult() {
        val a = info(warning = true, focus = true, priority = 10)
        val b = info(warning = true, focus = true, priority = 10)
        assertEquals(0, PinNotificationPolicy.compare(a, b, 0))
        assertEquals(42, PinNotificationPolicy.compare(a, b, 42))
        assertEquals(-123, PinNotificationPolicy.compare(a, b, -123))
        // distinct packages with same pinned priority also keep native order
        assertEquals(9, PinNotificationPolicy.compare(info(priority = 5), info(priority = 5), 9))
    }

    @Test
    fun equalKeysOnlyFallBackToOriginalResult() {
        val entries = allEntries()
        for (a in entries) {
            for (b in entries) {
                val sameKey = rankKey(a) == rankKey(b)
                val positive = PinNotificationPolicy.compare(a, b, 99)
                val negative = PinNotificationPolicy.compare(a, b, -99)
                val zero = PinNotificationPolicy.compare(a, b, 0)
                if (sameKey) {
                    assertEquals("a=$a b=$b", 99, positive)
                    assertEquals("a=$a b=$b", -99, negative)
                    assertEquals("a=$a b=$b", 0, zero)
                } else {
                    assertEquals("a=$a b=$b", positive, negative)
                    assertEquals("a=$a b=$b", positive, zero)
                    assertEquals(
                        "a=$a b=$b",
                        -sign(PinNotificationPolicy.compare(b, a, 0)),
                        sign(positive),
                    )
                }
            }
        }
    }

    @Test
    fun policyAlwaysApplied_isTotalPreorderWithZeroAndWithTieBreak() {
        val entries = allEntries()
        assertWeakOrder(entries, "zero-original") { a, b -> PinNotificationPolicy.compare(a, b, 0) }
        val timed = entries.mapIndexed { index, entry -> Timed(entry, index) }
        assertWeakOrder(timed, "arbitrary-tie-break") { a, b ->
            PinNotificationPolicy.compare(a.info, b.info, a.time.compareTo(b.time))
        }
        assertWeakOrder(timed, "native-plus-entry-time") { a, b -> emulatedHookChain(a, b) }
    }

    @Test
    fun nativeComparatorAgreesOnDecisivePairsAndReturnsZeroOnEqualKeys() {
        val entries = allEntries()
        for (a in entries) {
            for (b in entries) {
                val native = nativeCompare(a, b)
                if (native != 0) {
                    assertEquals(
                        "a=$a b=$b native=$native",
                        sign(native),
                        sign(PinNotificationPolicy.compare(a, b, native)),
                    )
                }
                if (a.isShowAtTail == b.isShowAtTail &&
                    a.isSystemWarning == b.isSystemWarning &&
                    a.isFocus == b.isFocus
                ) {
                    // 同档（仅优先级不同或完全同键）时原生必返回 0，交给时间兜底。
                    assertEquals("a=$a b=$b", 0, native)
                }
            }
        }
    }

    @Test
    fun mixedPinnedAndUnpinnedTripleHasNoTransitivityCycle() {
        // 旧实现只在单侧命中置顶规则时调用策略：未置顶/未置顶对回退原生（0 → 时间兜底），
        // 可构成 置顶焦点 < 未置顶焦点 < 未置顶警告 < 置顶焦点 的环。
        val pinnedFocus = Timed(info(focus = true, priority = 0), time = 1)
        val unpinnedWarning = Timed(info(warning = true), time = 2)
        val unpinnedFocus = Timed(info(focus = true), time = 3)
        val items = listOf(pinnedFocus, unpinnedWarning, unpinnedFocus)
        assertWeakOrder(items, "mixed") { a, b -> emulatedHookChain(a, b) }

        // 未置顶的警告/焦点对即使原生返回 0（时间会把焦点排前），也必须由策略给出确定顺序。
        assertEquals(-1, PinNotificationPolicy.compare(unpinnedWarning.info, unpinnedFocus.info, 0))
        assertEquals(1, PinNotificationPolicy.compare(unpinnedFocus.info, unpinnedWarning.info, 0))
        // 置顶焦点按优先级靠前，未置顶警告仍排在置顶焦点之前。
        assertEquals(-1, PinNotificationPolicy.compare(pinnedFocus.info, unpinnedFocus.info, 0))
        assertEquals(-1, PinNotificationPolicy.compare(unpinnedWarning.info, pinnedFocus.info, 0))
    }

    @Test
    fun normalizeRulePriority_clampsUnpinnedSentinel() {
        assertEquals(
            PinNotificationPolicy.MAX_PINNED_PRIORITY,
            PinNotificationPolicy.normalizeRulePriority(Int.MAX_VALUE),
        )
        assertEquals(
            PinNotificationPolicy.MAX_PINNED_PRIORITY,
            PinNotificationPolicy.normalizeRulePriority(PinNotificationPolicy.MAX_PINNED_PRIORITY),
        )
        assertEquals(0, PinNotificationPolicy.normalizeRulePriority(0))
        assertEquals(17, PinNotificationPolicy.normalizeRulePriority(17))
        assertTrue(
            PinNotificationPolicy.normalizeRulePriority(Int.MAX_VALUE) <
                PinNotificationPolicy.UNPINNED_PRIORITY,
        )
        // 配置成 Int.MAX_VALUE 的规则归一化后仍排在未置顶条目之前。
        val pinnedMax = info(priority = PinNotificationPolicy.normalizeRulePriority(Int.MAX_VALUE))
        assertTrue(PinNotificationPolicy.compare(pinnedMax, PinEntryInfo(), 0) < 0)
        assertTrue(PinNotificationPolicy.compare(PinEntryInfo(), pinnedMax, 0) > 0)
    }
}
