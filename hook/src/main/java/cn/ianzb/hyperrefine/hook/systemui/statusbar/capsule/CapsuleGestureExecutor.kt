/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 7b8a0b8f779f585f10773902127f5c60f2e1ed93.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: fixed toggle actions try the live Control Center tile's official click path before
 * falling back to direct system APIs; dropped the InputManager KEYCODE_SYSRQ fallback for screenshot (no input
 * injection); QS tile toggling goes through CapsuleTileBridge with package-restricted picker IPC only for listing tiles;
 * official tile feedback waits for an observed state change instead of predicting the target state.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.UserHandle
import android.os.SystemClock
import android.provider.Settings
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.view.KeyEvent
import android.widget.Toast
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

/** 状态栏胶囊点击 / 长按手势对应的系统动作执行器。 */
object CapsuleGestureExecutor {

    private const val TAG = "CapsuleBar"
    private const val TORCH_STATE_TIMEOUT_MS = 800L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val feedbackGate = CapsuleFeedbackGate()
    private val torchState = CapsuleTorchState()

    private class PendingTorch(
        val context: Context,
        val cameraId: String,
        var token: Long,
        var showToast: Boolean,
    ) {
        var timeout: Runnable? = null
    }

    private var pendingTorch: PendingTorch? = null

    fun execute(context: Context?, action: String?, tileSpec: String?, showToast: Boolean) {
        if (context == null || action == null || action == CapsuleBarKeys.ACTION_NONE) return
        val token = feedbackGate.nextToken()
        var msg: String? = null
        var fallback: CapsuleFallbackAction? = null
        try {
            if (action == CapsuleBarKeys.ACTION_FLASHLIGHT) ensureTorchCallback(context)
            val invocation = if (CapsuleTileContract.officialTileSpec(action) != null) {
                runCatching { CapsuleTileBridge.invokeOfficialAction(action) }
                    .onFailure { HookHelper.log("$TAG official tile route failed action=$action", it) }
                    .getOrNull()
            } else {
                null
            }
            val officialLabel = officialActionLabel(action)
            when {
                invocation != null && invocation.invoked && officialLabel != null -> {
                    if (showToast) {
                        scheduleOutcomeToast(
                            context = context,
                            label = officialLabel,
                            beforeActive = invocation.beforeActive,
                            readActive = { CapsuleTileState.readActive(invocation.tileRef?.get()) },
                            token = token,
                        )
                    }
                }
                invocation != null && invocation.invoked -> msg = "操作已完成"
                else -> when (action) {
                    CapsuleBarKeys.ACTION_MOBILE_DATA -> fallback = toggleMobileData(context)
                    CapsuleBarKeys.ACTION_POWER_SAVE -> fallback = togglePowerSave(context)
                    CapsuleBarKeys.ACTION_WIFI -> fallback = toggleWifi(context)
                    CapsuleBarKeys.ACTION_BLUETOOTH -> fallback = toggleBluetooth(context)
                    CapsuleBarKeys.ACTION_LOCATION -> fallback = toggleLocation(context)
                    CapsuleBarKeys.ACTION_FLASHLIGHT -> fallback = toggleFlashlight(context, token, showToast)
                    CapsuleBarKeys.ACTION_AUTO_ROTATE -> fallback = toggleAutoRotate(context)
                    CapsuleBarKeys.ACTION_DND -> fallback = toggleDnd(context)
                    CapsuleBarKeys.ACTION_RINGER_MODE -> msg = cycleRingerMode(context)
                    CapsuleBarKeys.ACTION_AIRPLANE -> fallback = toggleAirplaneMode(context)
                    CapsuleBarKeys.ACTION_LOCK_SCREEN -> msg = lockScreen(context)
                    CapsuleBarKeys.ACTION_SCREENSHOT -> msg = takeScreenshot(context)
                    CapsuleBarKeys.ACTION_MEDIA_PLAY_PAUSE -> msg = toggleMediaPlayPause(context)
                    CapsuleBarKeys.ACTION_EXPAND_NOTIF -> {
                        expandStatusBar(context, false)
                        msg = null
                    }
                    CapsuleBarKeys.ACTION_EXPAND_QS -> {
                        expandStatusBar(context, true)
                        msg = null
                    }
                    CapsuleBarKeys.ACTION_QS_TILE -> msg = CapsuleTileBridge.toggleQsTile(context, tileSpec)
                    else -> Unit
                }
            }
        } catch (t: Throwable) {
            HookHelper.log("$TAG gesture failed action=$action", t)
            msg = "手势执行失败"
            fallback = null
        }
        if (!showToast) return
        if (fallback != null) {
            deliverFallback(context, fallback, token)
        } else if (!msg.isNullOrEmpty()) {
            postToast(context, msg, token)
        }
    }

