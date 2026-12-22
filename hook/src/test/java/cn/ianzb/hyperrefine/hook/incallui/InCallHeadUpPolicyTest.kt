package cn.ianzb.hyperrefine.hook.incallui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InCallHeadUpPolicyTest {

    @Test
    fun suppressesFullScreenWhenAnotherAppIsInForeground() {
        assertTrue(
            InCallHeadUpPolicy.shouldSuppressFullScreen(
                showUi = true,
                topPackage = "com.android.settings",
            )
        )
    }

    @Test
    fun keepsFullScreenOnHomeOrWhenForegroundIsUnknown() {
        assertFalse(
            InCallHeadUpPolicy.shouldSuppressFullScreen(
                showUi = true,
                topPackage = InCallHeadUpPolicy.HOME_PACKAGE,
            )
        )
        assertFalse(InCallHeadUpPolicy.shouldSuppressFullScreen(showUi = true, topPackage = null))
        assertFalse(InCallHeadUpPolicy.shouldSuppressFullScreen(showUi = true, topPackage = ""))
    }

    @Test
    fun leavesCallerChoiceAloneWhenFullScreenWasNotRequested() {
        assertFalse(
            InCallHeadUpPolicy.shouldSuppressFullScreen(
                showUi = false,
                topPackage = "com.android.settings",
            )
        )
    }
}
