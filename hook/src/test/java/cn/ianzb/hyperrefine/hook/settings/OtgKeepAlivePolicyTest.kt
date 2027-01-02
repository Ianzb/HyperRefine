package cn.ianzb.hyperrefine.hook.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class OtgKeepAlivePolicyTest {

    @Test
    fun refreshIntervalStaysBelowSystemTimeout() {
        assertTrue(OtgKeepAlivePolicy.CHECK_INTERVAL_MS < OtgKeepAlivePolicy.REFRESH_INTERVAL_MS)
        assertTrue(OtgKeepAlivePolicy.REFRESH_INTERVAL_MS < OtgKeepAlivePolicy.AUTO_OFF_TIMEOUT_MS)
    }

    @Test
    fun disabledOtgResetsBaselineAndNeverWrites() {
        val step = OtgKeepAlivePolicy.step(
            nowMs = 1_000_000L,
            lastRefreshMs = 500_000L,
            enabled = false,
        )
        assertFalse(step.shouldWrite)
        assertEquals(0L, step.nextLastRefreshMs)
    }

    @Test
    fun firstEnabledObservationWritesAndStartsBaseline() {
        val step = OtgKeepAlivePolicy.step(nowMs = 1_000_000L, lastRefreshMs = 0L, enabled = true)
        assertTrue(step.shouldWrite)
        assertEquals(1_000_000L, step.nextLastRefreshMs)
    }

    @Test
    fun waitsUntilRefreshIntervalBeforeNextWrite() {
        val baseline = 1_000_000L
        val beforeDue = OtgKeepAlivePolicy.step(
            nowMs = baseline + OtgKeepAlivePolicy.REFRESH_INTERVAL_MS - 1,
            lastRefreshMs = baseline,
            enabled = true,
        )
        assertFalse(beforeDue.shouldWrite)
        assertEquals(baseline, beforeDue.nextLastRefreshMs)

        val due = OtgKeepAlivePolicy.step(
            nowMs = baseline + OtgKeepAlivePolicy.REFRESH_INTERVAL_MS,
            lastRefreshMs = baseline,
            enabled = true,
        )
        assertTrue(due.shouldWrite)
        assertEquals(baseline + OtgKeepAlivePolicy.REFRESH_INTERVAL_MS, due.nextLastRefreshMs)
    }

    @Test
    fun clockRollbackRebaselinesInsteadOfSkippingRefresh() {
        val step = OtgKeepAlivePolicy.step(nowMs = 900L, lastRefreshMs = 1_000L, enabled = true)
        assertTrue(step.shouldWrite)
        assertEquals(900L, step.nextLastRefreshMs)
    }

    @Test
    fun nodeLookupRequiresExistingWritableNode() {
        val dir = Files.createTempDirectory("hyperrefine-otg-node").toFile()
        try {
            val missing = File(dir, "missing")
            assertNull(OtgKeepAliveNode.findToggleNode(listOf(missing)))

            val node = File(dir, "cc_toggle").apply { writeText("0\n") }
            assertSame(node, OtgKeepAliveNode.findToggleNode(listOf(missing, node)))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun refreshDoesNotReenableOrCreateNode() {
        val dir = Files.createTempDirectory("hyperrefine-otg-refresh").toFile()
        try {
            val node = File(dir, "cc_toggle")
            assertTrue(runCatching { OtgKeepAliveNode.writeEnabled(node) }.isFailure)
            assertFalse(node.exists())
            node.writeText("0")
            assertFalse(OtgKeepAliveNode.writeEnabled(node))
            assertEquals("0", node.readText())
            File(dir, "otg_ui_support").mkdir()
            assertFalse(OtgKeepAliveNode.isOtgSupported(node))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun supportNodeRulesAndReadWriteRoundTrip() {
        val dir = Files.createTempDirectory("hyperrefine-otg-support").toFile()
        try {
            val node = File(dir, "cc_toggle").apply { writeText("0\n") }
            assertTrue(OtgKeepAliveNode.isOtgSupported(node))
            assertFalse(OtgKeepAliveNode.readEnabled(node))

            File(dir, "otg_ui_support").writeText("0\n")
            assertFalse(OtgKeepAliveNode.isOtgSupported(node))

            File(dir, "otg_ui_support").writeText("1\n")
            node.writeText("1\n")
            assertTrue(OtgKeepAliveNode.isOtgSupported(node))
            assertTrue(OtgKeepAliveNode.readEnabled(node))

            OtgKeepAliveNode.writeEnabled(node)
            assertEquals("1", node.readText())
        } finally {
            dir.deleteRecursively()
        }
    }
}
