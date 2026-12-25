package cn.ianzb.hyperrefine.hook.connect.mirror

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MirrorConnectCompatTest {

    @Test
    fun selectsNewestSinkEntryWhileKeepingLegacyFallbacks() {
        assertEquals(SinkEntryKind.NEW, resolveSinkEntryKind(true, true, true))
        assertEquals(SinkEntryKind.MODERN, resolveSinkEntryKind(false, true, true))
        assertEquals(SinkEntryKind.LEGACY, resolveSinkEntryKind(false, false, true))
        assertNull(resolveSinkEntryKind(false, false, false))
    }

    @Test
    fun detectsNativeBubbleControllerByCoreMethods() {
        assertTrue(isNativeBubbleControllerMethods(setOf("q", "j", "l")))
        assertTrue(isNativeBubbleControllerMethods(setOf("p", "j", "l")))
        assertFalse(isNativeBubbleControllerMethods(setOf("q", "j")))
        assertFalse(isNativeBubbleControllerMethods(setOf("p", "l")))
        assertFalse(isNativeBubbleControllerMethods(emptySet()))
    }

    @Test
    fun recognizesLegacyAndCurrentVideoSinkFpsOptions() {
        assertTrue(isMirrorFpsSinkOption(259))
        assertTrue(isMirrorFpsSinkOption(1048579))
        assertTrue(isMirrorFpsSinkOption(1048586))

        assertFalse(isMirrorFpsSinkOption(null))
        assertFalse(isMirrorFpsSinkOption(258))
        assertFalse(isMirrorFpsSinkOption(1048578))
        assertFalse(isMirrorFpsSinkOption(1048580))
        assertFalse(isMirrorFpsSinkOption(1048585))
    }

    @Test
    fun choosesNewLayoutClassesForConfigEncoderAndCapture() {
        assertEquals(
            listOf("D3.L"),
            mirrorDisplayConfigClassNames(newLayout = true, currentLayout = false, modern = true).toList(),
        )
        assertEquals(
            listOf("D3.L\$b"),
            mirrorDisplayConfigBuilderClassNames(newLayout = true, currentLayout = false, modern = true).toList(),
        )
        assertEquals(
            listOf("F3.H"),
            mirrorEncoderClassNames(newLayout = true, currentLayout = false, modern = true).toList(),
        )
        assertEquals(
            listOf("D3.A", "D3.m"),
            mirrorStartCaptureClassNames(newLayout = true, currentLayout = false, modern = true).toList(),
        )
    }

    @Test
    fun keepsPreviousLayoutClassResolutionUnchanged() {
        assertEquals(
            listOf("E3.L"),
            mirrorDisplayConfigClassNames(newLayout = false, currentLayout = true, modern = true).toList(),
        )
        assertEquals(
            listOf("G3.H"),
            mirrorEncoderClassNames(newLayout = false, currentLayout = true, modern = true).toList(),
        )
        assertEquals(
            listOf("E3.A", "E3.m"),
            mirrorStartCaptureClassNames(newLayout = false, currentLayout = true, modern = true).toList(),
        )
        assertEquals(
            listOf("s3.I", "r3.J"),
            mirrorDisplayConfigClassNames(newLayout = false, currentLayout = false, modern = true).toList(),
        )
        assertEquals(
            listOf("u3.H", "t3.H"),
            mirrorEncoderClassNames(newLayout = false, currentLayout = false, modern = true).toList(),
        )
        assertEquals(
            listOf("s3.z", "s3.m", "r3.A", "r3.m"),
            mirrorStartCaptureClassNames(newLayout = false, currentLayout = false, modern = true).toList(),
        )
        assertEquals(
            listOf("r3.J", "s3.I"),
            mirrorDisplayConfigClassNames(newLayout = false, currentLayout = false, modern = false).toList(),
        )
        assertEquals(
            listOf("t3.H", "u3.H"),
            mirrorEncoderClassNames(newLayout = false, currentLayout = false, modern = false).toList(),
        )
        assertEquals(
            listOf("r3.A", "r3.m", "s3.z", "s3.m"),
            mirrorStartCaptureClassNames(newLayout = false, currentLayout = false, modern = false).toList(),
        )
    }

    @Test
    fun extractsNativeSizeFromNewEntryAndResizeSignatures() {
        assertEquals(
            listOf(1080, 1920),
            MirrorCompat.extractNativeSize(arrayOf<Any?>(true, 1080, 1920))?.toList(),
        )
        assertEquals(
            listOf(1080, 1920),
            MirrorCompat.extractNativeSize(arrayOf<Any?>(1080, 1920, true))?.toList(),
        )
        assertNull(MirrorCompat.extractNativeSize(arrayOf<Any?>(true)))
    }
}
