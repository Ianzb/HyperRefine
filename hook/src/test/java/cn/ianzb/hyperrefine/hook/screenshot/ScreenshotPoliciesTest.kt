package cn.ianzb.hyperrefine.hook.screenshot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotPoliciesTest {

    @Test
    fun keysMatchApprovedNamesAndPrefix() {
        assertEquals("com.miui.screenshot", ScreenshotKeys.TARGET_PACKAGE)
        assertEquals("b3_screenshot_shell_device_code", ScreenshotKeys.SHELL_DEVICE_CODE)
        assertTrue(ScreenshotKeys.ALL.all { it.startsWith("b3_screenshot_") })
        assertTrue(ScreenshotKeys.ALL.all { it.startsWith(ScreenshotKeys.PREFIX) })
        assertEquals(ScreenshotKeys.ALL.size, ScreenshotKeys.ALL.toSet().size)
    }

    @Test
    fun cropMinSizeOnlyOverridesWhenEnabled() {
        assertEquals(1, ScreenshotCropPolicy.forcedMinSize(true))
        assertNull(ScreenshotCropPolicy.forcedMinSize(false))
    }

    @Test
    fun clipboardOverrideForcesDisabledFlagFalseOnlyWhenEnabled() {
        assertEquals(false, ScreenshotClipboardPolicy.clipboardDisabledOverride(true))
        assertNull(ScreenshotClipboardPolicy.clipboardDisabledOverride(false))
    }

    @Test
    fun privacyMarkingOnlyForcesSupportWhenEnabled() {
        assertEquals(true, ScreenshotPrivacyMarkingPolicy.forcedSupport(true))
        assertNull(ScreenshotPrivacyMarkingPolicy.forcedSupport(false))
    }

    @Test
    fun keepOriginalOnlyMatchesSaveShapedCalls() {
        assertTrue(ScreenshotKeepOriginalPolicy.shouldRetainSource(true, true, true, false, false, false))
        assertFalse(ScreenshotKeepOriginalPolicy.shouldRetainSource(false, true, true, false, false, false))
        assertFalse(ScreenshotKeepOriginalPolicy.shouldRetainSource(true, false, true, false, false, false))

        // 显式删除（带导出）与系统分享删除（带导出）
        assertFalse(ScreenshotKeepOriginalPolicy.shouldRetainSource(true, true, true, true, false, true))
        // 显式删除（无导出）与系统分享删除（无导出）
        assertFalse(ScreenshotKeepOriginalPolicy.shouldRetainSource(true, true, true, false, true, false))
        // 其它非保存形态组合
        assertFalse(ScreenshotKeepOriginalPolicy.shouldRetainSource(true, true, true, true, false, false))
        assertFalse(ScreenshotKeepOriginalPolicy.shouldRetainSource(true, true, false, true, true, true))
    }

    @Test
    fun savePathOverridesBothPipelinesOnlyWhenEnabled() {
        assertEquals(true, ScreenshotSavePathPolicy.legacyUsePicturesOverride(true))
        assertNull(ScreenshotSavePathPolicy.legacyUsePicturesOverride(false))
        assertEquals("Pictures/Screenshots", ScreenshotSavePathPolicy.modernRelativePathOverride(true))
        assertNull(ScreenshotSavePathPolicy.modernRelativePathOverride(false))
    }

    @Test
    fun shellDeviceCodeSanitizeRejectsEmptyAndInvalidValues() {
        assertNull(ScreenshotShellDeviceCodePolicy.sanitize(null))
        assertNull(ScreenshotShellDeviceCodePolicy.sanitize(""))
        assertNull(ScreenshotShellDeviceCodePolicy.sanitize("   "))
        assertNull(ScreenshotShellDeviceCodePolicy.sanitize("bad code"))
        assertNull(ScreenshotShellDeviceCodePolicy.sanitize("a/b"))
        assertNull(ScreenshotShellDeviceCodePolicy.sanitize("a.b"))
        assertNull(ScreenshotShellDeviceCodePolicy.sanitize("a".repeat(65)))
        assertEquals("pandora", ScreenshotShellDeviceCodePolicy.sanitize(" pandora "))
        assertEquals("pandora_BK", ScreenshotShellDeviceCodePolicy.sanitize("pandora_BK"))
        assertEquals("hongkong-CY", ScreenshotShellDeviceCodePolicy.sanitize("hongkong-CY"))
    }

    @Test
    fun shellDeviceCodeRewritesOnlyOriginalDeviceArguments() {
        assertEquals(
            "pandora",
            ScreenshotShellDeviceCodePolicy.candidateDeviceArgument("myron", "myron", "pandora"),
        )
        assertEquals(
            "pandora_BK",
            ScreenshotShellDeviceCodePolicy.candidateDeviceArgument("myron", "myron_BK", "pandora"),
        )
        assertNull(ScreenshotShellDeviceCodePolicy.candidateDeviceArgument("myron", "other_BK", "pandora"))
        assertNull(ScreenshotShellDeviceCodePolicy.candidateDeviceArgument("myron", "myron_BK", ""))
        assertNull(ScreenshotShellDeviceCodePolicy.candidateDeviceArgument("myron", null, "pandora"))
        assertNull(ScreenshotShellDeviceCodePolicy.candidateDeviceArgument("", "myron", "pandora"))

        val builtIn = mapOf<String, Long>(
            "pandora_BK" to 10L,
            "pandora" to 20L,
            "popsicle_BK" to 30L,
        )
        assertEquals(
            "pandora_BK",
            ScreenshotShellDeviceCodePolicy.rewriteKnownDeviceArgument("myron", "myron_BK", "pandora", builtIn),
        )
        assertEquals(
            "pandora",
            ScreenshotShellDeviceCodePolicy.rewriteKnownDeviceArgument("myron", "myron", "pandora", builtIn),
        )
        assertNull(
            ScreenshotShellDeviceCodePolicy.rewriteKnownDeviceArgument("myron", "myron_BK", "unknown", builtIn),
        )
        assertNull(
            ScreenshotShellDeviceCodePolicy.rewriteKnownDeviceArgument("myron", "other_BK", "pandora", builtIn),
        )
    }

    @Test
    fun shellDeviceCodeCloudRewriteRequiresMatchingCloudDeviceName() {
        assertEquals(
            "pandora",
            ScreenshotShellDeviceCodePolicy.shouldRewriteCloudDevice("myron", "myron", "pandora", "pandora"),
        )
        assertNull(ScreenshotShellDeviceCodePolicy.shouldRewriteCloudDevice("myron", "myron", "pandora", "myron"))
        assertNull(ScreenshotShellDeviceCodePolicy.shouldRewriteCloudDevice("other", "myron", "pandora", "pandora"))
        assertNull(ScreenshotShellDeviceCodePolicy.shouldRewriteCloudDevice("myron", "myron", "", "pandora"))
        assertNull(ScreenshotShellDeviceCodePolicy.shouldRewriteCloudDevice("myron", "", "pandora", "pandora"))
    }

    @Test
    fun shellDeviceCodeBuiltInLookupPrefersColorAndFallsBackToBase() {
        val builtIn = mapOf<String, Long>(
            "pandora_BK" to 10L,
            "pandora" to 20L,
            "popsicle_BK" to 30L,
        )
        assertEquals(10L, ScreenshotShellDeviceCodePolicy.lookupBuiltIn("pandora", "BK", builtIn))
        assertEquals(10L, ScreenshotShellDeviceCodePolicy.lookupBuiltIn(" pandora ", " BK ", builtIn))
        assertEquals(20L, ScreenshotShellDeviceCodePolicy.lookupBuiltIn("pandora", "ZZ", builtIn))
        assertEquals(20L, ScreenshotShellDeviceCodePolicy.lookupBuiltIn("pandora", null, builtIn))
        assertEquals(20L, ScreenshotShellDeviceCodePolicy.lookupBuiltIn("pandora", "  ", builtIn))
        assertNull(ScreenshotShellDeviceCodePolicy.lookupBuiltIn("unknown", "BK", builtIn))
        assertNull(ScreenshotShellDeviceCodePolicy.lookupBuiltIn("", "BK", builtIn))
        assertNull(ScreenshotShellDeviceCodePolicy.lookupBuiltIn("bad code", "BK", builtIn))
    }
}
