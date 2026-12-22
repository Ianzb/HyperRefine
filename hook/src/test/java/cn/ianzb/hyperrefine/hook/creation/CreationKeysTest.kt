package cn.ianzb.hyperrefine.hook.creation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CreationKeysTest {

    @Test
    fun keysUseCreationPrefixAndAreUnique() {
        assertEquals("com.miui.creation", CreationKeys.TARGET_PACKAGE)
        assertEquals("b3_creation_unlock_phone", CreationKeys.UNLOCK_PHONE)
        assertEquals(listOf(CreationKeys.UNLOCK_PHONE), CreationKeys.ALL)
        assertTrue(CreationKeys.ALL.all { it.startsWith(CreationKeys.PREFIX) })
        assertEquals(CreationKeys.ALL.size, CreationKeys.ALL.toSet().size)
    }
}
