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

    @Test
    fun keyConstantsMatchExpectedStrings() {
        assertEquals("com.android.systemui", SuperIslandKeys.TARGET_PACKAGE)
        assertEquals("super_island_notification_whitelist", SuperIslandKeys.NOTIFICATION_WHITELIST)
        assertEquals("super_island_media_whitelist", SuperIslandKeys.MEDIA_WHITELIST)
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
}
