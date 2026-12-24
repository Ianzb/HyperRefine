package cn.ianzb.hyperrefine.hook.passkey

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PasskeyReturnCompatPolicyTest {

    @Test
    fun primitiveReturnTypesReceiveTypeCompatibleNeutralValues() {
        assertNull(PasskeyReturnCompatPolicy.blockedResult(Void.TYPE))
        assertEquals(false, PasskeyReturnCompatPolicy.blockedResult(Boolean::class.javaPrimitiveType!!))
        assertEquals(0.toByte(), PasskeyReturnCompatPolicy.blockedResult(Byte::class.javaPrimitiveType!!))
        assertEquals(0.toShort(), PasskeyReturnCompatPolicy.blockedResult(Short::class.javaPrimitiveType!!))
        assertEquals(0, PasskeyReturnCompatPolicy.blockedResult(Int::class.javaPrimitiveType!!))
        assertEquals(0L, PasskeyReturnCompatPolicy.blockedResult(Long::class.javaPrimitiveType!!))
        assertEquals(0f, PasskeyReturnCompatPolicy.blockedResult(Float::class.javaPrimitiveType!!))
        assertEquals(0.0, PasskeyReturnCompatPolicy.blockedResult(Double::class.javaPrimitiveType!!))
        assertEquals('\u0000', PasskeyReturnCompatPolicy.blockedResult(Char::class.javaPrimitiveType!!))
    }

    @Test
    fun referenceReturnTypesReceiveNull() {
        assertNull(PasskeyReturnCompatPolicy.blockedResult(String::class.java))
        assertNull(PasskeyReturnCompatPolicy.blockedResult(Boolean::class.javaObjectType))
        assertNull(PasskeyReturnCompatPolicy.blockedResult(Any::class.java))
        assertNull(PasskeyReturnCompatPolicy.blockedResult(Array<String>::class.java))
    }
}
