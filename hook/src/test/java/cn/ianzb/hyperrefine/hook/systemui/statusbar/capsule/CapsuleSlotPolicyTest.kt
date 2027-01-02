package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapsuleSlotPolicyTest {

    private fun config(
        enabled: Boolean = true,
        style: String = CapsuleBarKeys.STYLE_CAPSULE,
        items: String = "net,battery,bluetooth",
        ringCenter: String = "net",
        maxItems: Int = 5,
    ) = CapsuleConfig.DEFAULT.copy(
        enabled = enabled,
        style = style,
        capsuleItems = items,
        capsuleMaxItems = maxItems,
        ringCenterItem = ringCenter,
    )

    @Test fun disabledCapsuleNeverHidesNativeIcons() {
        assertFalse(CapsuleSlotPolicy.shouldHideSlot("mobile", config(enabled = false)))
        assertFalse(CapsuleSlotPolicy.shouldHideSlot("wifi", config(enabled = false)))
        assertFalse(CapsuleSlotPolicy.shouldHideSlot("bluetooth", config(enabled = false)))
    }

    @Test fun signalVpnAndNoSimSlotsAreAlwaysCoveredWhenEnabled() {
        for (slot in listOf("mobile", "mobile2", "mobile_1", "stacked_wifi", "vpn", "nosim", "no_sim")) {
            assertTrue(slot, CapsuleSlotPolicy.shouldHideSlot(slot, config(items = "battery,alarm")))
        }
        assertFalse(CapsuleSlotPolicy.shouldHideSlot("com.example/.Notif", config()))
        assertFalse(CapsuleSlotPolicy.shouldHideSlot("com.example.mobile", config()))
    }

    @Test fun optionalSlotsFollowCapsuleItemsAndRingCenter() {
        val cfg = config(items = "battery,net,bluetooth,alarm")
        assertTrue(CapsuleSlotPolicy.shouldHideSlot("wifi", cfg))
        assertTrue(CapsuleSlotPolicy.shouldHideSlot("slave_wifi", cfg))
        assertTrue(CapsuleSlotPolicy.shouldHideSlot("bluetooth", cfg))
        assertTrue(CapsuleSlotPolicy.shouldHideSlot("alarm_clock", cfg))
        assertFalse(CapsuleSlotPolicy.shouldHideSlot("nfc", cfg))
        assertFalse(CapsuleSlotPolicy.shouldHideSlot("location", cfg))
        assertFalse(CapsuleSlotPolicy.shouldHideSlot("zen", cfg))
        assertFalse(CapsuleSlotPolicy.shouldHideSlot("networkspeed", cfg))

        val ringNet = config(style = CapsuleBarKeys.STYLE_RING, ringCenter = "net")
        assertTrue(CapsuleSlotPolicy.shouldHideSlot("wifi", ringNet))
        assertFalse(CapsuleSlotPolicy.shouldHideSlot("nfc", ringNet))
        assertFalse(CapsuleSlotPolicy.shouldHideSlot("bluetooth", ringNet))

        val ringAlarm = config(style = CapsuleBarKeys.STYLE_RING, ringCenter = "alarm")
        assertFalse(CapsuleSlotPolicy.shouldHideSlot("wifi", ringAlarm))
        assertTrue(CapsuleSlotPolicy.shouldHideSlot("alarm", ringAlarm))
        assertFalse(CapsuleSlotPolicy.shouldHideSlot("nfc", ringAlarm))
    }
}
