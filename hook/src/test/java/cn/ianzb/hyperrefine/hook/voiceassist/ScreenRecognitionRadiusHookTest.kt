package cn.ianzb.hyperrefine.hook.voiceassist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenRecognitionRadiusHookTest {

    @Test
    fun findsModernStartMethodByFunction0Signature() {
        val method = ScreenRecognitionRadiusHook.findStartMethod(FakeModernClipImageView::class.java)
        assertNotNull(method)
        assertEquals("r", method?.name)
        assertEquals(3, method?.parameterCount)
    }

    @Test
    fun prefersLegacyStartAnimationMethodName() {
        val method = ScreenRecognitionRadiusHook.findStartMethod(FakeLegacyClipImageView::class.java)
        assertEquals("startAnimation", method?.name)
    }

    @Test
    fun ignoresStaticHelpersAndUnrelatedMethods() {
        val method = ScreenRecognitionRadiusHook.findStartMethod(FakeMixedClipImageView::class.java)
        assertEquals("r", method?.name)
    }

    @Test
    fun readsModernFieldConfigAndRebuildsWithNewCorners() {
        val original = ModernConfig(1080, 2340, 12, 24, 48, 1.8f, 24f, 420L)
        val values = ScreenRecognitionRadiusHook.readConfig(original)
        assertNotNull(values)
        assertEquals(1080, values?.targetWidth)
        assertEquals(2340, values?.targetHeight)
        assertEquals(12, values?.topCropPx)
        assertEquals(24, values?.bottomCropPx)
        assertEquals(48, values?.topMarginPx)
        assertEquals(1.8f, values?.startCornerDp)
        assertEquals(24f, values?.endCornerDp)
        assertEquals(420L, values?.duration)

        val rebuilt = ScreenRecognitionRadiusHook.rebuildConfig(original, 19.6f, 24f) as ModernConfig
        assertEquals(1080, rebuilt.a)
        assertEquals(2340, rebuilt.b)
        assertEquals(12, rebuilt.c)
        assertEquals(24, rebuilt.d)
        assertEquals(48, rebuilt.e)
        assertEquals(19.6f, rebuilt.f)
        assertEquals(24f, rebuilt.g)
        assertEquals(420L, rebuilt.h)
    }

    @Test
    fun readsLegacyNamedGetterConfigAndRebuilds() {
        val original = LegacyConfig(1080, 2340, 12, 24, 48, 1.8f, 24f, 420L)
        val values = ScreenRecognitionRadiusHook.readConfig(original)
        assertNotNull(values)
        assertEquals(1080, values?.targetWidth)
        assertEquals(1.8f, values?.startCornerDp)

        val rebuilt = ScreenRecognitionRadiusHook.rebuildConfig(original, 19.6f, 24f) as LegacyConfig
        assertEquals(19.6f, rebuilt.getStartCornerDp())
        assertEquals(24f, rebuilt.getEndCornerDp())
        assertEquals(1080, rebuilt.getTargetWidth())
        assertEquals(420L, rebuilt.getDuration())
    }

    @Test
    fun rejectsConfigWithMismatchedFieldTypes() {
        assertNull(ScreenRecognitionRadiusHook.readConfig(WrongConfig(1, 2, 3, 4, 5, 6f, 7f, 8)))
    }
}

class FakeModernClipImageView {
    fun r(onStart: () -> Unit, onEnd: () -> Unit, config: ModernConfig) = Unit
}

class FakeLegacyClipImageView {
    fun startAnimation(onStart: () -> Unit, onEnd: () -> Unit, config: LegacyConfig) = Unit
}

class FakeMixedClipImageView {
    fun r(onStart: () -> Unit, onEnd: () -> Unit, config: ModernConfig) = Unit

    companion object {
        @JvmStatic
        fun staticHelper(onStart: () -> Unit, onEnd: () -> Unit, config: ModernConfig) = Unit
    }
}

class ModernConfig(
    @JvmField val a: Int,
    @JvmField val b: Int,
    @JvmField val c: Int,
    @JvmField val d: Int,
    @JvmField val e: Int,
    @JvmField val f: Float,
    @JvmField val g: Float,
    @JvmField val h: Long,
)

class LegacyConfig(
    private val targetWidth: Int,
    private val targetHeight: Int,
    private val topCropPx: Int,
    private val bottomCropPx: Int,
    private val topMarginPx: Int,
    private val startCornerDp: Float,
    private val endCornerDp: Float,
    private val duration: Long,
) {
    fun getTargetWidth(): Int = targetWidth
    fun getTargetHeight(): Int = targetHeight
    fun getTopCropPx(): Int = topCropPx
    fun getBottomCropPx(): Int = bottomCropPx
    fun getTopMarginPx(): Int = topMarginPx
    fun getStartCornerDp(): Float = startCornerDp
    fun getEndCornerDp(): Float = endCornerDp
    fun getDuration(): Long = duration
}

class WrongConfig(
    val a: Int,
    val b: Int,
    val c: Int,
    val d: Int,
    val e: Int,
    val f: Float,
    val g: Float,
    val h: Int,
)
