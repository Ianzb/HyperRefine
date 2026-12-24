package cn.ianzb.hyperrefine.hook.xposed

import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ReflectTest {

    private class StringOnly(val value: String?)

    private class LoaderArgReceiver {
        fun choose(arg: ReflectCacheArgFixture): String = "typed"
        fun choose(arg: Any): String = "any"
    }

    private class LoaderArgConstructor {
        val picked: String

        constructor(arg: ReflectCacheArgFixture) {
            picked = "typed"
        }

        constructor(arg: Any) {
            picked = "any"
        }
    }

    private class IsolatedClassLoader(
        private val bytes: ByteArray,
        private val className: String,
    ) : ClassLoader(null) {
        fun define(): Class<*> = defineClass(className, bytes, 0, bytes.size)
    }

    private open class Parent(val baseValue: String)

    private class Child(
        val childValue: String,
        val inherited: String = "inherited",
    ) : Parent("parent") {
        fun overload(value: String): String = "text:$value"
        fun overload(value: Int): String = "int:$value"

        companion object {
            @JvmStatic
            fun staticEcho(value: String): String = "static:$value"
        }
    }

    @Test
    fun nullArgumentDoesNotPoisonCachedConstructorForRealArguments() {
        val fromNull = Reflect.newInstance(StringOnly::class.java, null) as StringOnly
        assertNull(fromNull.value)

        assertThrows(NoSuchMethodException::class.java) {
            Reflect.newInstance(StringOnly::class.java, Any())
        }
    }

    @Test
    fun fieldAndMethodCachesRemainCorrectAcrossClassesAndOverloads() {
        val first = Child("one")
        val second = Child("two")
        assertEquals("one", Reflect.getObjectField(first, "childValue"))
        assertEquals("two", Reflect.getObjectField(second, "childValue"))
        assertEquals("parent", Reflect.getObjectField(first, "baseValue"))
        assertEquals("inherited", Reflect.getObjectField(first, "inherited"))

        Reflect.setObjectField(first, "inherited", "updated")
        assertEquals("updated", Reflect.getObjectField(first, "inherited"))

        assertEquals("text:a", Reflect.callMethod(first, "overload", "a"))
        assertEquals("int:7", Reflect.callMethod(first, "overload", 7))
        assertEquals("text:b", Reflect.callMethod(first, "overload", "b"))
        assertEquals("static:z", Reflect.callStaticMethod(Child::class.java, "staticEcho", "z"))

        assertEquals(
            Child::class.java.getDeclaredField("childValue").name,
            Reflect.findField(Child::class.java, "childValue").name,
        )
    }

    @Test
    fun sameNameParameterClassesFromDifferentLoadersDoNotCollideInCaches() {
        val className = ReflectCacheArgFixture::class.java.name
        val resource = "/${className.replace('.', '/')}.class"
        val bytes = ReflectTest::class.java.getResourceAsStream(resource)!!.use { it.readBytes() }
        val isolatedA = IsolatedClassLoader(bytes, className).define()
        val isolatedB = IsolatedClassLoader(bytes, className).define()
        assertNotSame(ReflectCacheArgFixture::class.java, isolatedA)
        assertNotSame(isolatedA, isolatedB)
        assertEquals(isolatedA.name, isolatedB.name)
        val isolatedArg = isolatedA.getDeclaredConstructor().newInstance()
        val isolatedArgB = isolatedB.getDeclaredConstructor().newInstance()

        val receiver = LoaderArgReceiver()
        assertEquals("typed", Reflect.callMethod(receiver, "choose", ReflectCacheArgFixture()))
        assertEquals("any", Reflect.callMethod(receiver, "choose", isolatedArg))
        assertEquals("any", Reflect.callMethod(receiver, "choose", isolatedArgB))
        assertEquals("typed", Reflect.callMethod(receiver, "choose", ReflectCacheArgFixture()))

        val typed = Reflect.newInstance(
            LoaderArgConstructor::class.java,
            ReflectCacheArgFixture(),
        ) as LoaderArgConstructor
        assertEquals("typed", typed.picked)
        val fallback = Reflect.newInstance(
            LoaderArgConstructor::class.java,
            isolatedArg,
        ) as LoaderArgConstructor
        assertEquals("any", fallback.picked)
    }

    @Test
    fun cachesUseClassValueAndThreadSlotsDoNotRetainPluginClasses() {
        val cacheFields = listOf("fieldCache", "inheritedFieldCache", "methodCache", "constructorCache")
        cacheFields.forEach { name ->
            val field = Reflect::class.java.getDeclaredField(name).apply { isAccessible = true }
            val value = field.get(Reflect)
            assertTrue("$name must be ClassValue", value is ClassValue<*>)
            assertFalse(
                "$name must not be a strong Class map",
                ConcurrentHashMap::class.java.isAssignableFrom(field.type),
            )
        }

        val probe = Child("probe")
        Reflect.getObjectField(probe, "baseValue")
        Reflect.callMethod(probe, "overload", "x")

        listOf("lastMethod", "lastField").forEach { name ->
            val field = Reflect::class.java.getDeclaredField(name).apply { isAccessible = true }
            val threadLocal = field.get(Reflect) as ThreadLocal<*>
            val slots = threadLocal.get()
            val array = slots as? Array<*> ?: error("$name slots must be an Array")
            assertNull("$name slots must be bootstrap classes", array.javaClass.classLoader)
            array.forEach { entry ->
                if (entry != null) {
                    assertTrue(
                        "$name retains non-bootstrap entry ${entry.javaClass.name}",
                        entry is WeakReference<*> || entry is String ||
                            entry is Boolean || entry is Int,
                    )
                }
            }
        }
    }
}
