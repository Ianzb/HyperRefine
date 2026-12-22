package cn.ianzb.hyperrefine.hook.quicksearch

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserLinkPolicyTest {

    @Test
    fun recognizesXiaomiBrowserPackages() {
        assertTrue(BrowserLinkPolicy.isXiaomiBrowser("com.android.browser"))
        assertTrue(BrowserLinkPolicy.isXiaomiBrowser("com.mi.globalbrowser"))
        assertTrue(BrowserLinkPolicy.isXiaomiBrowser("com.miui.browser"))
        assertTrue(BrowserLinkPolicy.isXiaomiBrowser("com.xiaomi.browser"))
        assertFalse(BrowserLinkPolicy.isXiaomiBrowser("com.microsoft.emmx"))
        assertFalse(BrowserLinkPolicy.isXiaomiBrowser(null))
    }

    @Test
    fun onlyAdvertisesCapabilitiesForXiaomiBrowser() {
        assertTrue(BrowserLinkPolicy.isBrowserCapability("com.android.browser", "support_fullsearch_ai"))
        assertTrue(BrowserLinkPolicy.isBrowserCapability("com.android.browser", "support_fullsearch_onesearch"))
        assertFalse(BrowserLinkPolicy.isBrowserCapability("com.microsoft.emmx", "support_fullsearch_ai"))
        assertFalse(BrowserLinkPolicy.isBrowserCapability("com.android.browser", "other"))
        assertFalse(BrowserLinkPolicy.isBrowserCapability(null, "support_fullsearch_ai"))
    }

    @Test
    fun matchesBareWebAddressesWithoutWhitespace() {
        assertTrue(BrowserLinkPolicy.isBareWebAddress("example.com"))
        assertTrue(BrowserLinkPolicy.isBareWebAddress("sub.example.com/path?q=1#top"))
        assertTrue(BrowserLinkPolicy.isBareWebAddress("例子.测试:8080/路径"))
        assertFalse(BrowserLinkPolicy.isBareWebAddress("not a url"))
        assertFalse(BrowserLinkPolicy.isBareWebAddress("example"))
        assertFalse(BrowserLinkPolicy.isBareWebAddress(""))
    }

    @Test
    fun detectsStoreDownloadLinks() {
        assertTrue(BrowserLinkPolicy.isBrowserDownload("market", "details", null, "com.android.browser"))
        assertTrue(BrowserLinkPolicy.isBrowserDownload("mimarket", "details", "/", "com.mi.globalbrowser"))
        assertTrue(BrowserLinkPolicy.isBrowserDownload("https", "app.mi.com", "/details", "com.xiaomi.browser"))
        assertFalse(BrowserLinkPolicy.isBrowserDownload("https", "app.mi.com", "/details", "com.example"))
        assertFalse(BrowserLinkPolicy.isBrowserDownload("https", "app.mi.com", "/other", "com.android.browser"))
        assertFalse(BrowserLinkPolicy.isBrowserDownload("http", "example.com", "/details", "com.android.browser"))
        assertFalse(BrowserLinkPolicy.isBrowserDownload("mibrowser", "details", null, "com.android.browser"))
    }

    @Test
    fun replacesSearchTermsTemplate() {
        assertTrue(
            BrowserLinkPolicy.replaceSearchTerms(
                BrowserLinkPolicy.DEFAULT_SEARCH_URL,
                "hello%20world",
            ) == "https://www.baidu.com/s?wd=hello%20world"
        )
    }
}
