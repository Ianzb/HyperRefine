package cn.ianzb.hyperrefine.ui.component.statusbar

import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusBarPreviewStateTest {

    @Test
    fun sharedPreviewStateKeepsConditionsAndAppearanceAcrossScreens() {
        StatusBarPreviewStateStore.resetForTest()
        try {
            val main = StatusBarPreviewStateStore.shared(darkBackground = false, networkSpeedEnabled = false)
            main.conditions = main.conditions.copy(connected = false, privacyActive = true)
            main.darkBackground = true
            main.customizedAppearance = true

            val detail = StatusBarPreviewStateStore.shared(darkBackground = false, networkSpeedEnabled = false)
            assertSame(main, detail)
            assertTrue(detail.darkBackground)
            assertTrue(detail.customizedAppearance)
            assertFalse(detail.conditions.connected)
            assertTrue(detail.conditions.privacyActive)
        } finally {
            StatusBarPreviewStateStore.resetForTest()
        }
    }
}
