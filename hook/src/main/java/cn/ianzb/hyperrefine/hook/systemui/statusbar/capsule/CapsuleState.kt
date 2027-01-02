/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 7b8a0b8f779f585f10773902127f5c60f2e1ed93.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: single event-driven snapshot source with bind/unbind lifecycle, no 2s VPN polling,
 * and main-thread coalesced change notification.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.media.AudioManager
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.telephony.ServiceState
import android.telephony.SignalStrength
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import android.view.View
import cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule.CapsuleBarKeys as Keys
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Method

/** 电池 / 网络 / 信号快照；只在胶囊启用期间绑定系统监听。 */
class CapsuleState {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val lock = Any()

    @Volatile private var bound = false
    @Volatile private var appContext: Context? = null
    @Volatile private var notifyPosted = false

    @Volatile var onChanged: (() -> Unit)? = null

    @Volatile var snapBattery = 100
    @Volatile var snapCharging = false
    @Volatile var snapPowerSave = false
    @Volatile var snapWifiConn = false
    @Volatile var snapWifiLevel = 0
    @Volatile var snapCellActive = false
    @Volatile var snapVpnWifi = false
    @Volatile var snapVpnCellSlot = -1
    @Volatile var snapSim1Level = -1
    @Volatile var snapSim1Is5G = false
    @Volatile var snapSim1Roam = false
    @Volatile var snapSim2Level = -1
    @Volatile var snapSim2Is5G = false
    @Volatile var snapSim2Roam = false
    @Volatile var snapSim1NetGen = "4G"
    @Volatile var snapSim2NetGen = "4G"
    @Volatile var snapDataSlot = -1

    @Volatile var snapBtOn = false
    @Volatile var snapBtConnected = false
    @Volatile var snapNfcOn = false
    @Volatile var snapRingerMode = AudioManager.RINGER_MODE_NORMAL
    @Volatile var snapPowerWatts = -1f
    @Volatile var snapAlarmOn = false
    @Volatile var snapLocationOn = false
    @Volatile var snapDndOn = false
    @Volatile var snapHotspotOn = false
    @Volatile var snapBatteryTempC = 0f
    @Volatile var snapAirplaneOn = false
    @Volatile var snapRxBps = 0L
    @Volatile var snapTxBps = 0L

    private var dualCellBattery = false
    private var lastVoltageMv = 0
    private var lastRawCurrent = 0L
    private var currentIsMicroAmps: Boolean? = null
    private var currentNowSupported = false
    private var telemetryRunnable: Runnable? = null

    private val receivers = mutableListOf<BroadcastReceiver>()
    private val networkCallbacks = mutableListOf<ConnectivityManager.NetworkCallback>()
    private var connectivity: ConnectivityManager? = null
    private var subscriptionsListener: SubscriptionManager.OnSubscriptionsChangedListener? = null
    private var subscriptionManager: SubscriptionManager? = null
    private val telephonyBindings = mutableListOf<TelephonyBinding>()

    private class TelephonyBinding(
        val tm: TelephonyManager,
        val callback: TelephonyCallback,
    )

