package cn.ianzb.hyperrefine.hook.voiceassist

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.RectF
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LongPressHomeIntentBallHookTest {

    @Test
    fun resolvesLegacyAndModernServiceEntries() {
        assertEquals(
            "processIntent",
            LongPressHomeIntentBallHook.findServiceEntry(FakeLegacyService::class.java)?.name,
        )
        assertEquals(
            "A0",
            LongPressHomeIntentBallHook.findServiceEntry(FakeModernService::class.java)?.name,
        )
    }

    @Test
    fun rejectsUnrelatedIntentEntryMethods() {
        assertTrue(
            LongPressHomeIntentBallHook.isModernServiceEntry(
                FakeModernService::class.java.getDeclaredMethod("A0", Intent::class.java),
            ),
        )
        assertFalse(
            LongPressHomeIntentBallHook.isModernServiceEntry(
                FakeModernService::class.java.getDeclaredMethod("helper", Intent::class.java),
            ),
        )
        assertFalse(
            LongPressHomeIntentBallHook.isModernServiceEntry(
                FakeModernService::class.java.getDeclaredMethod("staticA0", Intent::class.java),
            ),
        )
    }

    @Test
    fun resolvesLegacyAndModernScreenRecognitionEntries() {
        val legacy = LongPressHomeIntentBallHook.findScreenRecognitionEntry(
            FakeLegacyScreenRecognitionHelper::class.java,
        )
        assertEquals("startScreenRecognition", legacy?.name)
        assertTrue(
            LongPressHomeIntentBallHook.isModernScreenRecognitionShape(
                FakeModernScreenRecognitionHelper::class.java.getDeclaredMethod(
                    "Z",
                    Bitmap::class.java,
                    String::class.java,
                    RectF::class.java,
                    Any::class.java,
                    Integer::class.java,
                ),
            ),
        )
        assertNotNull(LongPressHomeIntentBallHook.SCREEN_RECOGNITION_HELPER_CLASSES.firstOrNull())
    }
}

private class FakeLegacyService {
    @Suppress("unused")
    fun processIntent(intent: Intent) = Unit
}

private class FakeModernService {
    @Suppress("unused")
    fun A0(intent: Intent) = Unit

    @Suppress("unused")
    fun helper(intent: Intent) = Unit

    companion object {
        @JvmStatic
        fun staticA0(intent: Intent) = Unit
    }
}

private class FakeLegacyScreenRecognitionHelper {
    @Suppress("unused")
    fun startScreenRecognition(
        bitmap: Bitmap,
        origin: String,
        rect: RectF,
        nav: Any,
        extra: Any,
    ): Boolean = false
}

private class FakeModernScreenRecognitionHelper {
    @Suppress("unused")
    fun Z(
        bitmap: Bitmap,
        origin: String,
        rect: RectF,
        nav: Any?,
        extra: Int?,
    ): Boolean = false
}
