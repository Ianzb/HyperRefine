package cn.ianzb.hyperrefine.hook.phone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhonePolicyTest {

    @Test
    fun dualSimUnlockRequiresEnabledAndAtLeastTwoSims() {
        assertTrue(PhonePolicy.shouldOverrideSmartDualSimHidden(enabled = true, insertedSimCount = 2))
        assertTrue(PhonePolicy.shouldOverrideSmartDualSimHidden(enabled = true, insertedSimCount = 3))
        assertFalse(PhonePolicy.shouldOverrideSmartDualSimHidden(enabled = true, insertedSimCount = 1))
        assertFalse(PhonePolicy.shouldOverrideSmartDualSimHidden(enabled = true, insertedSimCount = 0))
        assertFalse(PhonePolicy.shouldOverrideSmartDualSimHidden(enabled = true, insertedSimCount = null))
        assertFalse(PhonePolicy.shouldOverrideSmartDualSimHidden(enabled = false, insertedSimCount = 2))

        assertTrue(PhonePolicy.shouldOverrideViceSlotVolteHidden(enabled = true, insertedSimCount = 2))
        assertFalse(PhonePolicy.shouldOverrideViceSlotVolteHidden(enabled = true, insertedSimCount = 1))
        assertFalse(PhonePolicy.shouldOverrideViceSlotVolteHidden(enabled = true, insertedSimCount = null))
        assertFalse(PhonePolicy.shouldOverrideViceSlotVolteHidden(enabled = false, insertedSimCount = 2))
    }

    @Test
    fun crossSimCallingSyncOnlyFollowsEnabledRequest() {
        assertTrue(PhonePolicy.shouldSyncCrossSimCalling(enabled = true, enabledArg = true))
        assertFalse(PhonePolicy.shouldSyncCrossSimCalling(enabled = true, enabledArg = false))
        assertFalse(PhonePolicy.shouldSyncCrossSimCalling(enabled = true, enabledArg = null))
        assertFalse(PhonePolicy.shouldSyncCrossSimCalling(enabled = false, enabledArg = true))
    }

    @Test
    fun crossSimConfigOnlyMutatesNonEmptyBundle() {
        assertTrue(PhonePolicy.shouldAddCrossSimConfig(enabled = true, resultIsEmpty = false))
        assertFalse(PhonePolicy.shouldAddCrossSimConfig(enabled = true, resultIsEmpty = true))
        assertFalse(PhonePolicy.shouldAddCrossSimConfig(enabled = false, resultIsEmpty = false))
    }

    @Test
    fun qcVodataOnlySkipsWhenUserEnabledCrossSimCalling() {
        assertTrue(PhonePolicy.shouldSkipQcVodata(enabled = true, enableArg = false, crossSimCallSwitch = 1))
        assertFalse(PhonePolicy.shouldSkipQcVodata(enabled = true, enableArg = true, crossSimCallSwitch = 1))
        assertFalse(PhonePolicy.shouldSkipQcVodata(enabled = true, enableArg = null, crossSimCallSwitch = 1))
        assertFalse(PhonePolicy.shouldSkipQcVodata(enabled = true, enableArg = false, crossSimCallSwitch = 0))
        assertFalse(PhonePolicy.shouldSkipQcVodata(enabled = true, enableArg = false, crossSimCallSwitch = null))
        assertFalse(PhonePolicy.shouldSkipQcVodata(enabled = false, enableArg = false, crossSimCallSwitch = 1))
    }
}
