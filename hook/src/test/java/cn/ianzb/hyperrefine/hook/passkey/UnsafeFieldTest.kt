package cn.ianzb.hyperrefine.hook.passkey

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnsafeFieldTest {

    private class Holder {
        @JvmField var flag: Boolean = false
        @JvmField var number: Int = 0
        @JvmField var text: String? = null
    }

    @Test
    fun writesNonFinalFieldsThroughReflectionPath() {
        val holder = Holder()
        val flagField = Holder::class.java.getDeclaredField("flag")
        val numberField = Holder::class.java.getDeclaredField("number")
        val textField = Holder::class.java.getDeclaredField("text")

        assertTrue(UnsafeField.setBoolean(flagField, holder, true))
        assertEquals(true, holder.flag)
        assertTrue(UnsafeField.setInt(numberField, holder, 42))
        assertEquals(42, holder.number)
        assertTrue(UnsafeField.setObject(textField, holder, "value"))
        assertEquals("value", holder.text)
    }

    @Test
    fun missingTargetOrImpossibleWriteReturnsFalse() {
        val flagField = Holder::class.java.getDeclaredField("flag")
        assertFalse(UnsafeField.setBoolean(flagField, null, true))
        assertFalse(UnsafeField.setInt(Holder::class.java.getDeclaredField("number"), null, 1))
        assertFalse(UnsafeField.setObject(Holder::class.java.getDeclaredField("text"), null, "x"))
    }
}
