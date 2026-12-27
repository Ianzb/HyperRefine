package cn.ianzb.hyperrefine.hook.systemui.statusbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StatusBarTapValueReaderTest {

    private class GetValueFlow(private val result: Any?) {
        fun getValue(): Any? = result
    }

    private class GetFlow(private val result: Any?) {
        fun get(): Any? = result
    }

    private class ValueFieldFlow(@JvmField val value: Any?)

    private class WrapperFlow(val delegate: GetValueFlow)

    private data class FirstComponent(val first: Int)

    private class FirstGetter {
        fun getFirst(): Int = 7
    }

    private class FirstField(@JvmField val first: Int)

    @Test
    fun flowAccessor_readsGetterAndValueFieldByName() {
        val getValueAccessor = StatusBarTapValueReader.FlowAccessor(GetValueFlow::class.java)
        assertEquals(true, getValueAccessor.read(GetValueFlow(true)))
        assertNull(getValueAccessor.read(GetValueFlow(null)))

        val getAccessor = StatusBarTapValueReader.FlowAccessor(GetFlow::class.java)
        assertEquals(42, getAccessor.read(GetFlow(42)))

        val fieldAccessor = StatusBarTapValueReader.FlowAccessor(ValueFieldFlow::class.java)
        assertEquals("value", fieldAccessor.read(ValueFieldFlow("value")))
    }

    @Test
    fun readFallback_unwrapsHolderOfFlowLikeField() {
        assertEquals(5, StatusBarTapValueReader.readFallback(WrapperFlow(GetValueFlow(5))))
        assertEquals(false, StatusBarTapValueReader.readFallback(WrapperFlow(GetValueFlow(false))))
        assertNull(StatusBarTapValueReader.readFallback(WrapperFlow(GetValueFlow(null))))
        assertNull(StatusBarTapValueReader.readFallback(Any()))
    }

    @Test
    fun readFlow_fallsBackWhenAccessorCannotReadDeclaredType() {
        val accessor = StatusBarTapValueReader.FlowAccessor(WrapperFlow::class.java)
        assertEquals("ok", StatusBarTapValueReader.readFlow(accessor, WrapperFlow(GetValueFlow("ok"))))
        assertEquals(9, StatusBarTapValueReader.readFlow(null, GetValueFlow(9)))
    }

    @Test
    fun extractFirstInt_handlesIntPairAndComponentAccessors() {
        assertEquals(3, StatusBarTapValueReader.extractFirstInt(3))
        assertEquals(0x800000, StatusBarTapValueReader.extractFirstInt(0x800000 to "mask"))
        assertEquals(12, StatusBarTapValueReader.extractFirstInt(FirstComponent(12)))
        assertEquals(7, StatusBarTapValueReader.extractFirstInt(FirstGetter()))
        assertEquals(8, StatusBarTapValueReader.extractFirstInt(FirstField(8)))
        assertNull(StatusBarTapValueReader.extractFirstInt("not-a-state"))
        assertNull(StatusBarTapValueReader.extractFirstInt("x" to 1))
    }
}
