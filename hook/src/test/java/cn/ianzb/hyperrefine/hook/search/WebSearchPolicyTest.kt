package cn.ianzb.hyperrefine.hook.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSearchPolicyTest {

    @Test
    fun encodesQueryWithUtf8PercentRules() {
        assertEquals("hello%20world", WebSearchPolicy.encodeQuery("hello world"))
        assertEquals("a%26b%3Dc%2Fd", WebSearchPolicy.encodeQuery("a&b=c/d"))
        assertEquals("%E4%B8%AD%E6%96%87", WebSearchPolicy.encodeQuery("中文"))
        assertEquals("AZaz09-_.~", WebSearchPolicy.encodeQuery("AZaz09-_.~"))
    }

    @Test
    fun plansSystemAndBuiltInEngineUrls() {
        assertEquals(
            BrowserSearchTarget.System("hello world"),
            WebSearchPolicy.plan("hello world", WebSearchPolicy.ENGINE_SYSTEM),
        )
        assertEquals(
            BrowserSearchTarget.System("hello world"),
            WebSearchPolicy.plan("hello world", null),
        )
        assertEquals(
            BrowserSearchTarget.OpenUrl("https://www.baidu.com/s?wd=hello%20world"),
            WebSearchPolicy.plan("hello world", WebSearchPolicy.ENGINE_BAIDU),
        )
        assertEquals(
            BrowserSearchTarget.OpenUrl("https://www.sogou.com/web?query=%E4%B8%AD%E6%96%87"),
            WebSearchPolicy.plan("中文", WebSearchPolicy.ENGINE_SOGOU),
        )
        assertEquals(
            BrowserSearchTarget.OpenUrl("https://www.bing.com/search?q=a%26b"),
            WebSearchPolicy.plan("a&b", WebSearchPolicy.ENGINE_BING),
        )
        assertEquals(
            BrowserSearchTarget.OpenUrl("https://www.google.com/search?q=test"),
            WebSearchPolicy.plan("test", WebSearchPolicy.ENGINE_GOOGLE),
        )
        assertNull(WebSearchPolicy.plan("  ", WebSearchPolicy.ENGINE_BAIDU))
    }

    @Test
    fun validatesAndNormalizesCustomSearchUrl() {
        assertTrue(WebSearchPolicy.isValidCustomUrl(""))
        assertTrue(WebSearchPolicy.isValidCustomUrl("  "))
        assertTrue(WebSearchPolicy.isValidCustomUrl("https://example.com/search?q=%s"))
        assertTrue(WebSearchPolicy.isValidCustomUrl("http://example.com/search?q=%s"))
        assertTrue(WebSearchPolicy.isValidCustomUrl("example.com/search?q=%s"))
        assertEquals(
            "https://example.com/search?q=%s",
            WebSearchPolicy.normalizeCustomUrl("example.com/search?q=%s"),
        )
        assertFalse(WebSearchPolicy.isValidCustomUrl("https://example.com/search"))
        assertFalse(WebSearchPolicy.isValidCustomUrl("javascript:alert(%s)"))
        assertFalse(WebSearchPolicy.isValidCustomUrl("ftp://example.com/?q=%s"))
        assertFalse(WebSearchPolicy.isValidCustomUrl("https://example.com/a b?q=%s"))
        assertFalse(WebSearchPolicy.isValidCustomUrl("https://@example.com/?q=%s"))
        assertFalse(WebSearchPolicy.isValidCustomUrl("https://:80/?q=%s"))
        assertEquals(
            BrowserSearchTarget.OpenUrl("https://example.com/search?q=%E6%B5%8B%E8%AF%95"),
            WebSearchPolicy.plan(
                "测试",
                WebSearchPolicy.ENGINE_CUSTOM,
                "example.com/search?q=%s",
            ),
        )
        assertEquals(
            BrowserSearchTarget.System("测试"),
            WebSearchPolicy.plan("测试", WebSearchPolicy.ENGINE_CUSTOM, "invalid-no-placeholder"),
        )
    }

    @Test
    fun extractsQueryFromXiaoAiBrowserSearchUrlOnly() {
        assertEquals(
            "小米 手机",
            WebSearchPolicy.extractQueryFromXiaoAiSearchUrl(
                "https://www.baidu.com/s?ie=utf-8&word=%E5%B0%8F%E7%B1%B3+%E6%89%8B%E6%9C%BA&bd_ck=abc",
            ),
        )
        assertEquals(
            "test",
            WebSearchPolicy.extractQueryFromXiaoAiSearchUrl(
                "https://example.com/s?bd_ck=1&word=test",
            ),
        )
        assertNull(
            WebSearchPolicy.extractQueryFromXiaoAiSearchUrl(
                "http://www.baidu.com/s?word=test&bd_ck=abc",
            ),
        )
        assertNull(
            WebSearchPolicy.extractQueryFromXiaoAiSearchUrl(
                "https://www.baidu.com/s?word=test",
            ),
        )
        assertNull(
            WebSearchPolicy.extractQueryFromXiaoAiSearchUrl(
                "https://www.baidu.com/s?bd_ck=abc&word=",
            ),
        )
        assertNull(WebSearchPolicy.extractQueryFromXiaoAiSearchUrl(null))
    }
}
