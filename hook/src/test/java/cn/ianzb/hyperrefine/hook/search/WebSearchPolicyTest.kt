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
        assertEquals(
            "a%20b%26c%3D%E4%B8%AD%E6%96%87",
            WebSearchPolicy.encodeQuery("a b&c=中文"),
        )
        assertEquals(
            "%3F%2F%23%2B%25%3D%26",
            WebSearchPolicy.encodeQuery("?/#+%=&"),
        )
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
        assertEquals(
            BrowserSearchTarget.System("hello"),
            WebSearchPolicy.plan("hello", "unknown-engine"),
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
        assertTrue(WebSearchPolicy.isValidCustomUrl("HTTPS://EXAMPLE.COM:65535/search?q=%s"))
        assertTrue(WebSearchPolicy.isValidCustomUrl("https://[::1]:8080/search?q=%s"))
        assertTrue(WebSearchPolicy.isValidCustomUrl("https://example.com?q=%s"))
        assertEquals(
            "https://example.com/search?q=%s",
            WebSearchPolicy.normalizeCustomUrl("example.com/search?q=%s"),
        )
        assertEquals(
            "https://example.com:80/search?q=%s",
            WebSearchPolicy.normalizeCustomUrl("example.com:80/search?q=%s"),
        )
        assertEquals(
            "HTTPS://EXAMPLE.COM:65535/search?q=%s",
            WebSearchPolicy.normalizeCustomUrl("  HTTPS://EXAMPLE.COM:65535/search?q=%s  "),
        )
        assertFalse(WebSearchPolicy.isValidCustomUrl("https://example.com/search"))
        assertFalse(WebSearchPolicy.isValidCustomUrl("javascript:alert(%s)"))
        assertFalse(WebSearchPolicy.isValidCustomUrl("ftp://example.com/?q=%s"))
        assertFalse(WebSearchPolicy.isValidCustomUrl("https://example.com/a b?q=%s"))
        assertFalse(WebSearchPolicy.isValidCustomUrl("https://example.com/?q=%s&x=1\n2"))
        assertFalse(WebSearchPolicy.isValidCustomUrl("https://example.com/?q=%s\u0000"))
        assertFalse(WebSearchPolicy.isValidCustomUrl("https://@example.com/?q=%s"))
        assertFalse(WebSearchPolicy.isValidCustomUrl("https://:80/?q=%s"))
        assertFalse(WebSearchPolicy.isValidCustomUrl("https://example.com:0/?q=%s"))
        assertFalse(WebSearchPolicy.isValidCustomUrl("https://example.com:65536/?q=%s"))
        assertFalse(WebSearchPolicy.isValidCustomUrl("https://example.com:abc/?q=%s"))
        assertFalse(WebSearchPolicy.isValidCustomUrl("https://example.com:/?q=%s"))
        assertFalse(WebSearchPolicy.isValidCustomUrl("https://exa_mple.com/?q=%s"))
        assertFalse(WebSearchPolicy.isValidCustomUrl("https://-bad.com/?q=%s"))
        assertFalse(WebSearchPolicy.isValidCustomUrl("https://bad-.com/?q=%s"))
        assertFalse(WebSearchPolicy.isValidCustomUrl("https://example..com/?q=%s"))
        assertFalse(WebSearchPolicy.isValidCustomUrl("https://example.com./?q=%s"))
        assertFalse(WebSearchPolicy.isValidCustomUrl("https://example.com\\evil.com/?q=%s"))
        assertFalse(WebSearchPolicy.isValidCustomUrl("//example.com/?q=%s"))
        assertEquals(
            BrowserSearchTarget.OpenUrl("https://example.com/search?q=%E6%B5%8B%E8%AF%95"),
            WebSearchPolicy.plan(
                "测试",
                WebSearchPolicy.ENGINE_CUSTOM,
                "example.com/search?q=%s",
            ),
        )
        assertEquals(
            BrowserSearchTarget.OpenUrl("https://example.com/s?q=a%20b&r=a%20b"),
            WebSearchPolicy.plan(
                "a b",
                WebSearchPolicy.ENGINE_CUSTOM,
                "https://example.com/s?q=%s&r=%s",
            ),
        )
        assertEquals(
            BrowserSearchTarget.System("测试"),
            WebSearchPolicy.plan("测试", WebSearchPolicy.ENGINE_CUSTOM, "invalid-no-placeholder"),
        )
        assertEquals(
            BrowserSearchTarget.System("测试"),
            WebSearchPolicy.plan("测试", WebSearchPolicy.ENGINE_CUSTOM, "https://example.com:0/?q=%s"),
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
        assertEquals(
            "test",
            WebSearchPolicy.extractQueryFromXiaoAiSearchUrl(
                "HTTPS://example.com/s?bd_ck=1&word=test#fragment",
            ),
        )
        assertEquals(
            "second",
            WebSearchPolicy.extractQueryFromXiaoAiSearchUrl(
                "https://example.com/s?word=first&bd_ck=1&word=second",
            ),
        )
        assertEquals(
            "test",
            WebSearchPolicy.extractQueryFromXiaoAiSearchUrl(
                "https://example.com/s?bd_ck&word=test",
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
        assertNull(
            WebSearchPolicy.extractQueryFromXiaoAiSearchUrl(
                "https://www.baidu.com/s?bd_ck=abc&word=%ZZ",
            ),
        )
        assertNull(WebSearchPolicy.extractQueryFromXiaoAiSearchUrl(null))
    }
}