    private fun deliverFallback(context: Context, result: CapsuleFallbackAction, token: Long) {
        when (result) {
            is CapsuleFallbackAction.Message -> postToast(context, result.text, token)
            is CapsuleFallbackAction.Confirm -> scheduleOutcomeToast(
                context = context,
                label = result.label,
                beforeActive = result.beforeActive,
                readActive = result.readActive,
                token = token,
            )
            CapsuleFallbackAction.Deferred -> Unit
        }
    }

    private fun postToast(context: Context, text: String, token: Long? = null) {
        val appContext = context.applicationContext ?: context
        mainHandler.post {
            if (token != null && !feedbackGate.isActive(token)) return@post
            try {
                Toast.makeText(appContext, text, Toast.LENGTH_SHORT).show()
            } catch (_: Throwable) {
            }
        }
    }

    private fun officialActionLabel(action: String?): String? = when (action) {
        CapsuleBarKeys.ACTION_MOBILE_DATA -> "移动数据"
        CapsuleBarKeys.ACTION_POWER_SAVE -> "省电模式"
        CapsuleBarKeys.ACTION_WIFI -> "Wi-Fi"
        CapsuleBarKeys.ACTION_BLUETOOTH -> "蓝牙"
        CapsuleBarKeys.ACTION_FLASHLIGHT -> "手电筒"
        CapsuleBarKeys.ACTION_AUTO_ROTATE -> "自动旋转"
        CapsuleBarKeys.ACTION_DND -> "勿扰模式"
        CapsuleBarKeys.ACTION_AIRPLANE -> "飞行模式"
        else -> null
    }

    /**
     * 官方磁贴点击与直接系统 API 回退都只是触发异步处理，不能把调用成功当成切换成功。
     * 触发前状态未知时只给中性反馈；已知时才轮询真实状态，连续两次观察到偏离触发前状态才按实际状态提示；
     * 轮询有独立于候选状态的硬截止时间，超时、不可读或异常振荡均以中性文案收尾。
     */
    private fun scheduleOutcomeToast(
        context: Context,
        label: String,
        beforeActive: Boolean?,
        readActive: () -> Boolean?,
        token: Long,
    ) {
        val appContext = context.applicationContext ?: context
        val confirmation = CapsuleOutcomeConfirmation(
            label = label,
            beforeActive = beforeActive,
            startedAtMs = SystemClock.uptimeMillis(),
        )
        val poll = object : Runnable {
            override fun run() {
                if (!feedbackGate.isActive(token)) return
                when (val decision = confirmation.poll(SystemClock.uptimeMillis(), readActive)) {
                    is CapsuleOutcomeConfirmation.Decision.Toast -> postToast(appContext, decision.text, token)
                    is CapsuleOutcomeConfirmation.Decision.Wait -> mainHandler.postDelayed(this, decision.delayMs)
                }
            }
        }
        mainHandler.postDelayed(poll, CapsuleActionFeedback.DEFAULT_POLL_INTERVAL_MS)
    }

