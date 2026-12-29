/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 126828eb62ae2d790998d7edfafb99d06b9943c6.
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
        mainHandler.removeCallbacksAndMessages(null)
        notifyPosted = false
    }

    private fun registerReceiver(ctx: Context, receiver: BroadcastReceiver, filter: IntentFilter): Intent? =
        runCatching { ctx.registerReceiver(receiver, filter) }
            .onSuccess { receivers += receiver }
            .getOrNull()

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

        // 1.5 省电模式
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm != null) {
            snapPowerSave = pm.isPowerSaveMode
            val powerSaveReceiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    snapPowerSave = pm.isPowerSaveMode
                    notifyChanged()
                }
            }
            registerReceiver(context, powerSaveReceiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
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
    }

    private fun applyBatteryIntent(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        if (level >= 0 && scale > 0) snapBattery = (level * 100) / scale
        snapCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    }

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
