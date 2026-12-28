package cn.ianzb.hyperrefine.hook.contentextension

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RearScreenPinPolicyTest {

    @Test
    fun tempImageFileNameUsesFixedPrefixAndSuffix() {
        assertEquals("taplus_rear_screen_1700000000000.png", RearScreenPinPolicy.tempImageFileName(1700000000000L))
        assertTrue(RearScreenPinPolicy.isOwnImageFileName("taplus_rear_screen_1700000000000.png"))
    }

    @Test
    fun ownImageFileNameRequiresExactPrefixSuffixAndNoPathSeparators() {
        assertFalse(RearScreenPinPolicy.isOwnImageFileName(null))
        assertFalse(RearScreenPinPolicy.isOwnImageFileName(""))
        assertFalse(RearScreenPinPolicy.isOwnImageFileName("screenshot_1.png"))
        assertFalse(RearScreenPinPolicy.isOwnImageFileName("taplus_rear_screen_1.jpg"))
        assertFalse(RearScreenPinPolicy.isOwnImageFileName("taplus_rear_screen_1.PNG"))
        assertFalse(RearScreenPinPolicy.isOwnImageFileName("TAPLUS_REAR_SCREEN_1.png"))
        assertFalse(RearScreenPinPolicy.isOwnImageFileName("taplus_rear_screen_/1.png"))
        assertFalse(RearScreenPinPolicy.isOwnImageFileName("taplus_rear_screen_\\1.png"))
        assertFalse(RearScreenPinPolicy.isOwnImageFileName("taplus_rear_screen_${"1".repeat(130)}.png"))
        assertTrue(RearScreenPinPolicy.isOwnImageFileName("taplus_rear_screen_1.png"))
    }

    @Test
    fun allowedImageUriOnlyAcceptsMediaStoreExternalImageEntries() {
        assertTrue(RearScreenPinPolicy.isAllowedImageUri("content", "media", "/external/images/media/123"))
        assertTrue(RearScreenPinPolicy.isAllowedImageUri("CONTENT", "media", "/external/images/media/1"))
        assertFalse(RearScreenPinPolicy.isAllowedImageUri(null, "media", "/external/images/media/123"))
        assertFalse(RearScreenPinPolicy.isAllowedImageUri("file", "media", "/external/images/media/123"))
        assertFalse(RearScreenPinPolicy.isAllowedImageUri("content", "com.example.provider", "/external/images/media/123"))
        assertFalse(RearScreenPinPolicy.isAllowedImageUri("content", "media", null))
        assertFalse(RearScreenPinPolicy.isAllowedImageUri("content", "media", "/external/images/media/"))
        assertFalse(RearScreenPinPolicy.isAllowedImageUri("content", "media", "/external/images/media/abc"))
        assertFalse(RearScreenPinPolicy.isAllowedImageUri("content", "media", "/external/images/media/1/2"))
        assertFalse(RearScreenPinPolicy.isAllowedImageUri("content", "media", "/external/images/media/1 "))
        assertFalse(RearScreenPinPolicy.isAllowedImageUri("content", "media", "/external/audio/media/1"))
        assertFalse(RearScreenPinPolicy.isAllowedImageUri("content", "media", "/external/images/media/1/pin"))
    }

    @Test
    fun imageSizeMustBeWithinPositiveBound() {
        assertTrue(RearScreenPinPolicy.isValidImageSize(1L))
        assertTrue(RearScreenPinPolicy.isValidImageSize(RearScreenPinProtocol.MAX_IMAGE_BYTES))
        assertFalse(RearScreenPinPolicy.isValidImageSize(null))
        assertFalse(RearScreenPinPolicy.isValidImageSize(0L))
        assertFalse(RearScreenPinPolicy.isValidImageSize(-1L))
        assertFalse(RearScreenPinPolicy.isValidImageSize(RearScreenPinProtocol.MAX_IMAGE_BYTES + 1L))
    }

    @Test
    fun imageMetadataRequiresOwnNameAndValidSize() {
        assertTrue(RearScreenPinPolicy.isValidImageMetadata("taplus_rear_screen_1.png", 1024L))
        assertFalse(RearScreenPinPolicy.isValidImageMetadata("other.png", 1024L))
        assertFalse(RearScreenPinPolicy.isValidImageMetadata(null, 1024L))
        assertFalse(RearScreenPinPolicy.isValidImageMetadata("taplus_rear_screen_1.png", 0L))
        assertFalse(RearScreenPinPolicy.isValidImageMetadata("taplus_rear_screen_1.png", null))
    }

    @Test
    fun textValidationRejectsBlankAndOverlongInput() {
        assertTrue(RearScreenPinPolicy.isValidText("识屏文字"))
        assertTrue(RearScreenPinPolicy.isValidText("a".repeat(RearScreenPinProtocol.MAX_TEXT_LENGTH)))
        assertFalse(RearScreenPinPolicy.isValidText(null))
        assertFalse(RearScreenPinPolicy.isValidText(""))
        assertFalse(RearScreenPinPolicy.isValidText("   \n\t"))
        assertFalse(RearScreenPinPolicy.isValidText("a".repeat(RearScreenPinProtocol.MAX_TEXT_LENGTH + 1)))
    }

    @Test
    fun staleSweepRequiresValidModifiedTimeAndAgeThreshold() {
        val now = 1_000_000_000_000L
        val ageMs = 60_000L
        val nowSec = now / 1000L

        assertTrue(RearScreenPinPolicy.isStale(now, nowSec - 60L, ageMs))
        assertTrue(RearScreenPinPolicy.isStale(now, nowSec - 61L, ageMs))
        assertFalse(RearScreenPinPolicy.isStale(now, nowSec - 59L, ageMs))
        assertFalse(RearScreenPinPolicy.isStale(now, nowSec + 1L, ageMs))
        assertFalse(RearScreenPinPolicy.isStale(now, 0L, ageMs))
        assertFalse(RearScreenPinPolicy.isStale(0L, nowSec - 60L, ageMs))
        assertFalse(RearScreenPinPolicy.isStale(now, nowSec - 60L, 0L))
    }

    @Test
    fun cleanupDelaysAreOrderedAndLeftoverAgeIsLongEnough() {
        assertTrue(RearScreenPinProtocol.SENDER_CLEANUP_DELAY_MS > 0L)
        assertTrue(RearScreenPinProtocol.RECEIVER_CLEANUP_DELAY_MS > RearScreenPinProtocol.SENDER_CLEANUP_DELAY_MS)
        assertTrue(RearScreenPinProtocol.LEFTOVER_AGE_MS > RearScreenPinProtocol.RECEIVER_CLEANUP_DELAY_MS)
        assertTrue(RearScreenPinProtocol.MAX_TEXT_LENGTH > 0)
    }
}