    fun applySnapshotToView(v: CircularStatusView) {
        var changed = false
        if (v.batteryLevel != snapBattery) { v.batteryLevel = snapBattery; changed = true }
        if (v.isCharging != snapCharging) { v.setChargingState(snapCharging); changed = true }
        if (v.isPowerSaveMode != snapPowerSave) { v.isPowerSaveMode = snapPowerSave; changed = true }
        if (v.wifiConnected != snapWifiConn) { v.wifiConnected = snapWifiConn; changed = true }
        if (v.wifiLevel != snapWifiLevel) { v.wifiLevel = snapWifiLevel; changed = true }
        if (v.cellularDataActive != snapCellActive) {
            v.cellularDataActive = snapCellActive
            changed = true
        }
        if (v.vpnOnWifi != snapVpnWifi) { v.vpnOnWifi = snapVpnWifi; changed = true }
        if (v.vpnCellularSlot != snapVpnCellSlot) {
            v.vpnCellularSlot = snapVpnCellSlot
            changed = true
        }
        if (v.sim1Level != snapSim1Level) { v.sim1Level = snapSim1Level; changed = true }
        if (v.sim1Is5G != snapSim1Is5G) { v.sim1Is5G = snapSim1Is5G; changed = true }
        if (v.sim1Roam != snapSim1Roam) { v.sim1Roam = snapSim1Roam; changed = true }
        if (v.sim2Level != snapSim2Level) { v.sim2Level = snapSim2Level; changed = true }
        if (v.sim2Is5G != snapSim2Is5G) { v.sim2Is5G = snapSim2Is5G; changed = true }
        if (v.sim2Roam != snapSim2Roam) { v.sim2Roam = snapSim2Roam; changed = true }
        if (v.sim1NetGen != snapSim1NetGen) { v.sim1NetGen = snapSim1NetGen; changed = true }
        if (v.sim2NetGen != snapSim2NetGen) { v.sim2NetGen = snapSim2NetGen; changed = true }
        if (v.dataSlot != snapDataSlot) { v.dataSlot = snapDataSlot; changed = true }
        if (v.btOn != snapBtOn) { v.btOn = snapBtOn; changed = true }
        if (v.btConnected != snapBtConnected) { v.btConnected = snapBtConnected; changed = true }
        if (v.nfcOn != snapNfcOn) { v.nfcOn = snapNfcOn; changed = true }
        if (v.ringerMode != snapRingerMode) { v.ringerMode = snapRingerMode; changed = true }
        if (v.powerWatts != snapPowerWatts) { v.powerWatts = snapPowerWatts; changed = true }
        if (v.alarmOn != snapAlarmOn) { v.alarmOn = snapAlarmOn; changed = true }
        if (v.locationOn != snapLocationOn) { v.locationOn = snapLocationOn; changed = true }
        if (v.dndOn != snapDndOn) { v.dndOn = snapDndOn; changed = true }
        if (v.hotspotOn != snapHotspotOn) { v.hotspotOn = snapHotspotOn; changed = true }
        if (v.batteryTempC != snapBatteryTempC) { v.batteryTempC = snapBatteryTempC; changed = true }
        if (v.airplaneOn != snapAirplaneOn) { v.airplaneOn = snapAirplaneOn; changed = true }
        if (v.rxBps != snapRxBps) { v.rxBps = snapRxBps; changed = true }
        if (v.txBps != snapTxBps) { v.txBps = snapTxBps; changed = true }
        if (changed) v.postInvalidate()
    }

    /** 合并主线程通知，避免广播 / 网络回调风暴触发多次重绘。 */
    fun notifyChanged() {
        if (notifyPosted || !bound) return
        notifyPosted = true
        mainHandler.post {
            notifyPosted = false
            onChanged?.invoke()
        }
    }

    @SuppressLint("MissingPermission")
    fun bind(context: Context) {
        if (bound || context == null) return
        val app = context.applicationContext ?: context
        synchronized(lock) {
            if (bound) return
            bound = true
            appContext = app
        }
        runCatching { bindInternal(app) }.onFailure {
            HookHelper.log("CapsuleBar state bind failed", it)
        }
    }

    fun unbind() {
        val ctx: Context?
        synchronized(lock) {
            if (!bound) return
            bound = false
            ctx = appContext
            telephonyBindings.forEach { binding ->
                runCatching { binding.tm.unregisterTelephonyCallback(binding.callback) }
            }
            telephonyBindings.clear()
            subscriptionManager?.let { sm ->
                subscriptionsListener?.let { listener ->
                    runCatching { sm.removeOnSubscriptionsChangedListener(listener) }
                }
            }
            subscriptionsListener = null
            subscriptionManager = null
            connectivity?.let { cm ->
                networkCallbacks.forEach { runCatching { cm.unregisterNetworkCallback(it) } }
            }
            networkCallbacks.clear()
            connectivity = null
            if (ctx != null) {
                receivers.forEach { runCatching { ctx.unregisterReceiver(it) } }
            }
            receivers.clear()
            appContext = null
        }
        telemetryRunnable?.let { mainHandler.removeCallbacks(it) }
        telemetryRunnable = null
        mainHandler.removeCallbacksAndMessages(null)
        notifyPosted = false
    }

    /** 双电芯机型功率翻倍/还原；仅在配置变更时调用。 */
    private fun readPowerSave(context: Context, pm: PowerManager): Boolean {
        val aosp = runCatching { pm.isPowerSaveMode }.getOrDefault(false)
        if (aosp) return true
        return runCatching {
            android.provider.Settings.System.getInt(
                context.contentResolver,
                "POWER_SAVE_MODE_OPEN",
                0,
            ) == 1
        }.getOrDefault(false)
    }

