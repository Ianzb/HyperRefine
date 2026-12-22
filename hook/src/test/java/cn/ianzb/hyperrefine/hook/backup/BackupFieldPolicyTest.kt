package cn.ianzb.hyperrefine.hook.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupFieldPolicyTest {

    class NamedFlag {
        companion object {
            @JvmField
            var IS_INTERNATIONAL: Boolean = true
        }
    }

    class ObfuscatedFlag {
        companion object {
            @JvmField
            var i0: Boolean = true
        }
    }

    class AmbiguousFlag {
        companion object {
            @JvmField
            var a: Boolean = true

            @JvmField
            var b: Boolean = false
        }
    }

    class FinalNamedFlag {
        companion object {
            @JvmField
            val IS_INTERNATIONAL: Boolean = true
        }
    }

    class FinalObfuscatedFlag {
        companion object {
            @JvmField
            val i0: Boolean = true
        }
    }

    class InstanceFlag {
        @JvmField
        var IS_INTERNATIONAL: Boolean = true
    }

    class NonBooleanFlag {
        companion object {
            @JvmField
            var IS_INTERNATIONAL: Int = 1
        }
    }

    class MixedFlag {
        companion object {
            @JvmField
            var enabled: Boolean = true

            @JvmField
            val CONSTANT: Boolean = true

            @JvmField
            var label: String = "x"

            @JvmField
            var count: Int = 0
        }
    }

    @Test
    fun selectsPreferredNamedField() {
        val field = BackupFieldPolicy.selectInternationalFlag(NamedFlag::class.java)
            ?: error("IS_INTERNATIONAL field not selected")
        assertEquals("IS_INTERNATIONAL", field.name)
        assertTrue(BackupFieldPolicy.isWritableStaticBoolean(field))

        field.isAccessible = true
        field.setBoolean(null, false)
        assertFalse(NamedFlag.IS_INTERNATIONAL)
    }

    @Test
    fun selectsUniqueObfuscatedField() {
        val field = BackupFieldPolicy.selectInternationalFlag(ObfuscatedFlag::class.java)
            ?: error("i0 field not selected")
        assertEquals("i0", field.name)

        field.isAccessible = true
        field.setBoolean(null, false)
        assertFalse(ObfuscatedFlag.i0)
    }

    @Test
    fun selectsUniqueWritableBooleanAmongMixedFields() {
        val field = BackupFieldPolicy.selectInternationalFlag(MixedFlag::class.java)
            ?: error("writable boolean field not selected")
        assertEquals("enabled", field.name)
        assertTrue(BackupFieldPolicy.isWritableStaticBoolean(field))
    }

    @Test
    fun rejectsAmbiguousFields() {
        assertNull(BackupFieldPolicy.selectInternationalFlag(AmbiguousFlag::class.java))
    }

    @Test
    fun rejectsFinalFields() {
        assertNull(BackupFieldPolicy.selectInternationalFlag(FinalNamedFlag::class.java))
        assertNull(BackupFieldPolicy.selectInternationalFlag(FinalObfuscatedFlag::class.java))
    }

    @Test
    fun rejectsInstanceAndNonBooleanFields() {
        assertNull(BackupFieldPolicy.selectInternationalFlag(InstanceFlag::class.java))
        assertNull(BackupFieldPolicy.selectInternationalFlag(NonBooleanFlag::class.java))
        assertNotNull(NamedFlag::class.java.getDeclaredField("IS_INTERNATIONAL"))
    }
}
