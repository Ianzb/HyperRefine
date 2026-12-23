package cn.ianzb.hyperrefine.hook.assistant

import java.lang.reflect.Modifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantDisableLiteTest {

    private object LiteFlags {
        @JvmField
        var pubBool: Boolean = true

        @JvmField
        var secondPubBool: Boolean = true

        @JvmField
        val pubFinalBool: Boolean = true

        @JvmField
        var pubInt: Int = 42

        private var privStaticBool: Boolean = true
    }

    private object OtherFlags {
        @JvmField
        var otherBool: Boolean = true
    }

    private class InstanceFields {
        @JvmField
        var instanceBool: Boolean = true
    }

    @Test
    fun liteFlagFieldModifierMatrix() {
        val boolType = Boolean::class.javaPrimitiveType!!
        val intType = Int::class.javaPrimitiveType!!
        val pubStatic = Modifier.PUBLIC or Modifier.STATIC

        assertTrue(DisableLitePolicy.isWritableStaticBooleanField(pubStatic, boolType))
        assertFalse(DisableLitePolicy.isWritableStaticBooleanField(pubStatic or Modifier.FINAL, boolType))
        assertFalse(
            DisableLitePolicy.isWritableStaticBooleanField(Modifier.PRIVATE or Modifier.STATIC, boolType),
        )
        assertFalse(DisableLitePolicy.isWritableStaticBooleanField(Modifier.PUBLIC, boolType))
        assertFalse(DisableLitePolicy.isWritableStaticBooleanField(pubStatic, intType))
    }

    @Test
    fun liteFlagReflectionFilterAndSafeWrite() {
        val holderClass = LiteFlags::class.java
        val pubBool = holderClass.getDeclaredField("pubBool")
        val secondPubBool = holderClass.getDeclaredField("secondPubBool")
        val pubFinalBool = holderClass.getDeclaredField("pubFinalBool")
        val pubInt = holderClass.getDeclaredField("pubInt")
        val privStaticBool = holderClass.getDeclaredField("privStaticBool")
        val otherBool = OtherFlags::class.java.getDeclaredField("otherBool")

        val allFields = listOf(pubBool, secondPubBool, pubFinalBool, pubInt, privStaticBool, otherBool)
        // 存在多个非 final public static boolean 候选时返回 null（宁缺毋滥）。
        assertNull(DisableLitePolicy.selectUniqueWritableField(allFields, holderClass))

        // 不同声明类的候选被排除后，剩余唯一候选命中。
        val unique = DisableLitePolicy.selectUniqueWritableField(
            listOf(pubBool, pubFinalBool, pubInt, privStaticBool, otherBool),
            holderClass,
        )
        assertNotNull(unique)
        assertSame(pubBool, unique)
        assertNull(DisableLitePolicy.selectUniqueWritableField(emptyList(), holderClass))

        // 真实 Java 反射写入：非 final public static boolean 允许写 false，final / int 拒绝且不改变原值。
        try {
            assertTrue(DisableLitePolicy.writeStaticBooleanFalse(pubBool))
            assertFalse(LiteFlags.pubBool)
            assertFalse(DisableLitePolicy.writeStaticBooleanFalse(pubFinalBool))
            assertTrue(LiteFlags.pubFinalBool)
            assertFalse(DisableLitePolicy.writeStaticBooleanFalse(pubInt))
            assertEquals(42, LiteFlags.pubInt)
            // 非 final 的 private static boolean 同样允许安全写 false（与 HookExt 的 non-final 语义一致）。
            assertTrue(DisableLitePolicy.writeStaticBooleanFalse(privStaticBool))
            // 实例字段与 final/int 一样拒绝写入。
            val instanceField = InstanceFields::class.java.getDeclaredField("instanceBool")
            assertFalse(DisableLitePolicy.writeStaticBooleanFalse(instanceField))
            assertTrue(InstanceFields().instanceBool)
        } finally {
            LiteFlags.pubBool = true
        }
    }
}
