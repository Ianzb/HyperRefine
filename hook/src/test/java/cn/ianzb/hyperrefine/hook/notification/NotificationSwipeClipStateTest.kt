package cn.ianzb.hyperrefine.hook.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationSwipeClipStateTest {

    @Test
    fun activeTranslationKeepsTrackingUntilRowReturnsToRest() {
        assertFalse(NotificationSwipeClipPolicy.isActiveTranslation(0f))
        assertFalse(NotificationSwipeClipPolicy.isActiveTranslation(0.49f))
        assertFalse(NotificationSwipeClipPolicy.isActiveTranslation(-0.49f))
        assertTrue(NotificationSwipeClipPolicy.isActiveTranslation(0.5f))
        assertTrue(NotificationSwipeClipPolicy.isActiveTranslation(-0.5f))
        assertTrue(NotificationSwipeClipPolicy.isActiveTranslation(320f))
    }

    @Test
    fun transientReattachKeepsClipDisabledUntilRowLeavesWindow() {
        assertTrue(NotificationSwipeClipPolicy.keepsClipDisabled(true, false))
        assertTrue(NotificationSwipeClipPolicy.keepsClipDisabled(true, true))
        assertTrue(NotificationSwipeClipPolicy.keepsClipDisabled(false, true))
        assertFalse(NotificationSwipeClipPolicy.keepsClipDisabled(false, false))
    }

    @Test
    fun quickDismissKeepsParentFallbackAcrossTransientDetachAndReattach() {
        val state = NotificationSwipeClipState<Any>()
        val row = Any()
        val summary = Any()
        val container = Any()

        val targets = state.activate(row, summary)
        targets.add(summary)
        targets.add(container)
        assertEquals(setOf(summary, container), targets)
        assertTrue(state.isTracked(row))
        assertEquals(summary, state.parentOf(row))
        assertEquals(setOf(summary, container), state.activeTargets().toSet())

        // 移出通知组后 notificationParent 为空，动画帧仍要沿用记录的父级。
        assertTrue(state.isTracked(row))
        assertEquals(summary, state.parentOf(row))

        // transient 重新挂载后补齐当前容器目标，原父级仍保留。
        val reapplied = state.activate(row, state.parentOf(row)!!)
        reapplied.add(summary)
        reapplied.add(container)
        assertEquals(setOf(summary, container), reapplied)

        // 动画结束、子通知真正离开窗口后才清理。
        assertTrue(state.deactivate(row))
        assertFalse(state.isTracked(row))
        assertNull(state.parentOf(row))
        assertTrue(state.activeTargets().isEmpty())
        assertFalse(state.deactivate(row))
    }

    @Test
    fun sharedSummaryClippingStaysDisabledWhileAnotherChildIsActive() {
        val state = NotificationSwipeClipState<Any>()
        val summary = Any()
        val container = Any()
        val first = Any()
        val second = Any()

        state.activate(first, summary).apply {
            add(summary)
            add(container)
        }
        state.activate(second, summary).apply {
            add(summary)
            add(container)
        }

        assertTrue(state.deactivate(first))
        assertEquals(setOf(summary, container), state.activeTargets().toSet())
        assertTrue(state.deactivate(second))
        assertTrue(state.activeTargets().isEmpty())
    }

    @Test
    fun repeatedActivationOfSameChildDoesNotDuplicateTargets() {
        val state = NotificationSwipeClipState<Any>()
        val row = Any()
        val summary = Any()
        val container = Any()

        state.activate(row, summary).apply {
            add(summary)
            add(container)
        }
        state.activate(row, summary).apply {
            add(summary)
            add(container)
        }
        assertEquals(setOf(summary, container), state.activeTargets().toSet())

        assertTrue(state.deactivate(row))
        assertTrue(state.activeTargets().isEmpty())
    }
}
