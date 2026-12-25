package cn.ianzb.hyperrefine.hook.browser

import android.content.Context
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserVoiceAssistHookTest {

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
