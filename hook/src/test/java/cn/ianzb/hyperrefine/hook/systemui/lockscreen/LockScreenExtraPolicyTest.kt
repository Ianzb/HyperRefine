package cn.ianzb.hyperrefine.hook.systemui.lockscreen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockScreenExtraPolicyTest {

    @Test
    fun bleToastPolicy_matchesOnlyExactBleSuccessResourceEntry() {
        assertTrue(BleToastPolicy.isBleUnlockToastResource(BleToastPolicy.BLE_UNLOCK_SUCCESS_RES_ENTRY))
        assertFalse(BleToastPolicy.isBleUnlockToastResource("miui_keyguard_ble_unlock_fail_msg"))
        assertFalse(BleToastPolicy.isBleUnlockToastResource("miui_keyguard_ble_unlock_succeed"))
        assertFalse(BleToastPolicy.isBleUnlockToastResource(""))
        assertFalse(BleToastPolicy.isBleUnlockToastResource(null))
    }

    @Test
    fun lockScreenKey_isSystemUiOnlyAndNonEmpty() {
        assertEquals("com.android.systemui", LockScreenExtraKeys.TARGET)
        assertTrue(LockScreenExtraKeys.BLE_UNLOCK_TOAST_HIDE.isNotBlank())
    }
}
