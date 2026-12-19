package cn.ianzb.hyperrefine.hook.xposed

import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ReflectTest {

    private class StringOnly(val value: String?)

    @Test
    fun nullArgumentDoesNotPoisonCachedConstructorForRealArguments() {
        val fromNull = Reflect.newInstance(StringOnly::class.java, null) as StringOnly
        assertNull(fromNull.value)

        assertThrows(NoSuchMethodException::class.java) {
            Reflect.newInstance(StringOnly::class.java, Any())
        }
    }
}
