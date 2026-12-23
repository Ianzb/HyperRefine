package cn.ianzb.hyperrefine.hook.powerkeeper

import java.util.Arrays
import java.util.Collections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerKeeperGmsDozePolicyTest {

    private val gms = "com.google.android.gms"

    @Test
    fun gmsWhitelistMergeDoesNotMutateFixedOrUnmodifiableLists() {
        val fixed = Arrays.asList("com.a", "com.b")
        val mergedFixed = PowerKeeperGmsDozePolicy.mergeWhitelist(fixed, gms)
        assertEquals(listOf("com.a", "com.b", gms), mergedFixed)
        assertEquals(listOf("com.a", "com.b"), fixed)

        val unmodifiable = Collections.unmodifiableList(listOf("com.c", gms))
        val mergedUnmod = PowerKeeperGmsDozePolicy.mergeWhitelist(unmodifiable, gms)
        assertNotSame(unmodifiable, mergedUnmod)
        assertEquals(listOf("com.c", gms), mergedUnmod)

        // 含 null 元素的宿主原列表安全复制且不重复追加 GMS。
        val withNull = Arrays.asList(null, "com.d")
        val mergedNull = PowerKeeperGmsDozePolicy.mergeWhitelist(withNull, gms)
        assertEquals(3, mergedNull.size)
        assertTrue(mergedNull.contains(null))
        assertTrue(mergedNull.contains(gms))
    }

    @Test
    fun gmsWhitelistMergeNullAndIdempotence() {
        val fromNull = PowerKeeperGmsDozePolicy.mergeWhitelist(null, gms)
        assertEquals(listOf(gms), fromNull)

        val twice = PowerKeeperGmsDozePolicy.mergeWhitelist(fromNull, gms)
        assertEquals(1, twice.count { it == gms })

        val blankTarget = PowerKeeperGmsDozePolicy.mergeWhitelist(listOf("com.x"), "  ")
        assertEquals(listOf("com.x"), blankTarget)
        assertEquals(emptyList<Any?>(), PowerKeeperGmsDozePolicy.mergeWhitelist(emptyList<String>(), ""))
        assertFalse(PowerKeeperGmsDozePolicy.mergeWhitelist(null, "").contains(gms))
    }
}
