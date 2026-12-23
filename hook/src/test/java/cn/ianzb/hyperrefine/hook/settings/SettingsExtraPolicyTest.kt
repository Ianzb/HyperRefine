package cn.ianzb.hyperrefine.hook.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsExtraPolicyTest {

    private open class SampleMethods {
        open fun isFlag(): Boolean = true
        fun withArg(name: String): Boolean = name.isNotEmpty()
        fun intFlag(): Int = 1
        fun unitFlag() {}
    }

    private abstract class AbstractSample {
        abstract fun isAbstractFlag(): Boolean
    }

    private interface GoodCallback {
        fun resolveResult(value: String)
    }

    private interface BadCallback {
        fun resolveResult(value: Int)
        fun resolveResult()
        fun onResult(value: String)
    }

    private val viewAction = "android.intent.action.VIEW"

    @Test
    fun booleanMethodPredicateChecksReturnAndParams() {
        val noArgBool = SampleMethods::class.java.getDeclaredMethod("isFlag")
        val strBool = SampleMethods::class.java.getDeclaredMethod("withArg", String::class.java)
        val intMethod = SampleMethods::class.java.getDeclaredMethod("intFlag")
        val voidMethod = SampleMethods::class.java.getDeclaredMethod("unitFlag")
        val absMethod = AbstractSample::class.java.getDeclaredMethod("isAbstractFlag")

        assertTrue(PredicatePolicy.isBooleanMethod(noArgBool))
        assertTrue(PredicatePolicy.isBooleanMethod(strBool, listOf(String::class.java)))
        assertFalse(PredicatePolicy.isBooleanMethod(noArgBool, listOf(String::class.java)))
        assertFalse(PredicatePolicy.isBooleanMethod(strBool))
        assertFalse(PredicatePolicy.isBooleanMethod(intMethod))
        assertFalse(PredicatePolicy.isBooleanMethod(voidMethod))
        assertFalse(PredicatePolicy.isBooleanMethod(absMethod))
    }

    @Test
    fun deviceNamePredicateOverrideDirectionAndTypeGuard() {
        val boolType = Boolean::class.javaPrimitiveType!!
        val intType = Int::class.javaPrimitiveType!!

        assertEquals(false, SettingsDeviceNamePolicy.btPredicateOverride("isSupportNameComplianceCheck", boolType))
        assertEquals(true, SettingsDeviceNamePolicy.btPredicateOverride("isInternationalBuild", boolType))
        assertNull(SettingsDeviceNamePolicy.btPredicateOverride("isSupportNameComplianceCheck", intType))
        assertNull(SettingsDeviceNamePolicy.btPredicateOverride("isInternationalBuild", String::class.java))
        assertNull(SettingsDeviceNamePolicy.btPredicateOverride("isInternationalBuild", Boolean::class.javaObjectType))
        assertNull(SettingsDeviceNamePolicy.btPredicateOverride("isCustomizedOperator", boolType))
        assertNull(SettingsDeviceNamePolicy.btPredicateOverride("unknown", boolType))
    }

    @Test
    fun deviceNameCallbackSignatureValidation() {
        val good = GoodCallback::class.java.getDeclaredMethod("resolveResult", String::class.java)
        val wrongParam = BadCallback::class.java.getDeclaredMethod("resolveResult", Int::class.javaPrimitiveType!!)
        val noParam = BadCallback::class.java.getDeclaredMethod("resolveResult")
        val wrongName = BadCallback::class.java.getDeclaredMethod("onResult", String::class.java)

        assertTrue(SettingsDeviceNamePolicy.isCallbackResolveMethod(good))
        assertFalse(SettingsDeviceNamePolicy.isCallbackResolveMethod(wrongParam))
        assertFalse(SettingsDeviceNamePolicy.isCallbackResolveMethod(noParam))
        assertFalse(SettingsDeviceNamePolicy.isCallbackResolveMethod(wrongName))
    }

    @Test
    fun routerCallerFrameLineAndLimitChecks() {
        val hit = "com.android.settings.wifi.XiaomiRouterUtils.showManageRouter"
        assertTrue(RouterPolicy.hasCallerFrame(listOf("java.lang.Thread.getStackTrace", hit)))

        // 类名与方法名分散在不同栈帧时不得拼接误判。
        val crossLine = listOf(
            "com.android.settings.wifi.XiaomiRouterUtils",
            "com.other.Tool.showManageRouter",
        )
        assertFalse(RouterPolicy.hasCallerFrame(crossLine))

        // 超过前 60 帧的栈帧忽略。
        val beyondLimit = List(60) { "frame$it" } + hit
        assertFalse(RouterPolicy.hasCallerFrame(beyondLimit))
        assertFalse(RouterPolicy.hasCallerFrame(emptyList()))
    }

    @Test
    fun routerIntentReplacementRules() {
        val stack = listOf("com.android.settings.wifi.XiaomiRouterUtils.showManageRouter")
        assertTrue(RouterPolicy.shouldReplaceRouterIntent(viewAction, "http", "192.168.31.1", false, stack))
        assertTrue(RouterPolicy.shouldReplaceRouterIntent(viewAction, "https", "router.local", false, stack))

        assertFalse(RouterPolicy.shouldReplaceRouterIntent("android.intent.action.MAIN", "http", "192.168.31.1", false, stack))
        assertFalse(RouterPolicy.shouldReplaceRouterIntent(viewAction, "intent", "192.168.31.1", false, stack))
        assertFalse(RouterPolicy.shouldReplaceRouterIntent(viewAction, null, "192.168.31.1", false, stack))
        assertFalse(RouterPolicy.shouldReplaceRouterIntent(viewAction, "http", "", false, stack))
        assertFalse(RouterPolicy.shouldReplaceRouterIntent(viewAction, "http", null, false, stack))
        assertFalse(RouterPolicy.shouldReplaceRouterIntent(viewAction, "http", "192.168.31.1", true, stack))
        assertFalse(RouterPolicy.shouldReplaceRouterIntent(viewAction, "http", "192.168.31.1", false, emptyList()))
    }

    @Test
    fun accessibilityMergePreservesAndDeduplicates() {
        val current = "com.existing/.A11y:com.other/.Service"
        val additions = listOf("com.new/.Service", "com.existing/.A11y", "com.new/.Service", "")
        val merged = A11yPolicy.mergeEnabledServices(current, additions)
        assertEquals(
            "com.existing/.A11y:com.other/.Service:com.new/.Service",
            merged,
        )

        // 幂等性：再次合并相同新增项结果不变。
        assertEquals(merged, A11yPolicy.mergeEnabledServices(merged, additions))

        // null / 空白原始值与多余冒号安全处理。
        assertEquals("pkg/.S", A11yPolicy.mergeEnabledServices(null, listOf("pkg/.S")))
        assertEquals("pkg/.S", A11yPolicy.mergeEnabledServices("", listOf("pkg/.S")))
        assertEquals("a:x:b", A11yPolicy.mergeEnabledServices("a::x:", listOf("b")))
        assertEquals("", A11yPolicy.mergeEnabledServices(null, emptyList()))
    }

    @Test
    fun accessibilityMetaValidationAndWhitelistExtraction() {
        val perm = A11yPolicy.BIND_PERMISSION
        assertTrue(A11yPolicy.isValidAccessibilityServiceMeta(perm, true))
        assertFalse(A11yPolicy.isValidAccessibilityServiceMeta(perm, false))
        assertFalse(A11yPolicy.isValidAccessibilityServiceMeta("android.permission.INTERNET", true))
        assertFalse(A11yPolicy.isValidAccessibilityServiceMeta(null, true))

        val pkgs = A11yPolicy.extractWhitelistPackages(setOf("com.a", "com.b/.Service", "  ", "com.b"))
        assertEquals(setOf("com.a", "com.b"), pkgs)
        assertTrue(A11yPolicy.extractWhitelistPackages(emptySet()).isEmpty())

        assertTrue(A11yPolicy.isAccessibilitySettingsAction("android.settings.ACCESSIBILITY_SETTINGS"))
        assertFalse(A11yPolicy.isAccessibilitySettingsAction("android.settings.SETTINGS"))
        assertFalse(A11yPolicy.isAccessibilitySettingsAction(null))
    }
}