    @SuppressLint("MissingPermission")
    private fun defaultDataTelephony(context: Context): TelephonyManager? {
        var tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            ?: return null
        try {
            val getDef = SubscriptionManager::class.java.getMethod("getDefaultDataSubscriptionId")
            val subId = getDef.invoke(null) as Int
            if (subId > 0) {
                tm = tm.createForSubscriptionId(subId)
            }
        } catch (_: Throwable) {
        }
        return tm
    }

    @SuppressLint("MissingPermission")
    private fun mobileDataEnabled(context: Context, tm: TelephonyManager): Boolean? {
        try {
            val value = TelephonyManager::class.java.getMethod("isDataEnabled").invoke(tm)
            if (value is Boolean) return value
        } catch (_: Throwable) {
        }
        return try {
            Settings.Global.getInt(context.contentResolver, "mobile_data", 0) != 0
        } catch (_: Throwable) {
            null
        }
    }

    @SuppressLint("MissingPermission")
    private fun toggleMobileData(context: Context): CapsuleFallbackAction {
        val tm = defaultDataTelephony(context) ?: return CapsuleFallbackAction.Message("无法访问移动网络服务")
        val before = mobileDataEnabled(context, tm)
            ?: return CapsuleFallbackAction.Message("切换移动数据失败")
        val target = !before
        return CapsuleFallbackPolicy.afterWrite(
            label = "移动数据",
            beforeActive = before,
            write = {
                var ok = false
                try {
                    val m = TelephonyManager::class.java.getMethod(
                        "setDataEnabledForReason", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType
                    )
                    val r = m.invoke(tm, 0, target)
                    ok = r !is Boolean || r
                } catch (_: Throwable) {
                }
                if (!ok) {
                    val m = TelephonyManager::class.java.getMethod("setDataEnabled", Boolean::class.javaPrimitiveType)
                    val r = m.invoke(tm, target)
                    ok = r !is Boolean || r
                }
                ok
            },
            readActive = { mobileDataEnabled(context, tm) },
            onError = { HookHelper.log("$TAG mobile_data failed", it) },
        )
    }

    private fun togglePowerSave(context: Context): CapsuleFallbackAction {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return CapsuleFallbackAction.Message("无法访问电源服务")
        val before = try {
            pm.isPowerSaveMode
        } catch (t: Throwable) {
            HookHelper.log("$TAG power_save read failed", t)
            return CapsuleFallbackAction.Message("切换省电模式失败")
        }
        val target = !before
        return CapsuleFallbackPolicy.afterWrite(
            label = "省电模式",
            beforeActive = before,
            write = {
                var ok = false
                try {
                    val m = PowerManager::class.java.getMethod(
                        "setPowerSaveModeEnabled", Boolean::class.javaPrimitiveType
                    )
                    val r = m.invoke(pm, target)
                    ok = if (r is Boolean) r else true
                } catch (t: Throwable) {
                    HookHelper.log("$TAG power_save reflect failed", t)
                }
                if (!ok) {
                    ok = Settings.Global.putInt(context.contentResolver, "low_power", if (target) 1 else 0)
                }
                ok
            },
            readActive = {
                try {
                    pm.isPowerSaveMode
                } catch (_: Throwable) {
                    null
                }
            },
            onError = { HookHelper.log("$TAG power_save failed", it) },
        )
    }

    private fun readLocationEnabled(context: Context, lm: LocationManager?): Boolean? {
        if (lm != null) {
            try {
                return lm.isLocationEnabled
            } catch (_: Throwable) {
            }
        }
        return try {
            Settings.Secure.getInt(context.contentResolver, Settings.Secure.LOCATION_MODE, 0) != 0
        } catch (t: Throwable) {
            HookHelper.log("$TAG location read failed", t)
            null
        }
    }

