package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import android.app.NotificationManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CapsuleGesturePolicyTest {

    @Test
    fun torchFirstRequestAwaitsInitialCallbackThenTogglesKnownState() {
        val state = CapsuleTorchState()
        assertTrue(state.selectCamera("0"))
        assertTrue(state.registerCallback {})
        // 首次回调到达前不能猜测状态，也不能丢弃第一次点击。
        assertEquals(CapsuleTorchRequest.AwaitState, state.requestToggle("0"))

        // 官方初始回调带来真实开启状态，生成关闭动作。
        assertEquals(
            CapsuleTorchToggle(cameraId = "0", beforeActive = true, targetActive = false),
            state.onTorchModeChanged("0", true),
        )
        assertEquals(true, state.currentState())
        assertEquals(
            CapsuleTorchRequest.Toggle(
                CapsuleTorchToggle(cameraId = "0", beforeActive = true, targetActive = false)
            ),
            state.requestToggle("0"),
        )
    }

    @Test
    fun torchRepeatedRequestsBeforeInitialCallbackCoalesceIntoOneToggle() {
        val state = CapsuleTorchState()
        state.selectCamera("0")
        state.registerCallback {}
        assertEquals(CapsuleTorchRequest.AwaitState, state.requestToggle("0"))
        assertEquals(CapsuleTorchRequest.AwaitState, state.requestToggle("0"))

        assertEquals(
            CapsuleTorchToggle(cameraId = "0", beforeActive = false, targetActive = true),
            state.onTorchModeChanged("0", false),
        )
        assertNull(state.onTorchModeChanged("0", true))
        assertEquals(true, state.currentState())
    }

    @Test
    fun torchCallbackRegistrationFailureKeepsUnregisteredAndAllowsRetry() {
        val state = CapsuleTorchState()
        state.selectCamera("0")
        var calls = 0
        assertFalse(
            state.registerCallback {
                calls++
                throw SecurityException("camera permission denied")
            },
        )
        assertFalse(state.callbackRegistered)
        assertEquals(CapsuleTorchRequest.Unavailable, state.requestToggle("0"))

        assertTrue(state.registerCallback { calls++ })
        assertTrue(state.callbackRegistered)
        assertTrue(state.registerCallback { calls++ })
        assertEquals(2, calls)
        assertEquals(CapsuleTorchRequest.AwaitState, state.requestToggle("0"))
    }

    @Test
    fun torchUnknownStateNeverPlansToggle() {
        val state = CapsuleTorchState()
        state.selectCamera("0")
        assertEquals(CapsuleTorchRequest.Unavailable, state.requestToggle("0"))

        assertTrue(state.registerCallback {})
        assertEquals(CapsuleTorchRequest.AwaitState, state.requestToggle("0"))
        assertNull(state.onTorchModeChanged("1", true))
        assertFalse(state.onTorchModeUnavailable("1"))
        assertNull(state.currentState())
        assertTrue(state.cancelPending("0"))
        assertFalse(state.cancelPending("0"))
    }

    @Test
    fun torchCallbackStateIsAuthoritativeAndUnavailableCancelsPending() {
        val state = CapsuleTorchState()
        state.selectCamera("0")
        state.registerCallback {}
        assertNull(state.onTorchModeChanged("0", true))
        assertEquals(true, state.currentState())
        assertNull(state.onTorchModeChanged("0", false))
        assertEquals(false, state.currentState())

        state.onTorchModeUnavailable("0")
        assertNull(state.currentState())
        assertEquals(CapsuleTorchRequest.AwaitState, state.requestToggle("0"))
        assertTrue(state.onTorchModeUnavailable("0"))
        assertNull(state.currentState())
        assertEquals(CapsuleTorchRequest.AwaitState, state.requestToggle("0"))
        assertEquals(
            CapsuleTorchToggle(cameraId = "0", beforeActive = true, targetActive = false),
            state.onTorchModeChanged("0", true),
        )
    }

    @Test
    fun torchTargetCameraChangeClearsStateAndPending() {
        val state = CapsuleTorchState()
        state.selectCamera("0")
        state.registerCallback {}
        assertEquals(CapsuleTorchRequest.AwaitState, state.requestToggle("0"))

        assertTrue(state.selectCamera("1"))
        assertFalse(state.selectCamera("1"))
        assertNull(state.onTorchModeChanged("0", true))
        assertNull(state.currentState())
        assertNull(state.onTorchModeChanged("1", true))
        assertEquals(true, state.currentState())
        assertEquals(
            CapsuleTorchRequest.Toggle(
                CapsuleTorchToggle(cameraId = "1", beforeActive = true, targetActive = false)
            ),
            state.requestToggle("1"),
        )
    }

    @Test
    fun dndOfficialConstantsStopUnknownStateToggle() {
        assertEquals(0, NotificationManager.INTERRUPTION_FILTER_UNKNOWN)
        assertNull(CapsuleDndPolicy.isActive(NotificationManager.INTERRUPTION_FILTER_UNKNOWN))
        assertNull(CapsuleDndPolicy.toggleTarget(NotificationManager.INTERRUPTION_FILTER_UNKNOWN))

        assertEquals(false, CapsuleDndPolicy.isActive(NotificationManager.INTERRUPTION_FILTER_ALL))
        assertEquals(true, CapsuleDndPolicy.toggleTarget(NotificationManager.INTERRUPTION_FILTER_ALL))

        assertEquals(true, CapsuleDndPolicy.isActive(NotificationManager.INTERRUPTION_FILTER_PRIORITY))
        assertEquals(false, CapsuleDndPolicy.toggleTarget(NotificationManager.INTERRUPTION_FILTER_PRIORITY))

        assertEquals(true, CapsuleDndPolicy.isActive(NotificationManager.INTERRUPTION_FILTER_NONE))
        assertEquals(true, CapsuleDndPolicy.isActive(NotificationManager.INTERRUPTION_FILTER_ALARMS))
    }
}
