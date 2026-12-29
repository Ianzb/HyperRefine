package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

/**
 * 按网络身份维护 Wi-Fi / 蜂窝连接状态（纯 JVM 可测）。
 *
 * 开启热点等网络切换场景下，ConnectivityManager 可能先为新网络回调 `onAvailable`，
 * 再为旧网络回调 `onLost`。如果只用布尔槽记录状态，旧网络的 `onLost` 会误把仍在线的
 * 连接清空，使胶囊误显示无网络占位符。这里按 Network 分别记录在线集合与 Wi-Fi 信号等级：
 * 只有集合为空才判定离线，并且只接受已记录 Wi-Fi 网络的信号等级更新。
 */
internal class CapsuleNetworkTracker<K : Any> {

    data class Status(
        val wifiConnected: Boolean,
        val wifiLevel: Int,
        val cellularDataActive: Boolean,
    )

    private val wifiLevels = LinkedHashMap<K, Int>()
    private val cellNetworks = LinkedHashSet<K>()

    @Synchronized
    fun onWifiAvailable(network: K) {
        wifiLevels.putIfAbsent(network, DEFAULT_WIFI_LEVEL)
    }

    /**
     * 仅更新仍在线的 Wi-Fi 网络信号等级；未知或已丢失网络的迟到回调会被忽略。
     *
     * @return 是否实际应用了该回调。
     */
    @Synchronized
    fun onWifiCapabilitiesChanged(network: K, level: Int): Boolean {
        if (network !in wifiLevels) return false
        wifiLevels[network] = level
        return true
    }

    @Synchronized
    fun onWifiLost(network: K): Boolean = wifiLevels.remove(network) != null

    @Synchronized
    fun onCellAvailable(network: K) {
        cellNetworks.add(network)
    }

    @Synchronized
    fun onCellLost(network: K): Boolean = cellNetworks.remove(network)

    @Synchronized
    fun status(): Status {
        val onWifi = wifiLevels.isNotEmpty()
        val level = if (onWifi) {
            maxOf(MIN_CONNECTED_WIFI_LEVEL, wifiLevels.values.max())
        } else {
            0
        }
        return Status(
            wifiConnected = onWifi,
            wifiLevel = level,
            cellularDataActive = !onWifi && cellNetworks.isNotEmpty(),
        )
    }

    companion object {
        const val DEFAULT_WIFI_LEVEL = 4
        const val MIN_CONNECTED_WIFI_LEVEL = 1
    }
}