    @SuppressLint("MissingPermission")
    private fun toggleLocation(context: Context): CapsuleFallbackAction {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val before = readLocationEnabled(context, lm)
            ?: return CapsuleFallbackAction.Message("切换定位失败")
        val target = !before
        return CapsuleFallbackPolicy.afterWrite(
            label = "定位",
            beforeActive = before,
            write = {
                var ok = false
                if (lm != null) {
                    try {
                        val m = LocationManager::class.java.getMethod(
                            "setLocationEnabledForUser",
                            Boolean::class.javaPrimitiveType,
                            UserHandle::class.java,
                        )
                        m.invoke(lm, target, Process.myUserHandle())
                        ok = true
                    } catch (t: Throwable) {
                        HookHelper.log("$TAG location setLocationEnabledForUser failed", t)
                    }
                }
                if (!ok) {
                    val mode = if (target) Settings.Secure.LOCATION_MODE_HIGH_ACCURACY
                    else Settings.Secure.LOCATION_MODE_OFF
                    ok = try {
                        Settings.Secure.putInt(context.contentResolver, Settings.Secure.LOCATION_MODE, mode)
                    } catch (t: Throwable) {
                        HookHelper.log("$TAG location fallback failed", t)
                        false
                    }
                }
                ok
            },
            readActive = { readLocationEnabled(context, lm) },
            onError = { HookHelper.log("$TAG location failed", it) },
        )
    }

