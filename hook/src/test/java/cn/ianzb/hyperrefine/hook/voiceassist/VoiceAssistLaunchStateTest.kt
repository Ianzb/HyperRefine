package cn.ianzb.hyperrefine.hook.voiceassist

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceAssistLaunchStateTest {

    @Test
    fun matchesRawAndCompositeDoubleClickGestureLineOrigins() {
        assertTrue(
            VoiceAssistLaunchState.matchesDoubleClickGestureLine(
                "double_click_fullscreen_gesture_line",
            ),
        )
        assertTrue(
            VoiceAssistLaunchState.matchesDoubleClickGestureLine(
                "double_click_and_long_click_fullscreen_gesture_line",
            ),
        )
        assertTrue(
            VoiceAssistLaunchState.matchesDoubleClickGestureLine(
                "android.intent.action.ASSIST&&double_click_gesture_line_wake_up",
            ),
        )
        assertFalse(
            VoiceAssistLaunchState.matchesDoubleClickGestureLine(
                "long_press_fullscreen_gesture_line",
            ),
        )
        assertFalse(VoiceAssistLaunchState.matchesDoubleClickGestureLine("none"))
        assertFalse(VoiceAssistLaunchState.matchesDoubleClickGestureLine(""))
        assertFalse(VoiceAssistLaunchState.matchesDoubleClickGestureLine(null))
    }

    @Test
    fun ignoresPlaceholderNewOriginValues() {
        assertFalse(VoiceAssistLaunchState.isUsableNewOrigin(null))
        assertFalse(VoiceAssistLaunchState.isUsableNewOrigin(""))
        assertFalse(VoiceAssistLaunchState.isUsableNewOrigin("   "))
        assertFalse(VoiceAssistLaunchState.isUsableNewOrigin("none"))
        assertFalse(VoiceAssistLaunchState.isUsableNewOrigin("NONE"))
        assertTrue(
            VoiceAssistLaunchState.isUsableNewOrigin(
                "double_click_fullscreen_gesture_line",
            ),
        )
    }
}
