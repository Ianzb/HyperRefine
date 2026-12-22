package cn.ianzb.hyperrefine.hook.quicksearch

object BrowserLinkPolicy {
    const val XIAOMI_BROWSER = "com.android.browser"
    const val FULL_SEARCH_ACTIVITY = "com.android.browser.fullsearch.FullSearchActivity"
    const val SEARCH_ENGINE = "com.android.quicksearchbox.xiaomi.searchengine.f"
    const val DEFAULT_SEARCH_URL = "https://www.baidu.com/s?wd={searchTerms}"

    val XIAOMI_BROWSERS: Set<String> = setOf(
        "com.android.browser",
        "com.mi.globalbrowser",
        "com.miui.browser",
        "com.xiaomi.browser",
    )

    val URL_KEYS: List<String> = listOf(
        "web_url",
        "url",
        "browser_fallback_url",
        "target_url",
        "link",
    )

    val BROWSER_CAPABILITIES: Set<String> = setOf(
        "support_fullsearch_ai",
        "support_fullsearch_ai_sugwords",
        "support_fullsearch_onesearch",
    )

    private val bareWebAddress = Regex("""(?:[\p{L}\d-]+\.)+[\p{L}\d-]+(?::\d+)?(?:[/?#]\S*)?""")

    fun isXiaomiBrowser(packageName: String?): Boolean = packageName in XIAOMI_BROWSERS

    fun isBrowserCapability(packageName: String?, capability: String?): Boolean =
        packageName == XIAOMI_BROWSER && capability in BROWSER_CAPABILITIES

    fun isBareWebAddress(value: String): Boolean = bareWebAddress.matches(value)

    fun isStoreDetails(scheme: String?, host: String?, path: String?): Boolean = when (scheme) {
        "market", "mimarket" -> host == "details"
        "http", "https" -> host == "app.mi.com" && path == "/details"
        else -> false
    }

    fun isBrowserDownload(scheme: String?, host: String?, path: String?, id: String?): Boolean =
        isStoreDetails(scheme, host, path) && isXiaomiBrowser(id)

    fun replaceSearchTerms(template: String, encodedKeyword: String): String =
        template.replace("{searchTerms}", encodedKeyword)
}
