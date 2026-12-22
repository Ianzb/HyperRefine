package cn.ianzb.hyperrefine.hook.creation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CreationTabletPolicyTest {

    @Test
    fun acceptsPublicStaticBooleanField() {
        assertTrue(
            CreationTabletPolicy.isValidTabletField(
                isStatic = true,
                isPublic = true,
                isBoolean = true,
            )
        )
    }

    @Test
    fun rejectsUnexpectedFieldShapes() {
        assertFalse(
            CreationTabletPolicy.isValidTabletField(
                isStatic = false,
                isPublic = true,
                isBoolean = true,
            )
        )
        assertFalse(
            CreationTabletPolicy.isValidTabletField(
                isStatic = true,
                isPublic = false,
                isBoolean = true,
            )
        )
        assertFalse(
            CreationTabletPolicy.isValidTabletField(
                isStatic = true,
                isPublic = true,
                isBoolean = false,
            )
        )
    }
}
