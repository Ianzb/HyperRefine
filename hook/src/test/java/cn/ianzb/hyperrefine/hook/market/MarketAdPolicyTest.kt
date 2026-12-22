package cn.ianzb.hyperrefine.hook.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketAdPolicyTest {

    @Test
    fun adOverridesCoverOnlyNarrowedMethods() {
        val expected = mapOf(
            "isBrowserMarketAdOff" to true,
            "isBrowserSourceFileAdOff" to true,
            "isInternalAd" to false,
            "needShowAds" to false,
            "needShowAdsWithSourceFile" to false,
            "showRecommend" to false,
            "showTopBanner" to false,
            "showTopVideo" to false,
            "getShowOpenScreenAd" to false,
            "isSourceFileShowAdStyle" to false,
        )
        assertEquals(expected, MarketAdPolicy.APP_DETAIL_OVERRIDES)
        assertEquals(expected.size, MarketAdPolicy.APP_DETAIL_TRUE_METHODS.size + MarketAdPolicy.APP_DETAIL_FALSE_METHODS.size)
        MarketAdPolicy.APP_DETAIL_TRUE_METHODS.forEach { assertEquals(true, MarketAdPolicy.expectedResult(it)) }
        MarketAdPolicy.APP_DETAIL_FALSE_METHODS.forEach { assertEquals(false, MarketAdPolicy.expectedResult(it)) }
        assertEquals(emptySet<String>(), MarketAdPolicy.APP_DETAIL_TRUE_METHODS.toSet().intersect(MarketAdPolicy.APP_DETAIL_FALSE_METHODS.toSet()))
    }

    @Test
    fun genericAndLayoutMethodsAreNotAdOverrides() {
        val excluded = listOf(
            "equals",
            "hashCode",
            "toString",
            "showComment",
            "hasGoldLabel",
            "layout",
            "show",
            "getShowOpenScreenAdTime",
        )
        excluded.forEach { method ->
            assertNull(MarketAdPolicy.expectedResult(method))
            assertFalse(MarketAdPolicy.isAdMethod(method))
        }
        MarketAdPolicy.APP_DETAIL_OVERRIDES.keys.forEach { assertTrue(MarketAdPolicy.isAdMethod(it)) }
    }
}
