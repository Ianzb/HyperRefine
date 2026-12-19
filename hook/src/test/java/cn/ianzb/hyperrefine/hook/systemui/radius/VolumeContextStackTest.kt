package cn.ianzb.hyperrefine.hook.systemui.radius

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class VolumeContextStackTest {

    @Test
    fun nestedPushPopRestoresPreviousContextFrameByFrame() {
        val stack = VolumeContextStack()
        assertNull(stack.cc)
        assertNull(stack.expanded)

        stack.push(true, false)
        assertEquals(true, stack.cc)
        assertEquals(false, stack.expanded)

        stack.push(false, null)
        assertEquals(false, stack.cc)
        assertEquals(false, stack.expanded)

        stack.pop()
        assertEquals(true, stack.cc)
        assertEquals(false, stack.expanded)

        stack.pop()
        assertNull(stack.cc)
        assertNull(stack.expanded)

        stack.pop()
        assertNull(stack.cc)
        assertNull(stack.expanded)
    }

    @Test
    fun withContextRestoresOnNormalExitAndOnException() {
        val stack = VolumeContextStack()
        val value = stack.withContext(true, true) {
            assertEquals(true, stack.cc)
            assertEquals(true, stack.expanded)
            42
        }
        assertEquals(42, value)
        assertNull(stack.cc)
        assertNull(stack.expanded)

        val thrown = runCatching {
            stack.withContext(false, true) {
                assertEquals(false, stack.cc)
                assertEquals(true, stack.expanded)
                throw IllegalStateException("original method failed")
            }
        }.exceptionOrNull()
        assertTrue(thrown is IllegalStateException)
        assertNull(stack.cc)
        assertNull(stack.expanded)
    }

    @Test
    fun innerExceptionRestoresOnlyInnerFrameWhileOuterContextRemainsActive() {
        val stack = VolumeContextStack()
        stack.withContext(true, true) {
            val inner = runCatching {
                stack.withContext(false, false) {
                    assertEquals(false, stack.cc)
                    assertEquals(false, stack.expanded)
                    throw IllegalArgumentException("inner failed")
                }
            }
            assertTrue(inner.exceptionOrNull() is IllegalArgumentException)
            assertEquals(true, stack.cc)
            assertEquals(true, stack.expanded)
        }
        assertNull(stack.cc)
        assertNull(stack.expanded)
    }
}
