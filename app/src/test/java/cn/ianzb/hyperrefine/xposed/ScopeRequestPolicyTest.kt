package cn.ianzb.hyperrefine.xposed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScopeRequestPolicyTest {

    @Test
    fun allRequestedPackagesGrantedReportsSuccess() {
        val result = evaluateScopeRequest(
            requestedPackages = listOf("com.a", "android"),
            grantedScope = listOf("com.a", "system"),
            approvedPackages = emptyList(),
        )
        assertTrue(result.ok)
        assertTrue(result.missingPackages.isEmpty())
        assertNull(result.errorMessage)
    }

    @Test
    fun partialApprovalReportsMissingPackagesInsteadOfAllSuccess() {
        val result = evaluateScopeRequest(
            requestedPackages = listOf("com.a", "com.b", "com.c"),
            grantedScope = listOf("com.a"),
            approvedPackages = listOf("com.a"),
        )
        assertFalse(result.ok)
        assertEquals(listOf("com.b", "com.c"), result.missingPackages)
        assertNull(result.errorMessage)
    }

    @Test
    fun approvedCallbackCoversScopeSnapshotLagWithoutOverReporting() {
        val laggingSnapshot = evaluateScopeRequest(
            requestedPackages = listOf("com.a", "com.b"),
            grantedScope = emptyList(),
            approvedPackages = listOf("com.a", "com.b"),
        )
        assertTrue(laggingSnapshot.ok)

        val approvedOnlySubset = evaluateScopeRequest(
            requestedPackages = listOf("com.a", "com.b"),
            grantedScope = emptyList(),
            approvedPackages = listOf("com.b"),
        )
        assertFalse(approvedOnlySubset.ok)
        assertEquals(listOf("com.a"), approvedOnlySubset.missingPackages)
    }

    @Test
    fun emptyApprovalListIsNotTreatedAsFullSuccess() {
        val result = evaluateScopeRequest(
            requestedPackages = listOf("com.a"),
            grantedScope = emptyList(),
            approvedPackages = emptyList(),
        )
        assertFalse(result.ok)
        assertEquals(listOf("com.a"), result.missingPackages)
    }

    @Test
    fun systemScopeIsCanonicalizedAndReportedAsFrameworkPackage() {
        val grantedByAndroidAlias = evaluateScopeRequest(
            requestedPackages = listOf("system"),
            grantedScope = listOf("android"),
        )
        assertTrue(grantedByAndroidAlias.ok)

        val missingFromSystemRequest = evaluateScopeRequest(
            requestedPackages = listOf("system", "system"),
            grantedScope = emptyList(),
        )
        assertFalse(missingFromSystemRequest.ok)
        assertEquals(listOf("android"), missingFromSystemRequest.missingPackages)
    }

    @Test
    fun blankAndDuplicateTargetsAreFiltered() {
        val result = evaluateScopeRequest(
            requestedPackages = listOf("", " ", "com.a", "com.a"),
            grantedScope = emptyList(),
        )
        assertEquals(listOf("com.a"), result.missingPackages)

        assertTrue(evaluateScopeRequest(listOf("", " "), emptyList()).ok)
        assertTrue(evaluateScopeRequest(emptyList(), emptyList()).ok)
    }

    @Test
    fun foregroundTrackerFiresOnlyOnBackgroundToForegroundTransitions() {
        var callbacks = 0
        val tracker = ForegroundActivityTracker { callbacks++ }

        assertFalse(tracker.isForeground)
        tracker.onActivityStopped()
        assertEquals(0, callbacks)

        tracker.onActivityStarted()
        assertTrue(tracker.isForeground)
        assertEquals(1, callbacks)

        tracker.onActivityStarted()
        tracker.onActivityStarted()
        assertEquals("multiple activities in foreground must not repeat callback", 1, callbacks)

        tracker.onActivityStopped()
        tracker.onActivityStopped()
        assertTrue(tracker.isForeground)
        assertEquals(1, callbacks)

        tracker.onActivityStopped()
        assertFalse(tracker.isForeground)

        tracker.onActivityStarted()
        assertTrue(tracker.isForeground)
        assertEquals(2, callbacks)

        tracker.onActivityStopped()
        tracker.onActivityStarted()
        assertEquals(3, callbacks)
    }
}
