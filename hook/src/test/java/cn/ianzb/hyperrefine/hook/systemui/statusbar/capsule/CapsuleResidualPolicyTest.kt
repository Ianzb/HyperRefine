package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapsuleResidualPolicyTest {

    @Test fun clipScopeOnlyTouchesDirectParentWhenNativelyClipped() {
        assertFalse(CapsuleResidualPolicy.directParentNeedsClipDisable(false, false))
        assertTrue(CapsuleResidualPolicy.directParentNeedsClipDisable(true, false))
        assertTrue(CapsuleResidualPolicy.directParentNeedsClipDisable(false, true))
        assertTrue(CapsuleResidualPolicy.directParentNeedsClipDisable(true, true))
    }

    @Test fun modernRootRequiresModernStatusBarViewInHierarchy() {
        val mobileHierarchy = listOf(
            "com.android.systemui.statusbar.pipeline.mobile.ui.view.ModernStatusBarMobileView",
            "com.android.systemui.statusbar.pipeline.shared.ui.view.ModernStatusBarView",
            "com.android.systemui.statusbar.pipeline.shared.ui.view.BaseStatusBarFrameLayout",
            "android.widget.FrameLayout",
            "android.view.ViewGroup",
            "android.view.View",
        )
        assertTrue(CapsuleResidualPolicy.isModernStatusBarRootHierarchy(mobileHierarchy))
        assertFalse(
            CapsuleResidualPolicy.isModernStatusBarRootHierarchy(
                listOf("android.widget.TextView", "android.view.View"),
            ),
        )
        assertFalse(
            CapsuleResidualPolicy.isModernStatusBarRootHierarchy(
                listOf("android.widget.ImageView", "android.view.View"),
            ),
        )
    }

    @Test fun suppressOnlyTargetHiddenSlotsOnModernRoots() {
        val modernHierarchy = listOf(
            "com.android.systemui.statusbar.pipeline.mobile.ui.view.ModernStatusBarMobileView",
            "com.android.systemui.statusbar.pipeline.shared.ui.view.ModernStatusBarView",
        )
        val plainHierarchy = listOf("android.widget.TextView", "android.view.View")
        assertTrue(CapsuleResidualPolicy.shouldSuppressRoot("mobile", modernHierarchy))
        assertTrue(CapsuleResidualPolicy.shouldSuppressRoot("wifi", modernHierarchy))
        assertTrue(CapsuleResidualPolicy.shouldSuppressRoot("mobile_type", modernHierarchy))
        // 非目标槽位（例如网速、时钟）不处理。
        assertFalse(CapsuleResidualPolicy.shouldSuppressRoot("network_speed", modernHierarchy))
        assertFalse(CapsuleResidualPolicy.shouldSuppressRoot("clock", modernHierarchy))
        assertFalse(CapsuleResidualPolicy.shouldSuppressRoot(null, modernHierarchy))
        assertFalse(CapsuleResidualPolicy.shouldSuppressRoot("", modernHierarchy))
        // 禁止全局隐藏任意 TextView / ImageView / 信号容器子类。
        assertFalse(CapsuleResidualPolicy.shouldSuppressRoot("mobile_type", plainHierarchy))
        assertFalse(CapsuleResidualPolicy.shouldSuppressRoot("mobile", plainHierarchy))
    }
}
