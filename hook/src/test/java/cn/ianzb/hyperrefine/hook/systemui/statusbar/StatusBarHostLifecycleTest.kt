package cn.ianzb.hyperrefine.hook.systemui.statusbar

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusBarHostLifecycleTest {

    @Test
    fun disabledHostRestoresOnlyOnceAndNeverListens() {
        val lifecycle = StatusBarHostLifecycle()
        val first = lifecycle.onRefresh(enabled = false, attachedToWindow = false)
        assertFalse(first.startListening)
        assertFalse(first.stopListening)
        assertTrue(first.restore)
        assertFalse(lifecycle.listening)

        val second = lifecycle.onRefresh(enabled = false, attachedToWindow = true)
        assertFalse(second.startListening)
        assertFalse(second.stopListening)
        assertFalse(second.restore)
        assertFalse(lifecycle.listening)
    }

    @Test
    fun detachedEnabledHostWaitsForAttachThenStartsListeningOnce() {
        val lifecycle = StatusBarHostLifecycle()
        val detached = lifecycle.onRefresh(enabled = true, attachedToWindow = false)
        assertFalse(detached.startListening)
        assertFalse(detached.restore)
        assertFalse(lifecycle.listening)

        val attached = lifecycle.onRefresh(enabled = true, attachedToWindow = true)
        assertTrue(attached.startListening)
        assertFalse(attached.stopListening)
        assertFalse(attached.restore)
        assertTrue(lifecycle.listening)

        val repeated = lifecycle.onRefresh(enabled = true, attachedToWindow = true)
        assertFalse(repeated.startListening)
        assertTrue(lifecycle.listening)
    }

    @Test
    fun detachStopsOnceAndRemountRestartsWithoutRestore() {
        val lifecycle = StatusBarHostLifecycle()
        assertTrue(lifecycle.onRefresh(enabled = true, attachedToWindow = true).startListening)

        assertTrue(lifecycle.onDetached())
        assertFalse(lifecycle.listening)
        assertFalse(lifecycle.onDetached())

        val remounted = lifecycle.onRefresh(enabled = true, attachedToWindow = true)
        assertTrue(remounted.startListening)
        assertFalse(remounted.restore)
        assertTrue(lifecycle.listening)
    }

    @Test
    fun disableStopsListeningAndRestoresAgainAfterReenable() {
        val lifecycle = StatusBarHostLifecycle()
        assertTrue(lifecycle.onRefresh(enabled = true, attachedToWindow = true).startListening)

        val disabled = lifecycle.onRefresh(enabled = false, attachedToWindow = true)
        assertFalse(disabled.startListening)
        assertTrue(disabled.stopListening)
        assertTrue(disabled.restore)
        assertFalse(lifecycle.listening)

        val disabledAgain = lifecycle.onRefresh(enabled = false, attachedToWindow = true)
        assertFalse(disabledAgain.stopListening)
        assertFalse(disabledAgain.restore)

        val enabled = lifecycle.onRefresh(enabled = true, attachedToWindow = true)
        assertTrue(enabled.startListening)
        assertFalse(enabled.restore)

        val disabledSecondTime = lifecycle.onRefresh(enabled = false, attachedToWindow = true)
        assertTrue(disabledSecondTime.stopListening)
        assertTrue(disabledSecondTime.restore)
    }

    @Test
    fun detachWhileDisabledDoesNotDoubleRestoreOnReenable() {
        val lifecycle = StatusBarHostLifecycle()
        assertTrue(lifecycle.onRefresh(enabled = true, attachedToWindow = true).startListening)
        assertTrue(lifecycle.onDetached())
        assertTrue(lifecycle.onRefresh(enabled = false, attachedToWindow = false).restore)
        assertFalse(lifecycle.onRefresh(enabled = false, attachedToWindow = false).restore)

        val enabledDetached = lifecycle.onRefresh(enabled = true, attachedToWindow = false)
        assertFalse(enabledDetached.startListening)
        assertFalse(enabledDetached.restore)
        assertTrue(lifecycle.onRefresh(enabled = true, attachedToWindow = true).startListening)
    }
}
