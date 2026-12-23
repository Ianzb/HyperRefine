package cn.ianzb.hyperrefine.hook.xposed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HookExtTest {

    private open class Parent {
        private val inheritedField: String = "p"
        protected fun inheritedMethod(a: Int): String = "a=$a"
        open fun overridden(x: Int): Int = x + 1
    }

    private class Child : Parent() {
        override fun overridden(x: Int): Int = x + 2
        fun onlyDeclared(): Boolean = true
    }

    private class Fields {
        companion object {
            @JvmStatic
            var mutableInt: Int = 5

            @JvmStatic
            val finalInt: Int = 9

            @JvmStatic
            var mutableBool: Boolean = false

            @JvmStatic
            val finalBool: Boolean = true
        }
        var instanceInt: Int = 1
    }

    @Test
    fun methodOrNullWalksSuperclass() {
        assertNotNull(Child::class.java.methodOrNull("inheritedMethod", Int::class.javaPrimitiveType!!))
        assertEquals(3, Child::class.java.methodOrNull("overridden", Int::class.javaPrimitiveType!!)!!.invoke(Child(), 1))
        assertNull(Child::class.java.methodOrNull("missingMethod"))
    }

    @Test
    fun methodsNamedDedupesOverridesAndRespectsDeclaredOnly() {
        val all = Child::class.java.methodsNamed("overridden")
        assertEquals(1, all.size)
        val declared = Child::class.java.methodsNamed("onlyDeclared", declaredOnly = true)
        assertEquals(1, declared.size)
        assertTrue(declared[0].invoke(Child()) as Boolean)
    }

    @Test
    fun fieldOrNullWalksSuperclass() {
        val f = Child::class.java.fieldOrNull("inheritedField")
        assertNotNull(f)
        assertEquals("p", f!!.get(Child()))
        assertNull(Child::class.java.fieldOrNull("nope"))
    }

    @Test
    fun parsePackageSetHandlesAllUiDelimitersAndDedupes() {
        assertEquals(
            setOf("com.a", "com.b", "com.c", "com.d"),
            parsePackageSet("com.a, com.b，com.c;com.d\ncom.a\t"),
        )
        assertTrue(parsePackageSet("").isEmpty())
        assertTrue(parsePackageSet(null).isEmpty())
        assertTrue(parsePackageSet("  , ; \n ").isEmpty())
    }

    @Test
    fun nonFinalStaticWritersSucceedAndFinalFieldsRejectWithoutModification() {
        setStaticNonFinalInt(Fields::class.java, "mutableInt", 42)
        assertEquals(42, Fields.mutableInt)
        setStaticNonFinalBoolean(Fields::class.java, "mutableBool", true)
        assertTrue(Fields.mutableBool)

        runCatching { setStaticNonFinalInt(Fields::class.java, "finalInt", 1) }
            .onSuccess { throw AssertionError("finalInt write should fail") }
            .let { assertTrue(it.isFailure) }
        assertEquals(9, Fields.finalInt)

        runCatching { setStaticNonFinalBoolean(Fields::class.java, "finalBool", false) }
            .onSuccess { throw AssertionError("finalBool write should fail") }
            .let { assertTrue(it.isFailure) }
        assertTrue(Fields.finalBool)

        runCatching { setStaticNonFinalInt(Fields::class.java, "instanceInt", 7) }
            .onSuccess { throw AssertionError("instance field write should fail") }
            .let { assertTrue(it.isFailure) }
    }

    @Test
    fun stackMatchesHonorsFragmentsAndLimit() {
        assertTrue(stackMatches(listOf("a.b.c", "foo.Bar.baz"), "Bar.baz"))
        assertFalse(stackMatches(List(150) { "x" } + "target.Frame", "target.Frame"))
        assertFalse(stackMatches(listOf("abc"), "zzz"))
        assertFalse(stackMatches(listOf("abc")))
    }
}
