package cn.ianzb.hyperrefine.hook.systemui.statusbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusBarTapActionMigrationTest {

    @Test
    fun noLegacyKey_leavesConfigurationUntouched() {
        val plan = StatusBarTapActionMigration.plan(
            hasLegacy = false,
            legacyEnabled = true,
            hasDoubleTapAction = false,
        )
        assertNull(plan.doubleTapAction)
        assertFalse(plan.removeLegacy)
    }

    @Test
    fun enabledLegacyWithoutNewAction_writesLockScreenAndRemovesLegacy() {
        val plan = StatusBarTapActionMigration.plan(
            hasLegacy = true,
            legacyEnabled = true,
            hasDoubleTapAction = false,
        )
        assertEquals(StatusBarExtraKeys.ACTION_LOCK_SCREEN, plan.doubleTapAction)
        assertTrue(plan.removeLegacy)
    }

    @Test
    fun enabledLegacyWithNewAction_keepsNewActionAndRemovesLegacy() {
        val plan = StatusBarTapActionMigration.plan(
            hasLegacy = true,
            legacyEnabled = true,
            hasDoubleTapAction = true,
        )
        assertNull(plan.doubleTapAction)
        assertTrue(plan.removeLegacy)
    }

    @Test
    fun disabledLegacy_onlyRemovesLegacy() {
        val plan = StatusBarTapActionMigration.plan(
            hasLegacy = true,
            legacyEnabled = false,
            hasDoubleTapAction = false,
        )
        assertNull(plan.doubleTapAction)
        assertTrue(plan.removeLegacy)
    }
}
