package cn.ianzb.hyperrefine.hook.systemui.freeform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeformExtraPolicyTest {

    private class DotStub {
        fun shouldShowCaption(): Boolean = true
        fun shouldShowCaptionFloat(): Float = 1f
        fun isTouchedInCaption(event: Int): Boolean = event > 0
        fun createHandleMenu(mode: Int, pkg: String) {
            if (mode > pkg.length) return
        }
        fun createHandleMenuInt(mode: Int, pkg: String): Int = mode + pkg.length
    }

    private class HeightStub {
        fun getBottomCaptionHeight(): Int = 10
        fun getBottomCaptionHeightLong(): Long = 10L
        fun getBottomCaptionHeightFloat(): Float = 0.5f
    }

    private class ModeFields {
        @JvmField
        var mWindowingMode: Int = 5

        @JvmField
        var modeName: String = "freeform"

        companion object {
            @JvmField
            var mStaticMode: Int = 5
        }
    }

    @Test
    fun dotHideMethodSignatures_validatedStrictly() {
        val shouldShow = DotStub::class.java.getDeclaredMethod("shouldShowCaption")
        assertTrue(FreeformDotPolicy.isMethodSignature(shouldShow, "shouldShowCaption", emptyList(), "boolean"))
        assertFalse(FreeformDotPolicy.isMethodSignature(shouldShow, "shouldShowCaption", emptyList(), "int"))
        assertFalse(FreeformDotPolicy.isMethodSignature(shouldShow, "shouldShowCaption", listOf("boolean"), "boolean"))

        val floatPredicate = DotStub::class.java.getDeclaredMethod("shouldShowCaptionFloat")
        assertFalse(FreeformDotPolicy.isMethodSignature(floatPredicate, "shouldShowCaptionFloat", emptyList(), "boolean"))

        val touch = DotStub::class.java.getDeclaredMethod("isTouchedInCaption", Int::class.javaPrimitiveType!!)
        assertTrue(FreeformDotPolicy.isMethodSignature(touch, "isTouchedInCaption", listOf("int"), "boolean"))
        assertFalse(FreeformDotPolicy.isMethodSignature(touch, "isTouchedInCaption", listOf("float"), "boolean"))
        assertFalse(FreeformDotPolicy.isMethodSignature(null, "shouldShowCaption", emptyList(), "boolean"))
    }

    @Test
    fun dotDisableCreateHandleMenuSignature_andSkipDecision() {
        val createMenu = DotStub::class.java.getDeclaredMethod("createHandleMenu", Int::class.javaPrimitiveType!!, String::class.java)
        assertTrue(
            FreeformDotPolicy.isMethodSignature(
                createMenu,
                "createHandleMenu",
                listOf("int", "java.lang.String"),
                "void",
            )
        )
        assertFalse(
            FreeformDotPolicy.isMethodSignature(
                createMenu,
                "createHandleMenu",
                listOf("java.lang.String", "int"),
                "void",
            )
        )

        val intReturn = DotStub::class.java.getDeclaredMethod("createHandleMenuInt", Int::class.javaPrimitiveType!!, String::class.java)
        assertFalse(
            FreeformDotPolicy.isMethodSignature(
                intReturn,
                "createHandleMenu",
                listOf("int", "java.lang.String"),
                "void",
            )
        )
        assertTrue(FreeformDotPolicy.shouldSkipHandleMenu(true))
        assertFalse(FreeformDotPolicy.shouldSkipHandleMenu(false))
    }

    @Test
    fun dotOverridePredicateToFalse_nullVsFalseSemantics() {
        val disabledOverride = FreeformDotPolicy.overridePredicateToFalse(false)
        assertNull(disabledOverride)
        val enabledOverride = FreeformDotPolicy.overridePredicateToFalse(true)
        assertEquals(false, enabledOverride)
        assertEquals(false, enabledOverride ?: true)
    }

    @Test
    fun bottomBarWindowingModeAndFieldValidators() {
        assertTrue(FreeformBottomBarPolicy.isFreeformWindowingMode(5))
        assertFalse(FreeformBottomBarPolicy.isFreeformWindowingMode(1))
        assertFalse(FreeformBottomBarPolicy.isFreeformWindowingMode(6))
        assertFalse(FreeformBottomBarPolicy.isFreeformWindowingMode(0))
        assertFalse(FreeformBottomBarPolicy.isFreeformWindowingMode(null))
        assertEquals(5, FreeformBottomBarPolicy.WINDOWING_MODE_FREEFORM)

        val intField = ModeFields::class.java.getDeclaredField("mWindowingMode")
        val stringField = ModeFields::class.java.getDeclaredField("modeName")
        val staticField = ModeFields::class.java.getDeclaredField("mStaticMode")
        assertTrue(FreeformBottomBarPolicy.isIntInstanceField(intField, "mWindowingMode"))
        assertFalse(FreeformBottomBarPolicy.isIntInstanceField(stringField, "modeName"))
        assertFalse(FreeformBottomBarPolicy.isIntInstanceField(staticField, "mStaticMode"))
        assertFalse(FreeformBottomBarPolicy.isIntInstanceField(intField, "other"))
        assertFalse(FreeformBottomBarPolicy.isIntInstanceField(null, "mWindowingMode"))

        val intHeight = HeightStub::class.java.getDeclaredMethod("getBottomCaptionHeight")
        assertTrue(FreeformBottomBarPolicy.isMethodSignature(intHeight, "getBottomCaptionHeight", emptyList(), "int"))

        val longHeight = HeightStub::class.java.getDeclaredMethod("getBottomCaptionHeightLong")
        assertFalse(FreeformBottomBarPolicy.isMethodSignature(longHeight, "getBottomCaptionHeightLong", emptyList(), "int"))
        assertFalse(FreeformBottomBarPolicy.isMethodSignature(longHeight, "getBottomCaptionHeightLong", emptyList(), "float"))

        val floatHeight = HeightStub::class.java.getDeclaredMethod("getBottomCaptionHeightFloat")
        assertFalse(FreeformBottomBarPolicy.isMethodSignature(floatHeight, "getBottomCaptionHeightFloat", emptyList(), "int"))
        assertTrue(FreeformBottomBarPolicy.isMethodSignature(floatHeight, "getBottomCaptionHeightFloat", emptyList(), "float"))
    }
}
