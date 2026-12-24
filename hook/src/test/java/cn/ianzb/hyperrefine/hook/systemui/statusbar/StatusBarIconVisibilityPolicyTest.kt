package cn.ianzb.hyperrefine.hook.systemui.statusbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusBarIconVisibilityPolicyTest {

    @Test
    fun surfaceHideOnlyAppliesToControlCenterModes() {
        assertEquals(
            true,
            StatusBarIconVisibilityPolicy.surfaceHide(StatusBarIconMode.CC_ONLY_SHOW.value, centerHost = false),
        )
        assertEquals(
            false,
            StatusBarIconVisibilityPolicy.surfaceHide(StatusBarIconMode.CC_ONLY_SHOW.value, centerHost = true),
        )
        assertEquals(
            false,
            StatusBarIconVisibilityPolicy.surfaceHide(StatusBarIconMode.CC_ONLY_HIDE.value, centerHost = false),
        )
        assertEquals(
            true,
            StatusBarIconVisibilityPolicy.surfaceHide(StatusBarIconMode.CC_ONLY_HIDE.value, centerHost = true),
        )
        assertNull(StatusBarIconVisibilityPolicy.surfaceHide(StatusBarIconMode.HIDDEN.value, centerHost = true))
        assertNull(StatusBarIconVisibilityPolicy.surfaceHide(StatusBarIconMode.SYSTEM.value, centerHost = false))
    }

    @Test
    fun hiddenModernSlotsAreIgnoredInControlCenterAndTransitionGroups() {
        val wifi = StatusBarIconRegistry.byId(StatusBarIconRegistry.WIFI)!!
        val mobile = StatusBarIconRegistry.byId(StatusBarIconRegistry.MOBILE)!!
        listOf(wifi, mobile).forEach { component ->
            assertFalse(component.synthetic)
            assertTrue(
                StatusBarIconVisibilityPolicy.ignoredHide(
                    synthetic = component.synthetic,
                    surfaceHide = null,
                    hide = true,
                ),
            )
            assertFalse(
                StatusBarIconVisibilityPolicy.ignoredHide(
                    synthetic = component.synthetic,
                    surfaceHide = null,
                    hide = false,
                ),
            )
        }
    }

    @Test
    fun controlCenterModesKeepPerHostIgnoredSemantics() {
        // 仅控制中心显示：状态栏/过渡组（surfaceHide=true）忽略，正常 CC 头按自身宿主判定。
        assertTrue(StatusBarIconVisibilityPolicy.ignoredHide(false, surfaceHide = true, hide = false))
        assertFalse(StatusBarIconVisibilityPolicy.ignoredHide(false, surfaceHide = false, hide = true))
        // 仅控制中心隐藏：状态栏/过渡组（surfaceHide=false）不忽略，正常 CC 头忽略。
        assertTrue(StatusBarIconVisibilityPolicy.ignoredHide(false, surfaceHide = true, hide = true))
        assertFalse(StatusBarIconVisibilityPolicy.ignoredHide(false, surfaceHide = false, hide = false))

        // 合成组件继续按宿主忽略或按自身隐藏状态忽略。
        assertTrue(StatusBarIconVisibilityPolicy.ignoredHide(true, surfaceHide = true, hide = false))
        assertTrue(StatusBarIconVisibilityPolicy.ignoredHide(true, surfaceHide = false, hide = true))
        assertFalse(StatusBarIconVisibilityPolicy.ignoredHide(true, surfaceHide = false, hide = false))
    }

    @Test
    fun moduleIgnoredOwnershipPreservesNativeBlockedSlots() {
        val ignored = mutableListOf("headset")
        val moduleOwned = mutableSetOf<String>()

        assertFalse(StatusBarIconVisibilityPolicy.applyIgnoredSlot(ignored, moduleOwned, "headset", true))
        assertTrue(moduleOwned.isEmpty())

        assertTrue(StatusBarIconVisibilityPolicy.applyIgnoredSlot(ignored, moduleOwned, "wifi", true))
        assertTrue(StatusBarIconVisibilityPolicy.applyIgnoredSlot(ignored, moduleOwned, "mobile", true))
        assertEquals(listOf("headset", "wifi", "mobile"), ignored)
        assertEquals(setOf("wifi", "mobile"), moduleOwned)
        assertFalse("重复忽略已存在的模块项不应再次标记变化", StatusBarIconVisibilityPolicy.applyIgnoredSlot(ignored, moduleOwned, "wifi", true))

        assertTrue(StatusBarIconVisibilityPolicy.applyIgnoredSlot(ignored, moduleOwned, "wifi", false))
        assertFalse("释放原生忽略项不能移除，也不应标记变化", StatusBarIconVisibilityPolicy.applyIgnoredSlot(ignored, moduleOwned, "headset", false))
        assertEquals(listOf("headset", "mobile"), ignored)
        assertEquals(setOf("mobile"), moduleOwned)
        assertFalse(StatusBarIconVisibilityPolicy.applyIgnoredSlot(ignored, moduleOwned, "wifi", false))

        assertTrue(StatusBarIconVisibilityPolicy.applyIgnoredSlot(ignored, moduleOwned, "mobile", false))
        assertEquals(listOf("headset"), ignored)
        assertTrue(moduleOwned.isEmpty())
    }
}
