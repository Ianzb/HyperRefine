package cn.ianzb.hyperrefine.hook.securitycenter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleAndBgmPolicyTest {

    @Test
    fun bubbleRelaxReturnsNullForNullEmptyOrAllInvalidLists() {
        assertNull(BubbleRelaxPolicy.buildEntriesOrNull<String>(null) { "app:$it" })
        assertNull(BubbleRelaxPolicy.buildEntriesOrNull(emptyList<Any?>()) { "app:$it" })
        assertNull(BubbleRelaxPolicy.buildEntriesOrNull(listOf(1, "", "   ", null)) { "app:$it" })
    }

    @Test
    fun bubbleRelaxTrimsDeduplicatesAndPreservesOrder() {
        val result = BubbleRelaxPolicy.buildEntriesOrNull(listOf(" com.b ", "com.a", "com.b", 123)) { "app:$it" }
        assertEquals(listOf("com.b" to "app:com.b", "com.a" to "app:com.a"), result)
    }

    @Test
    fun bubbleRelaxReturnsNullWhenFactoryFailsForAnyEntry() {
        val result = BubbleRelaxPolicy.buildEntriesOrNull(listOf("com.ok", "com.bad")) { pkg ->
            if (pkg == "com.bad") null else "app:$pkg"
        }
        assertNull(result)
    }

    @Test
    fun activeBubblesStringFormatsWithTrailingCommaAndFailOpenNull() {
        val formatted = BubbleWhitelistPolicy.buildActiveBubblesString(listOf("first", "second")) { item ->
            when (item) {
                "first" -> "com.one" to 0
                "second" -> "com.two" to 10
                else -> null
            }
        }
        assertEquals("com.one:0,com.two:10,", formatted)

        assertEquals("", BubbleWhitelistPolicy.buildActiveBubblesString(emptyList<Any?>()) { null })
        assertNull(BubbleWhitelistPolicy.buildActiveBubblesString(null) { "com.x" to 0 })
        assertNull(
            BubbleWhitelistPolicy.buildActiveBubblesString(listOf("ok", "broken")) {
                if (it == "broken") null else "com.ok" to 0
            },
        )
    }

    @Test
    fun bgmTargetComponentParsesRelativeAndAbsoluteClassNames() {
        assertEquals(
            BgmTargetComponent("com.tencent.mm", "com.tencent.mm.ui.LauncherUI"),
            BgmRedirectPolicy.parseTargetComponent("com.tencent.mm/.ui.LauncherUI"),
        )
        assertEquals(
            BgmTargetComponent("com.music.app", "com.other.ui.RadarActivity"),
            BgmRedirectPolicy.parseTargetComponent("com.music.app/com.other.ui.RadarActivity"),
        )
        assertEquals(
            BgmTargetComponent("pkg.name", "pkg.name.a.B"),
            BgmRedirectPolicy.parseTargetComponent("  pkg.name/.a.B  "),
        )
        assertEquals(
            BgmTargetComponent("pkg.name", "com.other.Inner\$Holder"),
            BgmRedirectPolicy.parseTargetComponent("pkg.name/com.other.Inner\$Holder"),
        )
    }

    @Test
    fun bgmTargetComponentRejectsMalformedInputs() {
        val invalid = listOf(
            null,
            "",
            "   ",
            "noSlash",
            "/.A",
            "pkg/",
            "/",
            "pkg/com/x",
            "pk g/.A",
            ".pkg/.A",
            "pkg..x/.A",
            "pkg/.A B",
            "pkg/..",
            "pkg/.A.",
        )
        for (raw in invalid) {
            assertNull("Expected null for input: $raw", BgmRedirectPolicy.parseTargetComponent(raw))
        }
    }

    @Test
    fun bgmRadarMatchingAndFlagsAreStrict() {
        assertTrue(BgmRedirectPolicy.isRadarRequest("android.intent.action.VIEW", "miui-music", "radar"))
        assertTrue(BgmRedirectPolicy.isRadarRequest("android.intent.action.VIEW", "MIUI-MUSIC", "RADAR"))
        assertFalse(BgmRedirectPolicy.isRadarRequest("android.intent.action.MAIN", "miui-music", "radar"))
        assertFalse(BgmRedirectPolicy.isRadarRequest("android.intent.action.VIEW", "https", "radar"))
        assertFalse(BgmRedirectPolicy.isRadarRequest("android.intent.action.VIEW", "miui-music", "other"))
        assertFalse(BgmRedirectPolicy.isRadarRequest(null, "miui-music", "radar"))
        assertFalse(BgmRedirectPolicy.isRadarRequest("android.intent.action.VIEW", null, "radar"))
        assertFalse(BgmRedirectPolicy.isRadarRequest("android.intent.action.VIEW", "miui-music", null))

        val original = BgmRedirectPolicy.FLAG_ACTIVITY_NEW_TASK or 0x04000000 or 0x20000000
        assertEquals(BgmRedirectPolicy.FLAG_ACTIVITY_NEW_TASK, BgmRedirectPolicy.redirectFlags(original))
        assertEquals(0, BgmRedirectPolicy.redirectFlags(0x04000000 or 0x20000000))
    }
}
