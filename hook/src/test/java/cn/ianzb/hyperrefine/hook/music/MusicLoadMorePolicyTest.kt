package cn.ianzb.hyperrefine.hook.music

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicLoadMorePolicyTest {

    @Test
    fun startPreloadRequiresAnchorsFragmentAndNativeState() {
        assertTrue(
            MusicLoadMorePolicy.canStartPreload(
                anchorsReady = true,
                homeFragmentAvailable = true,
                noMore = false,
                loading = false,
            ),
        )
        assertFalse(MusicLoadMorePolicy.canStartPreload(false, true, false, false))
        assertFalse(MusicLoadMorePolicy.canStartPreload(true, false, false, false))
        assertFalse(MusicLoadMorePolicy.canStartPreload(true, true, true, false))
        assertFalse(MusicLoadMorePolicy.canStartPreload(true, true, null, false))
        assertFalse(MusicLoadMorePolicy.canStartPreload(true, true, false, true))
        assertFalse(MusicLoadMorePolicy.canStartPreload(true, true, false, null))
    }

    @Test
    fun postedPreloadAbortsAfterDetachOrStateChange() {
        assertTrue(
            MusicLoadMorePolicy.canExecutePostedPreload(
                anchorsReady = true,
                homeFragmentAvailable = true,
                footerAttached = true,
                noMore = false,
                loading = false,
            ),
        )
        assertFalse(
            MusicLoadMorePolicy.canExecutePostedPreload(
                anchorsReady = true,
                homeFragmentAvailable = true,
                footerAttached = false,
                noMore = false,
                loading = false,
            ),
        )
        assertFalse(
            MusicLoadMorePolicy.canExecutePostedPreload(
                anchorsReady = true,
                homeFragmentAvailable = true,
                footerAttached = true,
                noMore = true,
                loading = false,
            ),
        )
        assertFalse(
            MusicLoadMorePolicy.canExecutePostedPreload(
                anchorsReady = true,
                homeFragmentAvailable = true,
                footerAttached = true,
                noMore = false,
                loading = true,
            ),
        )
        assertFalse(
            MusicLoadMorePolicy.canExecutePostedPreload(
                anchorsReady = true,
                homeFragmentAvailable = true,
                footerAttached = true,
                noMore = false,
                loading = null,
            ),
        )
    }

    @Test
    fun rollbackPlanRestoresWrittenStateAndAlwaysReleasesMarker() {
        val both = MusicLoadMorePolicy.rollbackPlan(
            loadingWritten = true,
            footerStatusWritten = true,
        )
        assertTrue(both.restoreOriginalLoading)
        assertTrue(both.restoreFooterStatus)
        assertTrue(both.clearPreloadedMarker)

        val loadingOnly = MusicLoadMorePolicy.rollbackPlan(
            loadingWritten = true,
            footerStatusWritten = false,
        )
        assertTrue(loadingOnly.restoreOriginalLoading)
        assertFalse(loadingOnly.restoreFooterStatus)
        assertTrue(loadingOnly.clearPreloadedMarker)

        val statusOnly = MusicLoadMorePolicy.rollbackPlan(
            loadingWritten = false,
            footerStatusWritten = true,
        )
        assertFalse(statusOnly.restoreOriginalLoading)
        assertTrue(statusOnly.restoreFooterStatus)
        assertTrue(statusOnly.clearPreloadedMarker)

        val none = MusicLoadMorePolicy.rollbackPlan(
            loadingWritten = false,
            footerStatusWritten = false,
        )
        assertFalse(none.restoreOriginalLoading)
        assertFalse(none.restoreFooterStatus)
        assertTrue(none.clearPreloadedMarker)
    }
}
