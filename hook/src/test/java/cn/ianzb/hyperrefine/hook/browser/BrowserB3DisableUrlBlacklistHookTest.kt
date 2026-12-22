package cn.ianzb.hyperrefine.hook.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserB3DisableUrlBlacklistHookTest {

    @Test
    fun keyAndTargetPackageMatchApprovedItem() {
        assertEquals("b3_browser_disable_url_blacklist", BrowserB3Keys.DISABLE_URL_BLACKLIST)
        assertEquals("com.android.browser", BrowserB3Keys.TARGET_PACKAGE)
        assertEquals(BrowserB3Keys.DISABLE_URL_BLACKLIST, BrowserB3DisableUrlBlacklistHook().key)
    }

    @Test
    fun matchesOnlyBlacklistAuthorityAndBlackPath() {
        val authority = BrowserB3DisableUrlBlacklistHook.BLACKLIST_AUTHORITY
        assertTrue(BrowserB3DisableUrlBlacklistHook.isBlacklistUri(authority, listOf("black")))
        assertFalse(BrowserB3DisableUrlBlacklistHook.isBlacklistUri(authority, listOf("white")))
        assertFalse(BrowserB3DisableUrlBlacklistHook.isBlacklistUri("com.example.adblock", listOf("black")))
        assertFalse(BrowserB3DisableUrlBlacklistHook.isBlacklistUri(authority, listOf("black", "extra")))
        assertFalse(BrowserB3DisableUrlBlacklistHook.isBlacklistUri(authority, emptyList()))
        assertFalse(BrowserB3DisableUrlBlacklistHook.isBlacklistUri(null, listOf("black")))
        assertFalse(BrowserB3DisableUrlBlacklistHook.isBlacklistUri(authority, null))
    }

    @Test
    fun blocksOnlyBlacklistWhenEnabled() {
        val authority = BrowserB3DisableUrlBlacklistHook.BLACKLIST_AUTHORITY
        assertTrue(BrowserB3DisableUrlBlacklistHook.shouldBlockBlacklistUri(authority, listOf("black"), true))
        assertFalse(BrowserB3DisableUrlBlacklistHook.shouldBlockBlacklistUri(authority, listOf("black"), false))
        assertFalse(BrowserB3DisableUrlBlacklistHook.shouldBlockBlacklistUri(authority, listOf("white"), true))
        assertFalse(BrowserB3DisableUrlBlacklistHook.shouldBlockBlacklistUri(authority, listOf("white"), false))
    }

    @Test
    fun acceptsExpectedOpenFileShape() {
        assertTrue(
            BrowserB3DisableUrlBlacklistHook.matchesOpenFileShape(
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
            BrowserB3DisableUrlBlacklistHook.matchesOpenFileShape(params, returnType, isStatic = true, isPublic = true)
        )
        assertFalse(
            BrowserB3DisableUrlBlacklistHook.matchesOpenFileShape(params, returnType, isStatic = false, isPublic = false)
        )
        assertFalse(
            BrowserB3DisableUrlBlacklistHook.matchesOpenFileShape(
                listOf("java.lang.String", "android.net.Uri"),
                returnType,
                isStatic = false,
                isPublic = true,
            )
        )
        assertFalse(
            BrowserB3DisableUrlBlacklistHook.matchesOpenFileShape(
                listOf("android.net.Uri"),
                returnType,
                isStatic = false,
                isPublic = true,
            )
        )
        assertFalse(
            BrowserB3DisableUrlBlacklistHook.matchesOpenFileShape(
                params,
                "java.io.File",
                isStatic = false,
                isPublic = true,
            )
        )
    }
}
