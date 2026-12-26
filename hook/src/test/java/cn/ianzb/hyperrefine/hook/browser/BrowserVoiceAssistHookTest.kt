package cn.ianzb.hyperrefine.hook.browser

import android.content.Context
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserVoiceAssistHookTest {

    @Test
    fun removesGrantFlagsButKeepsTaskFlags() {
        val grants = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PREFIX_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        val tasks = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        assertEquals(tasks, BrowserDefaultResolver.webLaunchFlags(tasks or grants))
    }

    @Test
    fun redirectsOnlyWebLinksWithAHost() {
        assertEquals(true, BrowserDefaultResolver.isWebTarget("HTTPS", "example.org"))
        assertEquals(false, BrowserDefaultResolver.isWebTarget("https", ""))
        assertEquals(false, BrowserDefaultResolver.isWebTarget("intent", "example.org"))
        assertEquals(false, BrowserDefaultResolver.isWebTarget("content", "example.org"))
    }

    @Test
    fun rejectsAmbiguousAvailabilityFallback() {
        assertEquals(null, BrowserVoiceAssistHook.findAvailabilityMethod(AmbiguousUtils::class.java))
    }

    @Test
    fun findsModernAvailabilityAndBrowserIntentMethods() {
        val availability = BrowserVoiceAssistHook.findAvailabilityMethod(FakeModernIntentUtils::class.java)
        assertEquals("q", availability?.name)
        val browser = BrowserVoiceAssistHook.findBrowserIntentMethod(FakeModernIntentUtils::class.java)
        assertEquals("y", browser?.name)
    }

    @Test
    fun findsLegacyAvailabilityAndBrowserIntentMethods() {
        val availability = BrowserVoiceAssistHook.findAvailabilityMethod(FakeLegacyIntentUtils::class.java)
        assertEquals("isIntentAvailable", availability?.name)
        val browser = BrowserVoiceAssistHook.findBrowserIntentMethod(FakeLegacyIntentUtils::class.java)
        assertEquals("openInBrowser", browser?.name)
    }
}

@Suppress("unused", "UNUSED_PARAMETER")
private class AmbiguousUtils {
    fun a(intent: Intent, context: Context) = true
    fun b(intent: Intent, context: Context) = false
}

private class FakeModernIntentUtils {
    @Suppress("unused")
    fun q(intent: Intent, context: Context): Boolean = false

    @Suppress("unused")
    fun y(url: String): Intent = throw UnsupportedOperationException()

    @Suppress("unused")
    fun other(url: String): Intent = throw UnsupportedOperationException()
}

private class FakeLegacyIntentUtils {
    @Suppress("unused")
    fun isIntentAvailable(intent: Intent, context: Context): Boolean = false

    @Suppress("unused")
    fun openInBrowser(url: String): Intent = throw UnsupportedOperationException()
}
