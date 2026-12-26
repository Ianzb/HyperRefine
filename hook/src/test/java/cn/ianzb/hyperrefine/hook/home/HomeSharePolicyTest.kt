package cn.ianzb.hyperrefine.hook.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeSharePolicyTest {

    private val validTarget = "com.example.demo"

    private fun match(
        action: String? = HomeSharePolicy.ACTION_SEND,
        mime: String? = HomeShareContract.APK_MIME_TYPE,
        hasData: Boolean = false,
        hasClipData: Boolean = false,
        hasStream: Boolean = false,
        primary: String? = validTarget,
        mishare: String? = validTarget,
    ): String? = HomeSharePolicy.matchShareActivityRequest(
        action = action,
        mimeType = mime,
        hasData = hasData,
        hasClipData = hasClipData,
        hasStreamExtra = hasStream,
        packageExtra = primary,
        mishareExtra = mishare,
    )

    @Test
    fun acceptsOfficialSendAndCustomShareRequests() {
        assertEquals(validTarget, match())
        assertEquals(validTarget, match(mishare = null))
        assertEquals(
            validTarget,
            match(action = HomeShareContract.ACTION_SHARE_APP, mime = null, mishare = null),
        )
    }

    @Test
    fun rejectsWrongActionOrMimeOrPayload() {
        assertNull(match(action = "android.intent.action.VIEW"))
        assertNull(match(action = null))
        assertNull(match(mime = "application/pdf"))
        assertNull(match(mime = null))
        assertNull(match(hasData = true))
        assertNull(match(hasClipData = true))
        assertNull(match(hasStream = true))
        assertNull(match(action = HomeShareContract.ACTION_SHARE_APP, hasData = true))
        assertNull(match(action = HomeShareContract.ACTION_SHARE_APP, hasStream = true))
    }

    @Test
    fun rejectsMissingInvalidOrMismatchedPackageExtras() {
        assertNull(match(primary = null))
        assertNull(match(primary = ""))
        assertNull(match(primary = "not a package"))
        assertNull(match(primary = "com..example"))
        assertNull(match(primary = "1com.example"))
        assertNull(match(primary = "com.example.demo\u0000"))
        assertNull(match(mishare = "com.example.other"))
        assertNull(match(mishare = ""))
        assertEquals(validTarget, match(mishare = validTarget))
    }

    @Test
    fun validatesAndroidPackageNameBoundaries() {
        listOf(
            "com.example",
            "com.example.demo",
            "cn.ianzb.hyperrefine",
            "a.b",
            "com.example.app_2",
            "A.B.C",
            "com.example" + "a".repeat(243),
        ).forEach { assertTrue(it, HomeSharePolicy.isValidPackageName(it)) }

        listOf(
            null,
            "",
            "single",
            ".com.example",
            "com.example.",
            "com..example",
            "com.1example",
            "com.ex-ample",
            "com.example/demo",
            "com.example" + "a".repeat(245),
        ).forEach { assertFalse(it ?: "null", HomeSharePolicy.isValidPackageName(it)) }
    }
}