    fun setDualCellBattery(enabled: Boolean) {
        if (dualCellBattery == enabled) return
        dualCellBattery = enabled
        if (bound) {
            // 绑定期间按当前真实电流重新计算，避免在已乘 2 的读数上再次翻倍。
            val liveWatts = readBatteryPowerWatts(null)
            if (kotlin.math.abs(liveWatts - snapPowerWatts) > 0.05f) {
                snapPowerWatts = liveWatts
                notifyChanged()
            }
        } else if (snapPowerWatts > 0.05f) {
            snapPowerWatts = if (enabled) snapPowerWatts * 2f else snapPowerWatts * 0.5f
            notifyChanged()
        }
    }

    private fun registerReceiver(ctx: Context, receiver: BroadcastReceiver, filter: IntentFilter): Intent? =
        runCatching { ctx.registerReceiver(receiver, filter) }
            .onSuccess { receivers += receiver }
            .getOrNull()

    private fun registerExportedReceiver(ctx: Context, receiver: BroadcastReceiver, filter: IntentFilter) {
        val result = runCatching {
            ctx.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            true
        }
        if (result.getOrDefault(false)) {
            receivers += receiver
        } else {
            registerReceiver(ctx, receiver, filter)
        }
    }

    private fun addNetworkCallback(
        cm: ConnectivityManager,
        request: NetworkRequest,
        callback: ConnectivityManager.NetworkCallback,
    ) {
        cm.registerNetworkCallback(request, callback)
        networkCallbacks += callback
    }

    private fun resolveGlobalDataSlot(): Int {
        try {
            val defSub = SubscriptionManager.getDefaultDataSubscriptionId()
            if (defSub != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                val slot = SubscriptionManager.getSlotIndex(defSub)
                if (slot == 0 || slot == 1) return slot
            }
        } catch (_: Throwable) {
        }
        if (snapSim1Level >= 0 && snapSim2Level < 0) return 0
        if (snapSim2Level >= 0 && snapSim1Level < 0) return 1
        return 0
    }