    /**
     * 媒体播放 / 暂停：仅使用 AudioManager 派发媒体按键，不依赖 InputManager 输入注入。
     * 派发成功时不额外弹 Toast，避免每次切换都打扰；失败返回中性失败提示。
     */
    private fun toggleMediaPlayPause(context: Context): String? {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return "无法访问音频服务"
        return try {
            val now = SystemClock.uptimeMillis()
            val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0)
            val up = KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0)
            am.dispatchMediaKeyEvent(down)
            am.dispatchMediaKeyEvent(up)
            null
        } catch (t: Throwable) {
            HookHelper.log("$TAG media_play_pause failed", t)
            "媒体控制触发失败"
        }
    }

    private fun wifiManager(context: Context): WifiManager? =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    @Suppress("DEPRECATION")
    private fun toggleWifi(context: Context): CapsuleFallbackAction {
        val wm = wifiManager(context) ?: return CapsuleFallbackAction.Message("无法访问 Wi-Fi 服务")
        val before = try {
            wm.isWifiEnabled
        } catch (t: Throwable) {
            HookHelper.log("$TAG wifi read failed", t)
            return CapsuleFallbackAction.Message(CapsuleFallbackPolicy.failureMessage("Wi-Fi"))
        }
        val target = !before
        return CapsuleFallbackPolicy.afterWrite(
            label = "Wi-Fi",
            beforeActive = before,
            write = { wm.setWifiEnabled(target) },
            readActive = {
                try {
                    (wifiManager(context) ?: wm).isWifiEnabled
                } catch (_: Throwable) {
                    null
                }
            },
            onError = { HookHelper.log("$TAG wifi failed", it) },
        )
    }

    @Suppress("DEPRECATION")
    private fun bluetoothAdapter(context: Context): BluetoothAdapter? {
        val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return bm?.adapter ?: BluetoothAdapter.getDefaultAdapter()
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun toggleBluetooth(context: Context): CapsuleFallbackAction {
        val adapter = bluetoothAdapter(context) ?: return CapsuleFallbackAction.Message("设备不支持蓝牙")
        val before = try {
            adapter.isEnabled
        } catch (t: Throwable) {
            HookHelper.log("$TAG bluetooth read failed", t)
            return CapsuleFallbackAction.Message("切换蓝牙失败")
        }
        val target = !before
        return CapsuleFallbackPolicy.afterWrite(
            label = "蓝牙",
            beforeActive = before,
            write = { if (target) adapter.enable() else adapter.disable() },
            readActive = {
                try {
                    (bluetoothAdapter(context) ?: adapter).isEnabled
                } catch (_: Throwable) {
                    null
                }
            },
            onError = { HookHelper.log("$TAG bluetooth failed", it) },
        )
    }

    private fun findTorchCameraId(cm: CameraManager): String? {
        var found: String? = null
        for (id in cm.cameraIdList) {
            val cc = cm.getCameraCharacteristics(id)
            val hasFlash = cc.get(CameraCharacteristics.FLASH_INFO_AVAILABLE)
            val facing = cc.get(CameraCharacteristics.LENS_FACING)
            if (hasFlash == true) {
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) return id
                if (found == null) found = id
            }
        }
        return found
    }

    private fun ensureTorchCallback(context: Context, cameraId: String? = null): Boolean {
        if (cameraId != null) torchState.selectCamera(cameraId)
        if (torchState.callbackRegistered) return true
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return false
        if (torchState.targetCameraId == null) {
            val resolved = runCatching { findTorchCameraId(cm) }.getOrNull()
            if (resolved != null) torchState.selectCamera(resolved)
        }
        if (torchState.targetCameraId == null) return false
        val ok = torchState.registerCallback {
            cm.registerTorchCallback(object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                    handleTorchModeChanged(cameraId, enabled)
                }

                override fun onTorchModeUnavailable(cameraId: String) {
                    handleTorchModeUnavailable(cameraId)
                }
            }, mainHandler)
        }
        if (!ok) HookHelper.log("$TAG torch callback register failed")
        return ok
    }

    private fun handleTorchModeChanged(cameraId: String, enabled: Boolean) {
        val toggle = torchState.onTorchModeChanged(cameraId, enabled) ?: return
        val pending = clearPendingTorch(cameraId) ?: return
        val cm = pending.context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
        val result = if (cm != null) {
            writeTorch(cm, toggle)
        } else {
            CapsuleFallbackAction.Message("无法访问相机服务")
        }
        if (pending.showToast) deliverFallback(pending.context, result, pending.token)
    }

    private fun handleTorchModeUnavailable(cameraId: String) {
        if (!torchState.onTorchModeUnavailable(cameraId)) return
        val pending = clearPendingTorch(cameraId) ?: return
        if (pending.showToast) {
            postToast(pending.context, CapsuleFallbackPolicy.failureMessage("手电筒"), pending.token)
        }
    }

    private fun clearPendingTorch(cameraId: String? = null): PendingTorch? {
        val pending = pendingTorch ?: return null
        if (cameraId != null && pending.cameraId != cameraId) return null
        pendingTorch = null
        pending.timeout?.let { mainHandler.removeCallbacks(it) }
        return pending
    }

    private fun awaitTorchState(context: Context, cameraId: String, token: Long, showToast: Boolean) {
        val appContext = context.applicationContext ?: context
        val existing = pendingTorch
        if (existing != null && existing.cameraId == cameraId) {
            existing.token = token
            existing.showToast = showToast
            return
        }
        clearPendingTorch()
        val pending = PendingTorch(appContext, cameraId, token, showToast)
        val timeout = Runnable {
            if (pendingTorch !== pending) return@Runnable
            pendingTorch = null
            if (torchState.cancelPending(cameraId) && pending.showToast) {
                postToast(pending.context, CapsuleFallbackPolicy.failureMessage("手电筒"), pending.token)
            }
        }
        pending.timeout = timeout
        pendingTorch = pending
        mainHandler.postDelayed(timeout, TORCH_STATE_TIMEOUT_MS)
    }

    private fun writeTorch(cm: CameraManager, toggle: CapsuleTorchToggle): CapsuleFallbackAction =
        CapsuleFallbackPolicy.afterWrite(
            label = "手电筒",
            beforeActive = toggle.beforeActive,
            write = {
                cm.setTorchMode(toggle.cameraId, toggle.targetActive)
                true
            },
            readActive = { torchState.currentState() },
            onError = { HookHelper.log("$TAG flashlight failed", it) },
        )

    private fun toggleFlashlight(context: Context, token: Long, showToast: Boolean): CapsuleFallbackAction {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return CapsuleFallbackAction.Message("无法访问相机服务")
        val backCamId = try {
            findTorchCameraId(cm)
        } catch (t: Throwable) {
            HookHelper.log("$TAG flashlight failed", t)
            return CapsuleFallbackAction.Message("切换手电筒失败")
        } ?: return CapsuleFallbackAction.Message("未找到闪光灯")
        if (torchState.selectCamera(backCamId)) clearPendingTorch()
        if (!ensureTorchCallback(context, backCamId)) {
            return CapsuleFallbackAction.Message(CapsuleFallbackPolicy.failureMessage("手电筒"))
        }
        return when (val request = torchState.requestToggle(backCamId)) {
            is CapsuleTorchRequest.Toggle -> writeTorch(cm, request.toggle)
            CapsuleTorchRequest.AwaitState -> {
                awaitTorchState(context, backCamId, token, showToast)
                CapsuleFallbackAction.Deferred
            }
            CapsuleTorchRequest.Unavailable -> CapsuleFallbackAction.Message(
                CapsuleFallbackPolicy.failureMessage("手电筒")
            )
        }
    }

    private fun toggleAutoRotate(context: Context): CapsuleFallbackAction {
        val before = try {
            Settings.System.getInt(
                context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0
            ) != 0
        } catch (t: Throwable) {
            HookHelper.log("$TAG auto_rotate failed", t)
            return CapsuleFallbackAction.Message("切换自动旋转失败")
        }
        val target = !before
        return CapsuleFallbackPolicy.afterWrite(
            label = "自动旋转",
            beforeActive = before,
            write = {
                Settings.System.putInt(
                    context.contentResolver,
                    Settings.System.ACCELEROMETER_ROTATION,
                    if (target) 1 else 0,
                )
            },
            readActive = {
                try {
                    Settings.System.getInt(
                        context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0
                    ) != 0
                } catch (_: Throwable) {
                    null
                }
            },
            onError = { HookHelper.log("$TAG auto_rotate failed", it) },
        )
    }

    private fun dndActive(filter: Int): Boolean? = CapsuleDndPolicy.isActive(filter)

    private fun toggleDnd(context: Context): CapsuleFallbackAction {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return CapsuleFallbackAction.Message("无法访问通知服务")
        val filter = try {
            nm.currentInterruptionFilter
        } catch (t: Throwable) {
            HookHelper.log("$TAG dnd failed", t)
            return CapsuleFallbackAction.Message("切换勿扰模式失败")
        }
        val enableDnd = CapsuleDndPolicy.toggleTarget(filter)
            ?: return CapsuleFallbackAction.Message("切换勿扰模式失败")
        val before = !enableDnd
        return CapsuleFallbackPolicy.afterWrite(
            label = "勿扰模式",
            beforeActive = before,
            write = {
                nm.setInterruptionFilter(
                    if (enableDnd) NotificationManager.INTERRUPTION_FILTER_PRIORITY
                    else NotificationManager.INTERRUPTION_FILTER_ALL
                )
                true
            },
            readActive = {
                try {
                    dndActive(nm.currentInterruptionFilter)
                } catch (_: Throwable) {
                    null
                }
            },
            onError = { HookHelper.log("$TAG dnd failed", it) },
        )
    }

    private fun cycleRingerMode(context: Context): String {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return "无法访问音频服务"
        val cur = try {
            am.ringerMode
        } catch (t: Throwable) {
            HookHelper.log("$TAG ringer_mode failed", t)
            return "切换响铃模式失败"
        }
        val next: Int
        val label: String
        if (cur == AudioManager.RINGER_MODE_NORMAL) {
            next = AudioManager.RINGER_MODE_VIBRATE
            label = "已切换为震动模式"
        } else if (cur == AudioManager.RINGER_MODE_VIBRATE) {
            next = AudioManager.RINGER_MODE_SILENT
            label = "已切换为静音模式"
        } else {
            next = AudioManager.RINGER_MODE_NORMAL
            label = "已切换为响铃模式"
        }
        return try {
            am.ringerMode = next
            val actual = try {
                am.ringerMode
            } catch (_: Throwable) {
                null
            }
            if (actual == next) label else CapsuleFallbackPolicy.neutralMessage("响铃模式")
        } catch (t: Throwable) {
            HookHelper.log("$TAG ringer_mode failed", t)
            "切换响铃模式失败"
        }
    }

    private fun airplaneEnabled(context: Context, logFailure: Boolean): Boolean? = try {
        Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0
    } catch (t: Throwable) {
        if (logFailure) HookHelper.log("$TAG airplane failed", t)
        null
    }

    private fun toggleAirplaneMode(context: Context): CapsuleFallbackAction {
        val before = airplaneEnabled(context, logFailure = true)
            ?: return CapsuleFallbackAction.Message("切换飞行模式失败")
        val target = !before
        return CapsuleFallbackPolicy.afterWrite(
            label = "飞行模式",
            beforeActive = before,
            write = {
                var ok = false
                try {
                    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                    if (cm != null) {
                        val m = ConnectivityManager::class.java.getMethod(
                            "setAirplaneMode", Boolean::class.javaPrimitiveType
                        )
                        val r = m.invoke(cm, target)
                        ok = r !is Boolean || r
                    }
                } catch (_: Throwable) {
                }
                if (!ok) {
                    ok = Settings.Global.putInt(
                        context.contentResolver,
                        Settings.Global.AIRPLANE_MODE_ON,
                        if (target) 1 else 0,
                    )
                    if (ok) {
                        val intent = Intent(Intent.ACTION_AIRPLANE_MODE_CHANGED)
                        intent.putExtra("state", target)
                        context.sendBroadcast(intent)
                    }
                }
                ok
            },
            readActive = { airplaneEnabled(context, logFailure = false) },
            onError = { HookHelper.log("$TAG airplane failed", it) },
        )
    }

    private fun lockScreen(context: Context): String? {
        try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm != null) {
                val m = PowerManager::class.java.getMethod("goToSleep", Long::class.javaPrimitiveType)
                m.invoke(pm, SystemClock.uptimeMillis())
                return null
            }
        } catch (t: Throwable) {
            HookHelper.log("$TAG lock_screen failed", t)
        }
        return "锁屏失败"
    }

    private fun takeScreenshot(context: Context): String {
        try {
            val helperCls = Class.forName("com.android.internal.util.ScreenshotHelper")
            val helper = helperCls.getConstructor(Context::class.java).newInstance(context)
            for (m in helperCls.methods) {
                if (m.name != "takeScreenshot") continue
                val pt = m.parameterTypes
                if (pt.size == 3 && pt[0] == Int::class.javaPrimitiveType && pt[1] == Handler::class.java) {
                    m.invoke(helper, 0, mainHandler, null)
                    return ""
                } else if (pt.size == 4 && pt[0] == Int::class.javaPrimitiveType &&
                    pt[1] == Int::class.javaPrimitiveType && pt[2] == Handler::class.java
                ) {
                    m.invoke(helper, 1, 0, mainHandler, null)
                    return ""
                }
            }
        } catch (t: Throwable) {
            HookHelper.log("$TAG ScreenshotHelper miss", t)
        }
        return "截屏触发失败"
    }

    private fun expandStatusBar(context: Context, quickSettings: Boolean) {
        try {
            val sb = context.getSystemService("statusbar") ?: return
            val sbCls = Class.forName("android.app.StatusBarManager")
            if (quickSettings) {
                try {
                    sbCls.getMethod("expandSettingsPanel").invoke(sb)
                } catch (_: Throwable) {
                    sbCls.getMethod("expandSettingsPanel", String::class.java).invoke(sb, null)
                }
            } else {
                sbCls.getMethod("expandNotificationsPanel").invoke(sb)
            }
        } catch (t: Throwable) {
            HookHelper.log("$TAG expandStatusBar failed", t)
        }
    }
}
