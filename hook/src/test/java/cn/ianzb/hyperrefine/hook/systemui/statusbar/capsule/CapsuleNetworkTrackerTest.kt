package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapsuleNetworkTrackerTest {

    @Test
    fun oldCellularLostAfterNewAvailableKeepsCellularActive() {
        val tracker = CapsuleNetworkTracker<String>()
        tracker.onCellAvailable("cell-old")
        assertTrue(tracker.status().cellularDataActive)

        // 开启热点触发 APN 重拨：新网络 onAvailable 先到，旧网络 onLost 后到。
        tracker.onCellAvailable("cell-new")
        assertTrue(tracker.onCellLost("cell-old"))

        val status = tracker.status()
        assertFalse(status.wifiConnected)
        assertTrue(status.cellularDataActive)
        assertEquals(0, status.wifiLevel)

        assertTrue(tracker.onCellLost("cell-new"))
        assertFalse(tracker.status().cellularDataActive)
    }

    @Test
    fun duplicateCellularAvailableIsIdempotent() {
        val tracker = CapsuleNetworkTracker<String>()
        tracker.onCellAvailable("cell-a")
        tracker.onCellAvailable("cell-a")
        tracker.onCellLost("cell-a")
        assertFalse(tracker.status().cellularDataActive)
    }

    @Test
    fun unknownCellularLostIsIgnoredAndDoesNotClearActiveNetwork() {
        val tracker = CapsuleNetworkTracker<String>()
        tracker.onCellAvailable("cell-a")
        assertFalse(tracker.onCellLost("cell-unknown"))
        assertTrue(tracker.status().cellularDataActive)
    }

    @Test
    fun wifiTakesPriorityAndFallsBackToRemainingCellular() {
        val tracker = CapsuleNetworkTracker<String>()
        tracker.onCellAvailable("cell-a")
        tracker.onWifiAvailable("wifi-a")
        tracker.onWifiCapabilitiesChanged("wifi-a", 3)

        val onWifi = tracker.status()
        assertTrue(onWifi.wifiConnected)
        assertEquals(3, onWifi.wifiLevel)
        assertFalse(onWifi.cellularDataActive)

        tracker.onWifiLost("wifi-a")
        val fallback = tracker.status()
        assertFalse(fallback.wifiConnected)
        assertEquals(0, fallback.wifiLevel)
        assertTrue(fallback.cellularDataActive)
    }

    @Test
    fun wifiCapabilitiesOnlyApplyToRecordedNetwork() {
        val tracker = CapsuleNetworkTracker<String>()
        assertFalse(tracker.onWifiCapabilitiesChanged("ghost", 1))
        assertEquals(
            CapsuleNetworkTracker.Status(false, 0, false),
            tracker.status(),
        )

        tracker.onWifiAvailable("wifi-a")
        assertEquals(CapsuleNetworkTracker.DEFAULT_WIFI_LEVEL, tracker.status().wifiLevel)
        assertTrue(tracker.onWifiCapabilitiesChanged("wifi-a", 2))
        assertEquals(2, tracker.status().wifiLevel)

        // 已丢失网络迟到的信号等级回调不能影响当前显示。
        assertFalse(tracker.onWifiCapabilitiesChanged("wifi-old", 4))
        assertEquals(2, tracker.status().wifiLevel)

        assertTrue(tracker.onWifiLost("wifi-a"))
        assertFalse(tracker.onWifiLost("wifi-a"))
        val offline = tracker.status()
        assertFalse(offline.wifiConnected)
        assertEquals(0, offline.wifiLevel)
    }

    @Test
    fun wifiHandoverKeepsConnectedUntilLastNetworkLost() {
        val tracker = CapsuleNetworkTracker<String>()
        tracker.onWifiAvailable("wifi-a")
        tracker.onWifiCapabilitiesChanged("wifi-a", 2)
        tracker.onWifiAvailable("wifi-b")
        tracker.onWifiCapabilitiesChanged("wifi-b", 3)

        // 新网络先可用、旧网络后丢失时保持 Wi-Fi 在线，不闪回蜂窝或占位图标。
        assertTrue(tracker.onWifiLost("wifi-a"))
        val status = tracker.status()
        assertTrue(status.wifiConnected)
        assertEquals(3, status.wifiLevel)
        assertFalse(status.cellularDataActive)

        assertTrue(tracker.onWifiLost("wifi-b"))
        assertFalse(tracker.status().wifiConnected)
    }

    @Test
    fun connectedWifiLevelNeverDropsBelowOne() {
        val tracker = CapsuleNetworkTracker<String>()
        tracker.onWifiAvailable("wifi-a")
        tracker.onWifiCapabilitiesChanged("wifi-a", 0)
        assertEquals(CapsuleNetworkTracker.MIN_CONNECTED_WIFI_LEVEL, tracker.status().wifiLevel)
    }
}
