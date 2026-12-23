package cn.ianzb.hyperrefine.hook.securitycenter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.ArrayList

class BgmAndCapabilitySignaturePolicyTest {

    private data class FakeNode(
        val id: String,
        val strings: List<String> = emptyList(),
        val children: List<FakeNode> = emptyList(),
    )

    @Test
    fun voidOrBooleanSkipActionSelectsOnlySupportedReturnTypes() {
        val policy = SignaturePolicy
        assertEquals(SignaturePolicy.VoidBooleanAction.SKIP_VOID, policy.voidOrBooleanSkipAction(true, false))
        assertEquals(SignaturePolicy.VoidBooleanAction.RETURN_FALSE, policy.voidOrBooleanSkipAction(false, true))
        assertEquals(SignaturePolicy.VoidBooleanAction.DO_NOT_HOOK, policy.voidOrBooleanSkipAction(false, false))
        assertEquals(SignaturePolicy.VoidBooleanAction.SKIP_VOID, policy.voidOrBooleanSkipAction(true, true))
    }

    @Test
    fun macroPolicyOnlyAllowsAssignableListProvidersAndBooleanCheckers() {
        assertTrue(MacroPolicy.isSafeListProvider(ArrayList::class.java, 0))
        assertTrue(MacroPolicy.isSafeListProvider(List::class.java, 0))
        assertFalse(MacroPolicy.isSafeListProvider(ArrayList::class.java, 1))
        assertFalse(MacroPolicy.isSafeListProvider(String::class.java, 0))

        assertTrue(MacroPolicy.isSafeBooleanChecker(Boolean::class.javaPrimitiveType!!, isAbstract = false))
        assertFalse(MacroPolicy.isSafeBooleanChecker(Boolean::class.javaPrimitiveType!!, isAbstract = true))
        assertFalse(MacroPolicy.isSafeBooleanChecker(String::class.java, isAbstract = false))
    }

    @Test
    fun videoTempPolicyRequiresPrimitiveFloatWithoutParams() {
        assertTrue(VideoTempPolicy.canHookTempReader(isFloatPrimitive = true, paramCount = 0))
        assertFalse(VideoTempPolicy.canHookTempReader(isFloatPrimitive = false, paramCount = 0))
        assertFalse(VideoTempPolicy.canHookTempReader(isFloatPrimitive = true, paramCount = 1))
        assertFalse(VideoTempPolicy.canHookTempReader(isFloatPrimitive = false, paramCount = 2))
    }

    @Test
    fun beautyPrivacyForcedBooleanArgOnlyAcceptsBooleanArgs() {
        assertEquals(true, BeautyPrivacyPolicy.forcedBooleanArg(true))
        assertEquals(true, BeautyPrivacyPolicy.forcedBooleanArg(false))
        assertNull(BeautyPrivacyPolicy.forcedBooleanArg(null))
        assertNull(BeautyPrivacyPolicy.forcedBooleanArg("true"))
        assertNull(BeautyPrivacyPolicy.forcedBooleanArg(1))
    }

    @Test
    fun twoHopStringReaderMatchesOuterMethodButSkipsInnerListWrapper() {
        val prefKey = "pref_vtb_support_frc_apps"
        val spReader = FakeNode("spReader", strings = listOf(prefKey, "frc"))
        val listLoader = FakeNode("listLoader", strings = emptyList(), children = listOf(spReader))
        val outerCapability = FakeNode("outerCapability", children = listOf(listLoader))

        val childrenOf: (FakeNode) -> Iterable<FakeNode> = { it.children }
        val stringsOf: (FakeNode) -> Collection<String> = { it.strings }
        val nodeKeyOf: (FakeNode) -> Any = { it.id }

        assertTrue(
            VideoCapabilityPolicy.matchesTwoHopStringReader(
                directNodes = outerCapability.children,
                childrenOf = childrenOf,
                stringsOf = stringsOf,
                nodeKeyOf = nodeKeyOf,
                needle = prefKey,
            ),
        )
        // 内层列表加载器自身直接调用引用字符串的读取器，不算外层能力判定
        assertFalse(
            VideoCapabilityPolicy.matchesTwoHopStringReader(
                directNodes = listLoader.children,
                childrenOf = childrenOf,
                stringsOf = stringsOf,
                nodeKeyOf = nodeKeyOf,
                needle = prefKey,
            ),
        )
    }

    @Test
    fun twoHopStringReaderSeparatesPrefKeysAndDeduplicatesNodes() {
        val readerFrc = FakeNode("readerFrc", strings = listOf("pref_vtb_support_frc_apps"))
        val loaderFrc = FakeNode("loaderFrc", children = listOf(readerFrc))
        val outerVpp = FakeNode("outerVpp", children = listOf(loaderFrc))

        val childrenOf: (FakeNode) -> Iterable<FakeNode> = { it.children }
        val stringsOf: (FakeNode) -> Collection<String> = { it.strings }
        val nodeKeyOf: (FakeNode) -> Any = { it.id }

        assertFalse(
            VideoCapabilityPolicy.matchesTwoHopStringReader(
                directNodes = outerVpp.children,
                childrenOf = childrenOf,
                stringsOf = stringsOf,
                nodeKeyOf = nodeKeyOf,
                needle = "pref_vtb_support_vpp_apps",
            ),
        )
        assertTrue(
            VideoCapabilityPolicy.matchesTwoHopStringReader(
                directNodes = outerVpp.children,
                childrenOf = childrenOf,
                stringsOf = stringsOf,
                nodeKeyOf = nodeKeyOf,
                needle = "pref_vtb_support_frc_apps",
            ),
        )

        // 同 nodeKey 的重复节点只展开一次子节点
        val dupA = FakeNode("dup", children = listOf(FakeNode("leafA")))
        val dupB = FakeNode("dup", children = listOf(FakeNode("leafB")))
        var expandCount = 0
        val countingChildrenOf: (FakeNode) -> Iterable<FakeNode> = {
            expandCount++
            it.children
        }
        assertFalse(
            VideoCapabilityPolicy.matchesTwoHopStringReader(
                directNodes = listOf(dupA, dupB),
                childrenOf = countingChildrenOf,
                stringsOf = stringsOf,
                nodeKeyOf = nodeKeyOf,
                needle = "pref_vtb_support_frc_apps",
            ),
        )
        assertEquals(1, expandCount)
    }

    @Test
    fun pureSignaturesAndPoliciesNeverRequireAndroidFrameworkClasses() {
        // 这些类加载/校验在普通 JVM 单元测试中运行成功，即证明纯逻辑对象未初始化任何 Android 框架类。
        assertTrue(MacroPolicy.isSafeListProvider(List::class.java, 0))
        assertEquals(100, ScoreLockPolicy.returnValueForMethod("s"))
        assertEquals("启用应用", AppDisablePolicy.menuTitle(false))
    }
}
