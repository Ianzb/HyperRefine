package cn.ianzb.hyperrefine.ui.screen.features

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppInstallCachePolicyTest {

    @Test
    fun refreshDuringInFlightIsQueuedInsteadOfDropped() {
        val tracker = InstallRefreshTracker()
        assertTrue(tracker.onRequest("com.a"))
        assertFalse(tracker.onRequest("com.a"))
        assertFalse("duplicate initial request must not queue extra refresh", tracker.hasPendingRefresh("com.a"))

        assertFalse(tracker.onRefresh("com.a"))
        assertTrue(tracker.hasPendingRefresh("com.a"))

        assertTrue("completion with pending refresh must requeue immediately", tracker.onComplete("com.a"))
        assertTrue("inFlight slot must stay claimed across requeue", tracker.isInFlight("com.a"))
        assertFalse(tracker.hasPendingRefresh("com.a"))

        assertFalse("follow-up run with no new refresh finishes cleanly", tracker.onComplete("com.a"))
        assertFalse(tracker.isInFlight("com.a"))
    }

    @Test
    fun repeatedRefreshesDuringRunCollapseToSingleFollowUpAndChainFurtherRefreshes() {
        val tracker = InstallRefreshTracker()
        assertTrue(tracker.onRefresh("com.a"))
        repeat(5) { assertFalse(tracker.onRefresh("com.a")) }
        assertTrue(tracker.onComplete("com.a"))

        assertFalse(tracker.onRefresh("com.a"))
        assertTrue(tracker.onComplete("com.a"))
        assertTrue(tracker.isInFlight("com.a"))

        assertFalse(tracker.onComplete("com.a"))
        assertFalse(tracker.isInFlight("com.a"))
        assertFalse(tracker.hasPendingRefresh("com.a"))
    }

    @Test
    fun blankAndUnknownCompletionsAreSafe() {
        val tracker = InstallRefreshTracker()
        assertFalse(tracker.onRequest(""))
        assertFalse(tracker.onRefresh(" "))
        assertFalse(tracker.onComplete("unknown"))
        assertFalse(tracker.isInFlight(""))
    }

    @Test
    fun concurrentRefreshesDuringExecutionAreEventuallyRun() {
        val tracker = InstallRefreshTracker()
        val tasks = java.util.concurrent.LinkedBlockingQueue<Unit>()
        val producersDone = CountDownLatch(3)
        val start = CountDownLatch(1)
        val runs = AtomicInteger(0)

        val worker = Thread {
            while (true) {
                val token = tasks.poll(50, TimeUnit.MILLISECONDS)
                if (token != null) {
                    runs.incrementAndGet()
                    Thread.yield()
                    if (tracker.onComplete("com.a")) tasks.add(Unit)
                } else if (producersDone.count == 0L) {
                    break
                }
            }
        }

        val pool = Executors.newFixedThreadPool(3)
        repeat(3) {
            pool.execute {
                start.await()
                repeat(80) {
                    if (tracker.onRefresh("com.a")) tasks.add(Unit)
                    Thread.yield()
                }
                producersDone.countDown()
            }
        }
        worker.start()
        start.countDown()
        assertTrue("producers must finish within timeout", producersDone.await(5, TimeUnit.SECONDS))
        worker.join(5000)
        pool.shutdownNow()
        assertFalse("worker must drain and exit within timeout", worker.isAlive)
        assertTrue(runs.get() >= 1)
        assertFalse(tracker.isInFlight("com.a"))
        assertFalse(tracker.hasPendingRefresh("com.a"))
    }

    @Test
    fun iconCacheHitsUnchangedApkAndInvalidatesOnUpdateOrSizeChange() {
        val cache = AppIconCache<String>()
        cache.put("com.a", "/data/app/v1/base.apk", 100L, 120, "icon-v1")

        assertEquals("icon-v1", cache.get("com.a", "/data/app/v1/base.apk", 100L, 120))
        assertNull("updated mtime must miss", cache.get("com.a", "/data/app/v1/base.apk", 200L, 120))
        assertNull("reinstalled path must miss", cache.get("com.a", "/data/app/v2/base.apk", 100L, 120))
        assertNull("density size change must miss", cache.get("com.a", "/data/app/v1/base.apk", 100L, 180))
        assertNull("different package must miss", cache.get("com.b", "/data/app/v1/base.apk", 100L, 120))
    }

    @Test
    fun iconCacheEvictsOldVersionOfSamePackageAndSupportsRemoval() {
        val cache = AppIconCache<String>()
        cache.put("com.a", "/data/app/v1/base.apk", 100L, 120, "old")
        cache.put("com.b", "/data/app/b/base.apk", 100L, 120, "b-icon")
        assertEquals(2, cache.size)

        cache.put("com.a", "/data/app/v2/base.apk", 200L, 120, "new")
        assertEquals("old icon of updated package must be evicted", 2, cache.size)
        assertNull(cache.get("com.a", "/data/app/v1/base.apk", 100L, 120))
        assertEquals("new", cache.get("com.a", "/data/app/v2/base.apk", 200L, 120))

        cache.put("com.a", "/data/app/v2/base.apk", 200L, 180, "new-large")
        assertEquals("second density bucket also evicts same-package older bitmap", 2, cache.size)

        cache.remove("com.a")
        assertEquals(1, cache.size)
        assertNull(cache.get("com.a", "/data/app/v2/base.apk", 200L, 180))
        assertEquals("b-icon", cache.get("com.b", "/data/app/b/base.apk", 100L, 120))
    }

    @Test
    fun iconCacheHonoursLruCapacityWithAccessOrder() {
        val cache = AppIconCache<String>(maxEntries = 2)
        cache.put("a", "a", 1L, 1, "A")
        cache.put("b", "b", 1L, 1, "B")
        assertEquals("A", cache.get("a", "a", 1L, 1))

        cache.put("c", "c", 1L, 1, "C")
        assertEquals(2, cache.size)
        assertEquals("A", cache.get("a", "a", 1L, 1))
        assertEquals("C", cache.get("c", "c", 1L, 1))
        assertNull("least recently used B should be evicted", cache.get("b", "b", 1L, 1))
    }

    @Test
    fun entryInstallReusesAggregateOnlyWhenTargetSetsMatch() {
        assertTrue(canReuseAvailabilityForEntry(listOf("com.a"), listOf("com.a")))
        assertTrue(canReuseAvailabilityForEntry(listOf("com.a"), listOf("com.a", "system", "*")))
        assertTrue(canReuseAvailabilityForEntry(listOf("com.a", "com.b"), listOf("com.b", "com.a", "com.a")))
        assertTrue(canReuseAvailabilityForEntry(emptyList(), listOf("system")))
        assertTrue(canReuseAvailabilityForEntry(emptyList(), emptyList()))

        assertFalse(
            "empty gate on page with real targets must NOT reuse hostInstalled",
            canReuseAvailabilityForEntry(emptyList(), listOf("com.a")),
        )
        assertFalse(canReuseAvailabilityForEntry(listOf("com.a"), listOf("com.a", "com.b")))
        assertFalse(canReuseAvailabilityForEntry(listOf("com.a", "com.b"), listOf("com.a")))
    }

    @Test
    fun entryInstallFromAggregateMatchesStandaloneGateAggregation() {
        val samples = listOf(
            AppInstallStatus(loading = true, installed = false),
            AppInstallStatus(loading = false, installed = true),
            AppInstallStatus(loading = false, installed = false),
        )
        val gates = listOf(emptyList(), listOf("com.a"), listOf("com.a", "com.b"))
        for (aggregate in samples) {
            for (gate in gates) {
                val result = entryInstallFromAggregate(gate, aggregate)
                assertEquals(aggregate.loading, result.loading)
                assertEquals(!aggregate.loading && aggregate.installed, result.hostInstalled)
                assertEquals(pageEntryInstallEnabled(gate, result.hostInstalled), result.entryAvailable)
            }
        }
        assertTrue(entryInstallFromAggregate(emptyList(), AppInstallStatus(false, false)).entryAvailable)
    }
}
