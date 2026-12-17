package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapsuleHapticsTest {

    @Test fun unconfiguredGesturesAreNotHandled() {
        assertFalse(CapsuleHaptics.shouldHandleClick(hasTapAction = false, passedToShade = false))
        assertFalse(CapsuleHaptics.shouldHandleLongPress(hasLongPressAction = false, passedToShade = false))
        assertFalse(CapsuleHaptics.shouldHandleClick(hasTapAction = true, passedToShade = true))
        assertFalse(CapsuleHaptics.shouldHandleLongPress(hasLongPressAction = true, passedToShade = true))
        assertTrue(CapsuleHaptics.shouldHandleClick(hasTapAction = true, passedToShade = false))
        assertTrue(CapsuleHaptics.shouldHandleLongPress(hasLongPressAction = true, passedToShade = false))
    }

    @Test fun feedbackRequiresHandledActionAndHapticToggle() {
        // 未处理（未配置动作或事件已交给控制中心）不得产生触感。
        assertFalse(CapsuleHaptics.shouldTriggerClickFeedback(handled = false, hasTapAction = true, hapticEnabled = true))
        assertFalse(CapsuleHaptics.shouldTriggerLongPressFeedback(handled = false, hasLongPressAction = true, hapticEnabled = true))
        // 关闭触感时完全不触发。
        assertFalse(CapsuleHaptics.shouldTriggerClickFeedback(handled = true, hasTapAction = true, hapticEnabled = false))
        assertFalse(CapsuleHaptics.shouldTriggerLongPressFeedback(handled = true, hasLongPressAction = true, hapticEnabled = false))
        // 有对应动作且已处理、触感开启：恰好由视图触发一次。
        assertTrue(CapsuleHaptics.shouldTriggerClickFeedback(handled = true, hasTapAction = true, hapticEnabled = true))
        assertTrue(CapsuleHaptics.shouldTriggerLongPressFeedback(handled = true, hasLongPressAction = true, hapticEnabled = true))
        // 无对应动作时即使 handled=true 也不触发。
        assertFalse(CapsuleHaptics.shouldTriggerClickFeedback(handled = true, hasTapAction = false, hapticEnabled = true))
        assertFalse(CapsuleHaptics.shouldTriggerLongPressFeedback(handled = true, hasLongPressAction = false, hapticEnabled = true))
    }

    @Test fun systemLongPressHapticIsSuppressedOnlyWhileGuarded() {
        assertFalse(CapsuleHaptics.shouldSuppressSystemHaptic(suppressingSystemLongPressHaptic = false))
        assertTrue(CapsuleHaptics.shouldSuppressSystemHaptic(suppressingSystemLongPressHaptic = true))
    }
}
