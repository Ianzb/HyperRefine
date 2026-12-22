package cn.ianzb.hyperrefine.hook.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserDisableUrlBlacklistHookTest {

    @Test
    fun keyAndTargetPackageMatchApprovedItem() {
        assertEquals("b3_browser_disable_url_blacklist", BrowserEnhancementKeys.DISABLE_URL_BLACKLIST)
        assertEquals("com.android.browser", BrowserEnhancementKeys.TARGET_PACKAGE)
        assertEquals(BrowserEnhancementKeys.DISABLE_URL_BLACKLIST, BrowserDisableUrlBlacklistHook().key)
    }

    @Test
    fun matchesOnlyBlacklistAuthorityAndBlackPath() {
        val authority = BrowserDisableUrlBlacklistHook.BLACKLIST_AUTHORITY
        assertTrue(BrowserDisableUrlBlacklistHook.isBlacklistUri(authority, listOf("black")))
        assertFalse(BrowserDisableUrlBlacklistHook.isBlacklistUri(authority, listOf("white")))
        assertFalse(BrowserDisableUrlBlacklistHook.isBlacklistUri("com.example.adblock", listOf("black")))
        assertFalse(BrowserDisableUrlBlacklistHook.isBlacklistUri(authority, listOf("black", "extra")))
        assertFalse(BrowserDisableUrlBlacklistHook.isBlacklistUri(authority, emptyList()))
        assertFalse(BrowserDisableUrlBlacklistHook.isBlacklistUri(null, listOf("black")))
        assertFalse(BrowserDisableUrlBlacklistHook.isBlacklistUri(authority, null))
    }

    @Test
    fun blocksOnlyBlacklistWhenEnabled() {
        val authority = BrowserDisableUrlBlacklistHook.BLACKLIST_AUTHORITY
        assertTrue(BrowserDisableUrlBlacklistHook.shouldBlockBlacklistUri(authority, listOf("black"), true))
        assertFalse(BrowserDisableUrlBlacklistHook.shouldBlockBlacklistUri(authority, listOf("black"), false))
        assertFalse(BrowserDisableUrlBlacklistHook.shouldBlockBlacklistUri(authority, listOf("white"), true))
        assertFalse(BrowserDisableUrlBlacklistHook.shouldBlockBlacklistUri(authority, listOf("white"), false))
    }

    @Test
    fun acceptsExpectedOpenFileShape() {
        assertTrue(
            BrowserDisableUrlBlacklistHook.matchesOpenFileShape(
                listOf("android.net.Uri", "java.lang.String"),
                "android.os.ParcelFileDescriptor",
                isStatic = false,
                isPublic = true,
            )
        )
    }

    @Test
    fun rejectsUnexpectedOpenFileShapes() {
        val params = listOf("android.net.Uri", "java.lang.String")
        val returnType = "android.os.ParcelFileDescriptor"
        assertFalse(
            BrowserDisableUrlBlacklistHook.matchesOpenFileShape(params, returnType, isStatic = true, isPublic = true)
        )
        assertFalse(
            BrowserDisableUrlBlacklistHook.matchesOpenFileShape(params, returnType, isStatic = false, isPublic = false)
        )
        assertFalse(
            BrowserDisableUrlBlacklistHook.matchesOpenFileShape(
                listOf("java.lang.String", "android.net.Uri"),
                returnType,
                isStatic = false,
                isPublic = true,
            )
        )
        assertFalse(
            BrowserDisableUrlBlacklistHook.matchesOpenFileShape(
                listOf("android.net.Uri"),
                returnType,
                isStatic = false,
                isPublic = true,
            )
        )
        assertFalse(
            BrowserDisableUrlBlacklistHook.matchesOpenFileShape(
                params,
                "java.io.File",
                isStatic = false,
                isPublic = true,
            )
        )
    }
}
