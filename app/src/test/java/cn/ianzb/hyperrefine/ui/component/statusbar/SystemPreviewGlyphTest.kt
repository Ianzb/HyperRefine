package cn.ianzb.hyperrefine.ui.component.statusbar

import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry as Slot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SystemPreviewGlyphTest {
    private val normal = StatusBarPreviewConditions()

    @Test fun privacyDotIsSeparateFromDeviceCameraAndGuestMode() {
        assertEquals(listOf("system_animation_ongoing_dot"), previewResourceNames(PRIVACY_DOT))
        assertEquals("stat_sys_camera", systemPreviewIcon(Slot.CAMERA, normal))
        assertNull(systemPreviewIcon(Slot.PRIVACY_MODE, normal))
        assertEquals("ic_privacy_icon_location", systemPreviewIcon(Slot.LOCATION, normal))
        assertEquals("stat_sys_gps_on", systemPreviewIcon(Slot.GPS, normal))
        assertEquals("stat_sys_quiet_mode", systemPreviewIcon(Slot.ZEN, normal))
    }

    @Test fun networkStatesSelectSystemAssets() {
        assertEquals("stat_sys_wifi_signal_3", systemPreviewIcon(Slot.WIFI, normal))
        assertEquals("stat_sys_wifi_signal_unavailable_3", systemPreviewIcon(Slot.WIFI, normal.copy(connected = false)))
        assertEquals("ic_signal_wifi_off", systemPreviewIcon(Slot.WIFI, normal.copy(enabled = false)))
        assertEquals("stat_sys_signal_null", systemPreviewIcon(Slot.MOBILE, normal.copy(enabled = false)))
        assertEquals("stat_sys_data_bluetooth", systemPreviewIcon(Slot.BLUETOOTH, normal.copy(connected = false)))
    }

    @Test fun activityRequiresConnectionAndRespectsMobileData() {
        assertEquals("stat_sys_signal_inout_left", previewActivity(Slot.MOBILE, normal))
        assertNull(previewActivity(Slot.MOBILE, normal.copy(dataOn = false)))
        assertEquals("stat_sys_wifi_inout", previewActivity(Slot.WIFI, normal.copy(dataOn = false)))
        for (id in listOf(Slot.WIFI, Slot.MOBILE)) {
            assertNull(previewActivity(id, normal.copy(traffic = false)))
            assertNull(previewActivity(id, normal.copy(connected = false)))
            assertNull(previewActivity(id, normal.copy(enabled = false)))
        }
    }

    @Test fun batteryUsesPairedLayersWithoutDuplicateBolt() {
        assertEquals(listOf("battery_meter_bg", "battery_meter_progress_normal"), previewLayers("battery"))
        assertEquals(listOf("battery_meter_bg_charge", "battery_meter_progress_charging"), previewLayers("charging"))
    }

    @Test fun preferTintAndLeaveUnknownSlotsToLocalRenderer() {
        assertEquals(listOf("stat_sys_alarm_tint", "stat_sys_alarm", "stat_sys_alarm_darkmode"),
            previewResourceNames("stat_sys_alarm"))
        assertEquals(listOf("ic_keyboard"), previewResourceNames("ic_keyboard"))
        assertNull(systemPreviewIcon("unknown", normal))
        assertNull(systemPreviewIcon(Slot.CLOCK, normal))
        assertNull(systemPreviewIcon(Slot.MOBILE_TYPE, normal))
    }
}
