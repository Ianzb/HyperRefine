package cn.ianzb.hyperrefine.hook.systemui.plugin

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SuperIslandPolicyTest {

    private class SignatureCheckerStub {
        fun checkSignatures(packageName: String): Boolean = packageName.isNotEmpty()

        private fun checkSignatures(flag: Boolean, packageName: String, extra: Set<String>): Boolean = flag
    }

    private class PrivateSignatureCheckerStub {
        private fun checkSignatures(packageName: String): Boolean = packageName.isNotEmpty()
    }

    private class SettingsManagerStub {
        fun canShowFocus(context: Context, packageName: String): Boolean = packageName.isNotEmpty()
        fun canShowFocusSingle(packageName: String): Boolean = packageName.isNotEmpty()
        fun canCustomFocus(packageName: String): Boolean = packageName.isNotEmpty()
        fun mediaIslandSupportMiniWindow(packageName: String): Boolean = packageName.isNotEmpty()
    }

    private class WrongReturnStub {
        fun canShowFocus(context: Context, packageName: String): Int = packageName.length
        fun canCustomFocus(packageName: String): Int = packageName.length
        fun mediaIslandSupportMiniWindow(packageName: String): Int = packageName.length
    }

    private class ExpandedBlendStub {
        fun updateBackgroundBg(view: android.view.View, promoted: Boolean) {}
        fun updateBackgroundBg(view: android.view.View): Unit = Unit

        companion object {
            @JvmStatic
            fun setMiBackgroundBlendColors(view: android.view.View, colors: IntArray, strength: Float) {}

            @JvmStatic
            fun getBackgroundMaterialOpened(context: Context): Boolean = true
        }
    }

    private class InvalidBlendStub {
        companion object {
            @JvmStatic
            fun setMiBackgroundBlendColors(view: android.view.View, colors: IntArray): Unit = Unit

            @JvmStatic
            fun getBackgroundMaterialOpened(): Boolean = true
        }
    }

    @Test
    fun keyConstantsMatchExpectedStrings() {
        assertEquals("com.android.systemui", SuperIslandKeys.TARGET_PACKAGE)
        assertEquals("super_island_notification_whitelist", SuperIslandKeys.NOTIFICATION_WHITELIST)
        assertEquals("super_island_media_whitelist", SuperIslandKeys.MEDIA_WHITELIST)
        assertEquals("super_island_heads_up_blend", SuperIslandKeys.HEADS_UP_BLEND)
    }

    @Test
    fun signatureCheckRequiresPublicSingleStringBooleanMethod() {
        val stub = SignatureCheckerStub::class.java
        val singleArg = stub.getDeclaredMethod("checkSignatures", String::class.java)
        assertTrue(SuperIslandPolicy.isSignatureCheckMethod(singleArg))

        val privateOverload = stub.getDeclaredMethod(
            "checkSignatures",
            Boolean::class.javaPrimitiveType!!,
            String::class.java,
            Set::class.java,
        )
        assertFalse(SuperIslandPolicy.isSignatureCheckMethod(privateOverload))

        val privateSingleArg = PrivateSignatureCheckerStub::class.java
            .getDeclaredMethod("checkSignatures", String::class.java)
        assertFalse(SuperIslandPolicy.isSignatureCheckMethod(privateSingleArg))

        assertFalse(SuperIslandPolicy.isSignatureCheckMethod(null))
        assertFalse(
            SuperIslandPolicy.isMethodSignature(
                singleArg,
                SuperIslandPolicy.CHECK_SIGNATURES,
                emptyList(),
                SuperIslandPolicy.RETURN_BOOLEAN,
            )
        )
    }

    @Test
    fun notificationWhitelistMethodsRequireExactParametersAndBooleanReturn() {
        val stub = SettingsManagerStub::class.java
        val canShow = stub.getDeclaredMethod("canShowFocus", Context::class.java, String::class.java)
        assertTrue(SuperIslandPolicy.isCanShowFocusMethod(canShow))
        assertFalse(
            SuperIslandPolicy.isMethodSignature(
                canShow,
                SuperIslandPolicy.CAN_SHOW_FOCUS,
                listOf(SuperIslandPolicy.PARAM_STRING),
                SuperIslandPolicy.RETURN_BOOLEAN,
            )
        )
        assertFalse(
            SuperIslandPolicy.isCanShowFocusMethod(
                stub.getDeclaredMethod("canShowFocusSingle", String::class.java)
            )
        )

        val canCustom = stub.getDeclaredMethod("canCustomFocus", String::class.java)
        assertTrue(SuperIslandPolicy.isCanCustomFocusMethod(canCustom))
        assertFalse(
            SuperIslandPolicy.isCanCustomFocusMethod(
                stub.getDeclaredMethod("mediaIslandSupportMiniWindow", String::class.java)
            )
        )

        val wrongShow = WrongReturnStub::class.java
            .getDeclaredMethod("canShowFocus", Context::class.java, String::class.java)
        val wrongCustom = WrongReturnStub::class.java.getDeclaredMethod("canCustomFocus", String::class.java)
        assertFalse(SuperIslandPolicy.isCanShowFocusMethod(wrongShow))
        assertFalse(SuperIslandPolicy.isCanCustomFocusMethod(wrongCustom))
        assertFalse(SuperIslandPolicy.isCanShowFocusMethod(null))
        assertFalse(SuperIslandPolicy.isCanCustomFocusMethod(null))
    }

    @Test
    fun mediaWhitelistMethodRequiresSingleStringAndBooleanReturn() {
        val media = SettingsManagerStub::class.java
            .getDeclaredMethod("mediaIslandSupportMiniWindow", String::class.java)
        assertTrue(SuperIslandPolicy.isMediaIslandSupportMiniWindowMethod(media))
        assertFalse(
            SuperIslandPolicy.isMethodSignature(
                media,
                SuperIslandPolicy.MEDIA_ISLAND_SUPPORT_MINI_WINDOW,
                listOf(SuperIslandPolicy.PARAM_STRING),
                "int",
            )
        )
        assertFalse(
            SuperIslandPolicy.isMediaIslandSupportMiniWindowMethod(
                SettingsManagerStub::class.java.getDeclaredMethod("canCustomFocus", String::class.java)
            )
        )
        val wrongReturn = WrongReturnStub::class.java
            .getDeclaredMethod("mediaIslandSupportMiniWindow", String::class.java)
        assertFalse(SuperIslandPolicy.isMediaIslandSupportMiniWindowMethod(wrongReturn))
        assertFalse(SuperIslandPolicy.isMediaIslandSupportMiniWindowMethod(null))
    }

    @Test
    fun overrideResultIsTrueOnlyWhenEnabled() {
        assertEquals(true, SuperIslandPolicy.overrideWhitelistResult(true))
        assertNull(SuperIslandPolicy.overrideWhitelistResult(false))
    }

    @Test
    fun expandedBlendMethodSignaturesRequireExactShapes() {
        val update = ExpandedBlendStub::class.java.getDeclaredMethod(
            "updateBackgroundBg",
            android.view.View::class.java,
            Boolean::class.javaPrimitiveType,
        )
        assertTrue(SuperIslandPolicy.isUpdateBackgroundBgMethod(update))
        assertFalse(
            SuperIslandPolicy.isUpdateBackgroundBgMethod(
                ExpandedBlendStub::class.java.getDeclaredMethod("updateBackgroundBg", android.view.View::class.java)
            )
        )
        assertFalse(SuperIslandPolicy.isUpdateBackgroundBgMethod(null))

        val valid = ExpandedBlendStub::class.java
        val invalid = InvalidBlendStub::class.java
        assertTrue(
            SuperIslandPolicy.isSetBackgroundBlendColorsMethod(
                valid.getDeclaredMethod(
                    "setMiBackgroundBlendColors",
                    android.view.View::class.java,
                    IntArray::class.java,
                    Float::class.javaPrimitiveType,
                )
            )
        )
        assertFalse(
            SuperIslandPolicy.isSetBackgroundBlendColorsMethod(
                invalid.getDeclaredMethod(
                    "setMiBackgroundBlendColors",
                    android.view.View::class.java,
                    IntArray::class.java,
                )
            )
        )
        assertTrue(
            SuperIslandPolicy.isGetBackgroundMaterialOpenedMethod(
                valid.getDeclaredMethod("getBackgroundMaterialOpened", Context::class.java)
            )
        )
        assertFalse(
            SuperIslandPolicy.isGetBackgroundMaterialOpenedMethod(
                invalid.getDeclaredMethod("getBackgroundMaterialOpened")
            )
        )
        assertFalse(SuperIslandPolicy.isGetBackgroundMaterialOpenedMethod(null))
    }
}
