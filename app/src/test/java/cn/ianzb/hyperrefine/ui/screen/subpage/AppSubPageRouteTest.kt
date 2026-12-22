package cn.ianzb.hyperrefine.ui.screen.subpage

import cn.ianzb.hyperrefine.ui.screen.features.FeatureCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppSubPageRouteTest {

    private val pageId = FeatureCatalog.pages.first().id

    @Test
    fun ordinaryRouteRoundTripsWithoutSearchTarget() {
        val route = AppPageRoute.SubPage(AppSubPage(pageId))
        val encoded = encodeAppSubPageRoute(route)
        assertEquals("$pageId||", encoded)
        assertEquals(route, decodeAppSubPageRoute(encoded))
    }

    @Test
    fun blankSearchTargetIsNormalizedToNullAcrossSaveAndRestore() {
        val route = AppPageRoute.SubPage(
            page = AppSubPage(pageId),
            searchTarget = " \t ",
            argument = "wifi",
        )
        val encoded = encodeAppSubPageRoute(route)
        val restored = decodeAppSubPageRoute(encoded)
        assertEquals(AppPageRoute.SubPage(AppSubPage(pageId), searchTarget = null, argument = "wifi"), restored)
        assertNull(restored?.searchTarget)
        assertNull(decodeAppSubPageRoute("$pageId||   ")?.searchTarget)
    }

    @Test
    fun specificSearchTargetAndArgumentArePreserved() {
        val route = AppPageRoute.SubPage(
            page = AppSubPage(pageId),
            searchTarget = "feature_key",
            argument = "wifi",
        )
        assertEquals(route, decodeAppSubPageRoute(encodeAppSubPageRoute(route)))
    }

    @Test
    fun unknownOrMalformedEntriesAreIgnored() {
        assertNull(decodeAppSubPageRoute("unknown|argument|target"))
        assertNull(decodeAppSubPageRoute(pageId))
        assertNull(decodeAppSubPageRoute(""))
    }
}
