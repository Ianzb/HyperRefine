package cn.ianzb.hyperrefine.hook.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantB3WidgetLimitHookTest {

    @Test
    fun keyAndTargetPackageMatchApprovedItem() {
        assertEquals("b3_personalassistant_unlock_widget_limit", AssistantB3Keys.UNLOCK_WIDGET_LIMIT)
        assertEquals("com.miui.personalassistant", AssistantB3Keys.TARGET_PACKAGE)
    }

    @Test
    fun bypassOnlyForcesNotLimitedWhenEnabled() {
        assertEquals(false, AssistantB3WidgetLimitHook.bypassResult(true))
        assertNull(AssistantB3WidgetLimitHook.bypassResult(false))
    }

    @Test
    fun acceptsLimitResultShapedClassAndNoArgBooleanMethod() {
        assertTrue(AssistantB3WidgetLimitHook.hasLimitResultShape(FakeLimitResult::class.java))
        val method = FakeLimitResult::class.java.getDeclaredMethod("a")
        AssistantB3WidgetLimitHook.verifyLimitMethod(method)
    }

    @Test
    fun rejectsMethodWithParameter() {
        val method = FakeLimitResult::class.java.getDeclaredMethod("b", String::class.java)
        assertThrows(IllegalArgumentException::class.java) {
            AssistantB3WidgetLimitHook.verifyLimitMethod(method)
        }
    }

    @Test
    fun rejectsNonBooleanReturnAndStaticMethod() {
        val intMethod = FakeLimitResult::class.java.getDeclaredMethod("c")
        assertThrows(IllegalArgumentException::class.java) {
            AssistantB3WidgetLimitHook.verifyLimitMethod(intMethod)
        }
        val staticMethod = FakeLimitResult::class.java.getDeclaredMethod("d")
        assertThrows(IllegalArgumentException::class.java) {
            AssistantB3WidgetLimitHook.verifyLimitMethod(staticMethod)
        }
    }

    @Test
    fun rejectsClassWithoutPerPackageQuery() {
        assertFalse(AssistantB3WidgetLimitHook.hasLimitResultShape(MissingQueryFake::class.java))
    }

    @Test
    fun rejectsClassWithoutLimitUnitLayout() {
        assertFalse(AssistantB3WidgetLimitHook.hasLimitResultShape(MissingUnitsFake::class.java))
        assertFalse(AssistantB3WidgetLimitHook.hasLimitResultShape(MissingSetFake::class.java))
        assertFalse(AssistantB3WidgetLimitHook.hasLimitResultShape(ShallowUnitsFake::class.java))
    }

    private class ShallowUnit {
        @JvmField var limitType = 0
        @JvmField var count = 0
    }

    private class ShallowUnitsFake {
        @JvmField val ip = ShallowUnit()
        @JvmField val nip = ShallowUnit()
        @JvmField val maml = ShallowUnit()
        @JvmField val all = ShallowUnit()
        @JvmField val excluded = LinkedHashSet<String>()

        fun a(): Boolean = true

        fun b(pkg: String?): Boolean = pkg != null
    }

    private class FakeUnit {
        @JvmField var limitType = 0
        @JvmField var count = 0
        @JvmField var limit = 0
        @JvmField var warning = 0
    }

    private class FakeLimitResult {
        @JvmField val ip = FakeUnit()
        @JvmField val nip = FakeUnit()
        @JvmField val maml = FakeUnit()
        @JvmField val all = FakeUnit()
        @JvmField val excluded = LinkedHashSet<String>()

        fun a(): Boolean = all.limitType == AssistantB3WidgetLimitHook.HARD_LIMIT_TYPE

        fun b(pkg: String?): Boolean = a() || (pkg != null && !excluded.contains(pkg))

        fun c(): Int = all.count

        companion object {
            @JvmStatic fun d(): Boolean = true
        }
    }

    private class MissingQueryFake {
        @JvmField val ip = FakeUnit()
        @JvmField val nip = FakeUnit()
        @JvmField val maml = FakeUnit()
        @JvmField val all = FakeUnit()
        @JvmField val excluded = LinkedHashSet<String>()

        fun a(): Boolean = all.limitType == AssistantB3WidgetLimitHook.HARD_LIMIT_TYPE
    }

    private class MissingUnitsFake {
        @JvmField val ip = FakeUnit()
        @JvmField val nip = FakeUnit()
        @JvmField val excluded = LinkedHashSet<String>()

        fun a(): Boolean = true

        fun b(pkg: String?): Boolean = pkg != null
    }

    private class MissingSetFake {
        @JvmField val ip = FakeUnit()
        @JvmField val nip = FakeUnit()
        @JvmField val maml = FakeUnit()
        @JvmField val all = FakeUnit()

        fun a(): Boolean = true

        fun b(pkg: String?): Boolean = pkg != null
    }
}