    @SuppressLint("MissingPermission")
    private fun bindInternal(context: Context) {
        // 1. 电池电量与充电状态
        val batteryReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                applyBatteryIntent(intent)
                notifyChanged()
            }
        }
        val sticky = registerReceiver(context, batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (sticky != null) applyBatteryIntent(sticky)

        // 1.5 省电模式（同时兼容 AOSP PowerManager 与 MIUI/HyperOS POWER_SAVE_MODE_OPEN）
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm != null) {
            snapPowerSave = readPowerSave(context, pm)
            val powerSaveReceiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    snapPowerSave = readPowerSave(context, pm)
                    notifyChanged()
                }
            }
            val powerSaveFilter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            powerSaveFilter.addAction("miui.intent.action.POWER_SAVE_MODE_CHANGED")
            registerReceiver(context, powerSaveReceiver, powerSaveFilter)
        }

        // 2. Wi-Fi 与移动数据
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        connectivity = cm
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager
        val networkTracker = CapsuleNetworkTracker<Network>()

        val applyNetIcon = Runnable {
            val status = networkTracker.status()
            snapWifiConn = status.wifiConnected
            snapCellActive = status.cellularDataActive
            snapWifiLevel = status.wifiLevel
            notifyChanged()
        }

        val wifiReq = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        addNetworkCallback(cm, wifiReq, object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                networkTracker.onWifiAvailable(network)
                applyNetIcon.run()
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val rssi = caps.signalStrength
                val level = if (rssi != SignalStrength.INVALID && wm != null) {
                    runCatching { wm.calculateSignalLevel(rssi) }
                        .getOrDefault(CapsuleNetworkTracker.DEFAULT_WIFI_LEVEL)
                } else {
                    CapsuleNetworkTracker.DEFAULT_WIFI_LEVEL
                }
                if (networkTracker.onWifiCapabilitiesChanged(network, level)) {
                    applyNetIcon.run()
                }
            }

            override fun onLost(network: Network) {
                if (networkTracker.onWifiLost(network)) applyNetIcon.run()
            }
        })

        val cellReq = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        addNetworkCallback(cm, cellReq, object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                networkTracker.onCellAvailable(network)
                snapDataSlot = resolveGlobalDataSlot()
                applyNetIcon.run()
            }

            override fun onLost(network: Network) {
                if (networkTracker.onCellLost(network)) applyNetIcon.run()
            }
        })

        // 3. VPN 隧道（仅事件驱动；移除原版每 2 秒反射 / 枚举网卡的轮询）
        val mUp = BooleanArray(1)
        val mWifi = BooleanArray(1)
        val mCell = BooleanArray(1)
        val mSlot = intArrayOf(-1)
        val vpnNetStr = arrayOfNulls<String>(1)
        val applyVpnVisual = Runnable {
            if (mUp[0]) {
                snapVpnWifi = mWifi[0] && !mCell[0]
                snapVpnCellSlot = if (mCell[0]) mSlot[0] else -1
            } else {
                snapVpnWifi = false
                snapVpnCellSlot = -1
            }
            notifyChanged()
        }
        runCatching {
            val allReq = NetworkRequest.Builder().clearCapabilities().build()
            addNetworkCallback(cm, allReq, object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return
                    vpnNetStr[0] = network.toString()
                    val w = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    val c = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                    val s = if (c) resolveGlobalDataSlot() else -1
                    mainHandler.post {
                        if (!bound) return@post
                        mUp[0] = true
                        mWifi[0] = w
                        mCell[0] = c
                        mSlot[0] = s
                        applyVpnVisual.run()
                    }
                }

                override fun onLost(network: Network) {
                    if (vpnNetStr[0] == null || vpnNetStr[0] != network.toString()) return
                    mainHandler.post {
                        if (!bound) return@post
                        mUp[0] = false
                        mWifi[0] = false
                        mCell[0] = false
                        mSlot[0] = -1
                        vpnNetStr[0] = null
                        applyVpnVisual.run()
                    }
                }
            })
        }.onFailure { HookHelper.log("CapsuleBar VPN listener failed", it) }

        // 4. SIM 与实时信号 / 制式
        val sm = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        if (sm != null && tm != null) {
            subscriptionManager = sm
            val tracker = SignalTracker(context, sm, tm)
            val listener = object : SubscriptionManager.OnSubscriptionsChangedListener() {
                override fun onSubscriptionsChanged() {
                    tracker.refreshSubscriptions()
                }
            }
            subscriptionsListener = listener
            runCatching { sm.addOnSubscriptionsChangedListener(context.mainExecutor, listener) }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
                addAction("android.intent.action.SIM_STATE_CHANGED")
            }
            val simReceiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    mainHandler.postDelayed({ if (bound) tracker.refreshSubscriptions() }, 300)
                }
            }
            registerReceiver(context, simReceiver, filter)
            tracker.refreshSubscriptions()
        }

        bindStatusIcons(context)
    }

    private fun bindStatusIcons(context: Context) {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager

        fun refreshBluetooth() {
            runCatching {
                val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                val adapter = bm?.adapter ?: BluetoothAdapter.getDefaultAdapter()
                val on = adapter?.isEnabled == true
                var connected = false
                if (on && adapter != null) {
                    val profiles = intArrayOf(
                        BluetoothProfile.A2DP,
                        BluetoothProfile.HEADSET,
                        4, // HID_HOST
                        BluetoothProfile.GATT,
                        21, // HEARING_AID
                        22, // LE_AUDIO
                    )
                    for (profile in profiles) {
                        runCatching {
                            if (adapter.getProfileConnectionState(profile) ==
                                BluetoothProfile.STATE_CONNECTED
                            ) {
                                connected = true
                            }
                        }
                        if (connected) break
                    }
                    if (!connected && bm != null) {
                        for (profile in intArrayOf(BluetoothProfile.GATT, BluetoothProfile.GATT_SERVER)) {
                            runCatching {
                                if (!bm.getConnectedDevices(profile).isNullOrEmpty()) connected = true
                            }
                            if (connected) break
                        }
                    }
                    if (!connected) {
                        runCatching {
                            val method = android.bluetooth.BluetoothDevice::class.java
                                .getMethod("isConnected")
                            val bonded = adapter.bondedDevices
                            if (bonded != null) {
                                for (device in bonded) {
                                    if (runCatching { method.invoke(device) as? Boolean }
                                            .getOrNull() == true
                                    ) {
                                        connected = true
                                        break
                                    }
                                }
                            }
                        }
                    }
                }
                if (snapBtOn != on || snapBtConnected != connected) {
                    snapBtOn = on
                    snapBtConnected = connected
                    notifyChanged()
                }
            }.onFailure { HookHelper.log("CapsuleBar bluetooth snapshot failed", it) }
        }

        fun refreshNfc() {
            val enabled = runCatching {
                android.nfc.NfcAdapter.getDefaultAdapter(context)?.isEnabled == true
            }.getOrDefault(false)
            if (snapNfcOn != enabled) {
                snapNfcOn = enabled
                notifyChanged()
            }
        }

        fun refreshRinger() {
            val mode = runCatching {
                (context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.ringerMode
            }.getOrNull() ?: AudioManager.RINGER_MODE_NORMAL
            if (snapRingerMode != mode) {
                snapRingerMode = mode
                notifyChanged()
            }
        }

        fun refreshExtraStatus() {
            var changed = false
            val alarm = runCatching {
                (context.getSystemService(Context.ALARM_SERVICE) as? android.app.AlarmManager)
                    ?.nextAlarmClock != null
            }.getOrDefault(false)
            if (alarm != snapAlarmOn) { snapAlarmOn = alarm; changed = true }

            val location = runCatching {
                (context.getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager)
                    ?.isLocationEnabled == true
            }.getOrDefault(false)
            if (location != snapLocationOn) { snapLocationOn = location; changed = true }

            val dnd = runCatching {
                val filter = (context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager)
                    ?.currentInterruptionFilter
                    ?: android.app.NotificationManager.INTERRUPTION_FILTER_ALL
                filter != android.app.NotificationManager.INTERRUPTION_FILTER_ALL &&
                    filter != android.app.NotificationManager.INTERRUPTION_FILTER_UNKNOWN
            }.getOrDefault(false)
            if (dnd != snapDndOn) { snapDndOn = dnd; changed = true }

            val airplane = runCatching {
                Settings.Global.getInt(
                    context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0
                ) != 0
            }.getOrDefault(false)
            if (airplane != snapAirplaneOn) { snapAirplaneOn = airplane; changed = true }

            val hotspot = runCatching {
                if (wm == null) return@runCatching false
                val enabled = runCatching {
                    wm.javaClass.getMethod("isWifiApEnabled").invoke(wm) as? Boolean
                }.getOrNull()
                if (enabled != null) enabled
                else (wm.javaClass.getMethod("getWifiApState").invoke(wm) as? Int) == 13
            }.getOrDefault(false)
            if (hotspot != snapHotspotOn) { snapHotspotOn = hotspot; changed = true }
            if (changed) notifyChanged()
        }

        refreshBluetooth()
        refreshNfc()
        refreshRinger()
        refreshExtraStatus()

        runCatching {
            val btFilter = IntentFilter().apply {
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED)
                addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED)
            }
            registerExportedReceiver(context, object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) = refreshBluetooth()
            }, btFilter)
        }
        runCatching {
            val nfcFilter = IntentFilter(android.nfc.NfcAdapter.ACTION_ADAPTER_STATE_CHANGED)
            registerExportedReceiver(context, object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) = refreshNfc()
            }, nfcFilter)
        }
        runCatching {
            val ringerFilter = IntentFilter(AudioManager.RINGER_MODE_CHANGED_ACTION)
            registerExportedReceiver(context, object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) = refreshRinger()
            }, ringerFilter)
        }
        runCatching {
            val extraFilter = IntentFilter().apply {
                addAction(android.app.AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED)
                addAction(android.location.LocationManager.PROVIDERS_CHANGED_ACTION)
                addAction(android.location.LocationManager.MODE_CHANGED_ACTION)
                addAction(android.app.NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
                addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
                addAction("android.net.wifi.WIFI_AP_STATE_CHANGED")
            }
            registerExportedReceiver(context, object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) = refreshExtraStatus()
            }, extraFilter)
        }

        // 实时网速与功耗采样：仅在胶囊绑定期间启用，解绑时移除。
        val prevRx = longArrayOf(TrafficStats.getTotalRxBytes())
        val prevTx = longArrayOf(TrafficStats.getTotalTxBytes())
        val prevTimeMs = longArrayOf(android.os.SystemClock.elapsedRealtime())
        val poll = object : Runnable {
            override fun run() {
                if (!bound) return
                val nowMs = android.os.SystemClock.elapsedRealtime()
                val dtMs = maxOf(1L, nowMs - prevTimeMs[0])
                val curRx = TrafficStats.getTotalRxBytes()
                val curTx = TrafficStats.getTotalTxBytes()
                var changed = false
                if (curRx >= 0L && prevRx[0] >= 0L && curRx >= prevRx[0]) {
                    val rxBps = ((curRx - prevRx[0]) * 1000L) / dtMs
                    if (rxBps != snapRxBps) { snapRxBps = rxBps; changed = true }
                }
                if (curTx >= 0L && prevTx[0] >= 0L && curTx >= prevTx[0]) {
                    val txBps = ((curTx - prevTx[0]) * 1000L) / dtMs
                    if (txBps != snapTxBps) { snapTxBps = txBps; changed = true }
                }
                prevRx[0] = curRx
                prevTx[0] = curTx
                prevTimeMs[0] = nowMs

                val liveW = readLivePowerWatts()
                if (kotlin.math.abs(liveW - snapPowerWatts) > 0.05f ||
                    (liveW == 0f && snapPowerWatts != 0f)
                ) {
                    snapPowerWatts = liveW
                    changed = true
                }
                if (changed) notifyChanged()
                mainHandler.postDelayed(this, 1500L)
            }
        }
        telemetryRunnable = poll
        mainHandler.postDelayed(poll, 1500L)
    }

    private fun applyBatteryIntent(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (level >= 0 && scale > 0) snapBattery = (level * 100) / scale
        snapCharging = resolveIsCharging(intent)
        lastVoltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, lastVoltageMv)
        val rawTemp = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
        if (rawTemp > 0) snapBatteryTempC = rawTemp / 10f
        snapPowerWatts = readBatteryPowerWatts(intent)
    }

    private fun resolveIsCharging(intent: Intent?): Boolean {
        if (intent == null) return false
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        return status == BatteryManager.BATTERY_STATUS_CHARGING && plugged != 0
    }

    private fun readSysfsLong(path: String): Long {
        var reader: java.io.BufferedReader? = null
        try {
            reader = java.io.BufferedReader(java.io.FileReader(path))
            return reader.readLine()?.trim()?.toLongOrNull() ?: Long.MIN_VALUE
        } catch (_: Throwable) {
            return Long.MIN_VALUE
        } finally {
            runCatching { reader?.close() }
        }
    }

    private fun normalizeVoltageMv(rawV: Long): Int {
        if (rawV <= 0L || rawV == Long.MIN_VALUE) return 0
        return when {
            rawV > 100000L -> (rawV / 1000L).toInt()
            rawV < 100L -> (rawV * 1000L).toInt()
            else -> rawV.toInt()
        }
    }

    private fun normalizeCurrentMa(rawCurrent: Long, charging: Boolean, voltageMv: Int): Float {
        if (rawCurrent == Long.MIN_VALUE || rawCurrent == Int.MIN_VALUE.toLong() || rawCurrent == 0L) {
            return 0f
        }
        val absCurrent = kotlin.math.abs(rawCurrent).toFloat()
        if (currentIsMicroAmps == true) return absCurrent / 1000f
        if (kotlin.math.abs(rawCurrent) > 50000L) {
            currentIsMicroAmps = true
            return absCurrent / 1000f
        }
        if (!charging) {
            var estWattsAsMa = if (voltageMv > 0) (absCurrent * voltageMv) / 1_000_000f else 0f
            if (dualCellBattery) estWattsAsMa *= 2f
            if (estWattsAsMa > 20f || absCurrent > 5000f) {
                currentIsMicroAmps = true
                return absCurrent / 1000f
            }
        }
        return absCurrent
    }

    private fun readCurrentMaWithFallback(charging: Boolean, voltageMv: Int): Float {
        val ctx = appContext
        var sawValidZero = false
        if (ctx != null) {
            runCatching {
                val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
                if (bm != null) {
                    val now = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
                    if (now != Int.MIN_VALUE) {
                        if (now != 0) {
                            currentNowSupported = true
                            lastRawCurrent = now.toLong()
                            return normalizeCurrentMa(now.toLong(), charging, voltageMv)
                        }
                        sawValidZero = true
                        if (currentNowSupported) {
                            lastRawCurrent = 0L
                            return 0f
                        }
                    }
                    val avg = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
                    if (avg != Int.MIN_VALUE) {
                        if (avg != 0) {
                            lastRawCurrent = avg.toLong()
                            return normalizeCurrentMa(avg.toLong(), charging, voltageMv)
                        }
                        sawValidZero = true
                    }
                }
            }
        }
        for (path in arrayOf(
            "/sys/class/power_supply/battery/current_now",
            "/sys/class/power_supply/bms/current_now",
            "/sys/class/power_supply/battery/current_avg",
        )) {
            val raw = readSysfsLong(path)
            if (raw != Long.MIN_VALUE) {
                if (raw != 0L) {
                    lastRawCurrent = raw
                    return normalizeCurrentMa(raw, charging, voltageMv)
                }
                sawValidZero = true
            }
        }
        if (sawValidZero) {
            lastRawCurrent = 0L
            return 0f
        }
        return -1f
    }

    private fun resolveVoltageMvWithFallback(intentVoltage: Int): Int {
        val mv = normalizeVoltageMv(intentVoltage.toLong())
        if (mv in 2500..20000) return mv
        for (path in arrayOf(
            "/sys/class/power_supply/battery/voltage_now",
            "/sys/class/power_supply/bms/voltage_now",
        )) {
            val fb = normalizeVoltageMv(readSysfsLong(path))
            if (fb in 2500..20000) return fb
        }
        return 0
    }

    private fun readBatteryPowerWatts(intent: Intent?): Float {
        val voltageMv = resolveVoltageMvWithFallback(
            intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: lastVoltageMv
        )
        if (voltageMv <= 0) return snapPowerWatts
        val charging = if (intent != null) resolveIsCharging(intent) else snapCharging
        val currentMa = readCurrentMaWithFallback(charging, voltageMv)
        if (currentMa < 0f) return snapPowerWatts
        if (currentMa == 0f) return 0f
        var watts = (currentMa * voltageMv) / 1_000_000f
        if (dualCellBattery) watts *= 2f
        if (watts >= 360f) return snapPowerWatts
        return if (watts > 0.05f) watts else 0f
    }

    private fun readLivePowerWatts(): Float = readBatteryPowerWatts(null)

    @SuppressLint("MissingPermission")
    private inner class SignalTracker(
        private val context: Context,
        private val sm: SubscriptionManager,
        private val tm: TelephonyManager,
    ) {
        @SuppressLint("MissingPermission")
        fun refreshSubscriptions() {
            if (!bound) return
            synchronized(lock) {
                telephonyBindings.forEach { binding ->
                    runCatching { binding.tm.unregisterTelephonyCallback(binding.callback) }
                }
                telephonyBindings.clear()
            }

            val airplaneOn = Settings.Global.getInt(
                context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0
            ) != 0

            val subs: List<SubscriptionInfo>? = try {
                sm.activeSubscriptionInfoList
            } catch (t: Throwable) {
                HookHelper.log("CapsuleBar query SIM list failed", t)
                null
            }

            if (subs.isNullOrEmpty()) {
                snapSim1Level = -1
                snapSim2Level = -1
                snapSim1Is5G = false
                snapSim2Is5G = false
                snapSim1Roam = false
                snapSim2Roam = false
                notifyChanged()
                return
            }

            var hasSlot0 = false
            var hasSlot1 = false
            for (si in subs) {
                val slot = si.simSlotIndex
                if (slot == 0) hasSlot0 = true else if (slot == 1) hasSlot1 = true
            }
            snapSim1Level = if (hasSlot0) 0 else -1
            snapSim2Level = if (hasSlot1) 0 else -1
            if (!hasSlot0) { snapSim1Is5G = false; snapSim1Roam = false }
            if (!hasSlot1) { snapSim2Is5G = false; snapSim2Roam = false }
            notifyChanged()

            for (si in subs) {
                val realSlot = si.simSlotIndex
                if (realSlot < 0 || realSlot > 1) continue
                val subId = si.subscriptionId
                val subTm = runCatching { tm.createForSubscriptionId(subId) }.getOrNull() ?: continue
                val cb = SignalCallback(realSlot, airplaneOn)
                try {
                    cb.updateImmediate(subTm.serviceState, subTm.signalStrength)
                } catch (_: Throwable) {
                }
                try {
                    subTm.registerTelephonyCallback(context.mainExecutor, cb)
                    synchronized(lock) { telephonyBindings += TelephonyBinding(subTm, cb) }
                } catch (_: Throwable) {
                }
            }
        }
    }

    private inner class SignalCallback(
        private val slotIdx: Int,
        airplaneOn: Boolean,
    ) : TelephonyCallback(),
        TelephonyCallback.SignalStrengthsListener,
        TelephonyCallback.ServiceStateListener,
        TelephonyCallback.DisplayInfoListener {
        private var inService = !airplaneOn
        private var lastLevel = 0
        private var is5G = false
        private var roaming = false
        private var netGen = "4G"

        fun updateImmediate(ss: ServiceState?, sig: SignalStrength?) {
            if (ss != null) {
                inService = isServiceAvailable(ss)
                runCatching { roaming = ss.roaming }
            }
            if (sig != null) lastLevel = extractSignalLevel(sig)
            dispatchLevel()
            dispatchMeta()
        }

        override fun onServiceStateChanged(serviceState: ServiceState) {
            inService = isServiceAvailable(serviceState)
            runCatching { roaming = serviceState.roaming }
            dispatchLevel()
            dispatchMeta()
        }

        override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
            lastLevel = extractSignalLevel(signalStrength)
            dispatchLevel()
        }

        override fun onDisplayInfoChanged(info: TelephonyDisplayInfo) {
            try {
                val nt = info.networkType
                val ov = info.overrideNetworkType
                val nr = CapsuleBarMath.isNrDisplay(nt, ov)
                val gen = CapsuleBarMath.resolveNetGen(nt, ov, nr)
                val r = info.isRoaming
                if (nr != is5G || r != roaming || gen != netGen) {
                    is5G = nr
                    roaming = r
                    netGen = gen
                    dispatchMeta()
                }
            } catch (t: Throwable) {
                HookHelper.log("CapsuleBar onDisplayInfoChanged failed", t)
            }
        }

        private fun dispatchMeta() {
            if (slotIdx == 0) {
                snapSim1Is5G = is5G
                snapSim1Roam = roaming
                snapSim1NetGen = netGen
            } else {
                snapSim2Is5G = is5G
                snapSim2Roam = roaming
                snapSim2NetGen = netGen
            }
            snapDataSlot = resolveGlobalDataSlot()
            notifyChanged()
        }

        private fun dispatchLevel() {
            val effective = if (inService) lastLevel else 0
            if (slotIdx == 0) {
                snapSim1Level = effective
            } else if (snapSim2Level >= 0) {
                snapSim2Level = effective
            }
            notifyChanged()
        }
    }

    companion object {
        /**
         * MIUI/HyperOS 的 0..4 格系统信号等级。该方法在框架中标记为隐藏 API，
         * 取不到时返回 null 由旧算法兜底。
         */
        private val miuiLevelMethod: Method? by lazy {
            runCatching {
                SignalStrength::class.java.getDeclaredMethod("getMiuiLevel").apply { isAccessible = true }
            }.getOrNull()
        }

        fun extractSignalLevel(sig: SignalStrength?): Int {
            if (sig == null) return 0
            return try {
                val best = sig.level
                val cells = sig.cellSignalStrengths.orEmpty()
                val levels = IntArray(cells.size) { cells[it]?.level ?: 0 }
                val dbms = IntArray(cells.size) { cells[it]?.dbm ?: 0 }
                val miuiLevel = runCatching { miuiLevelMethod?.invoke(sig) as? Int }.getOrNull()
                CapsuleBarMath.extractSignalLevel(best, levels, dbms, miuiLevel)
            } catch (_: Throwable) {
                0
            }
        }

        /** 兼容纯数据卡 / 5G SA：语音域 OUT_OF_SERVICE 但数据域 IN_SERVICE 时仍判为在服务区。 */
        fun isServiceAvailable(ss: ServiceState?): Boolean {
            if (ss == null) return false
            if (ss.state == ServiceState.STATE_IN_SERVICE) return true
            return try {
                val m: Method = ServiceState::class.java.getMethod("getDataRegState")
                val r = m.invoke(ss)
                r is Int && r == ServiceState.STATE_IN_SERVICE
            } catch (_: Throwable) {
                false
            }
        }
    }
}
