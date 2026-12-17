/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 126828eb62ae2d790998d7edfafb99d06b9943c6.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: dropped the InputManager KEYCODE_SYSRQ fallback for screenshot (no input injection);
 * QS tile toggling goes through CapsuleTileBridge with package-restricted picker IPC only for listing tiles.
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
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.widget.Toast
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

/** 状态栏胶囊点击 / 长按手势对应的系统动作执行器。 */
object CapsuleGestureExecutor {

    private const val TAG = "CapsuleBar"

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var sTorchEnabled = false

    @Volatile
    private var sTorchCallbackRegistered = false

    fun execute(context: Context?, action: String?, tileSpec: String?, showToast: Boolean) {
        if (context == null || action == null || action == CapsuleBarKeys.ACTION_NONE) return
        var msg: String? = null
        try {
            msg = when (action) {
                CapsuleBarKeys.ACTION_MOBILE_DATA -> toggleMobileData(context)
                CapsuleBarKeys.ACTION_POWER_SAVE -> togglePowerSave(context)
                CapsuleBarKeys.ACTION_WIFI -> toggleWifi(context)
                CapsuleBarKeys.ACTION_BLUETOOTH -> toggleBluetooth(context)
                CapsuleBarKeys.ACTION_FLASHLIGHT -> toggleFlashlight(context)
                CapsuleBarKeys.ACTION_AUTO_ROTATE -> toggleAutoRotate(context)
                CapsuleBarKeys.ACTION_DND -> toggleDnd(context)
                CapsuleBarKeys.ACTION_RINGER_MODE -> cycleRingerMode(context)
                CapsuleBarKeys.ACTION_AIRPLANE -> toggleAirplaneMode(context)
                CapsuleBarKeys.ACTION_LOCK_SCREEN -> lockScreen(context)
                CapsuleBarKeys.ACTION_SCREENSHOT -> takeScreenshot(context)
                CapsuleBarKeys.ACTION_EXPAND_NOTIF -> {
                    expandStatusBar(context, false)
                    null
                }
                CapsuleBarKeys.ACTION_EXPAND_QS -> {
                    expandStatusBar(context, true)
                    null
                }
                CapsuleBarKeys.ACTION_QS_TILE -> CapsuleTileBridge.toggleQsTile(context, tileSpec)
                else -> null
            }
        } catch (t: Throwable) {
            HookHelper.log("$TAG gesture failed action=$action", t)
            msg = "手势执行失败"
        }
        if (showToast && !msg.isNullOrEmpty()) {
            val text = msg
            mainHandler.post {
                try {
                    Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
                } catch (_: Throwable) {
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun toggleMobileData(context: Context): String {
        var tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            ?: return "无法访问移动网络服务"

        try {
            val getDef = SubscriptionManager::class.java.getMethod("getDefaultDataSubscriptionId")
            val subId = getDef.invoke(null) as Int
            if (subId > 0) {
                tm = tm.createForSubscriptionId(subId)
            }
        } catch (_: Throwable) {
        }

        var enabled = false
        try {
            enabled = TelephonyManager::class.java.getMethod("isDataEnabled").invoke(tm) as Boolean
        } catch (_: Throwable) {
            try {
                enabled = Settings.Global.getInt(context.contentResolver, "mobile_data", 0) != 0
            } catch (_: Throwable) {
            }
        }

        val target = !enabled
        var ok = false
        try {
            val m = TelephonyManager::class.java.getMethod(
                "setDataEnabledForReason", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType
            )
            m.invoke(tm, 0, target)
            ok = true
        } catch (_: Throwable) {
        }
        if (!ok) {
            try {
                val m = TelephonyManager::class.java.getMethod("setDataEnabled", Boolean::class.javaPrimitiveType)
                m.invoke(tm, target)
                ok = true
            } catch (t: Throwable) {
                HookHelper.log("$TAG mobile_data failed", t)
            }
        }
        return if (ok) (if (target) "移动数据已开启" else "移动数据已关闭") else "切换移动数据失败"
    }

    private fun togglePowerSave(context: Context): String {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return "无法访问电源服务"
        val target = !pm.isPowerSaveMode
        var ok = false
        try {
            val m = PowerManager::class.java.getMethod("setPowerSaveModeEnabled", Boolean::class.javaPrimitiveType)
            val r = m.invoke(pm, target)
            ok = if (r is Boolean) r else true
        } catch (t: Throwable) {
            HookHelper.log("$TAG power_save reflect failed", t)
        }
        if (!ok) {
            try {
                Settings.Global.putInt(context.contentResolver, "low_power", if (target) 1 else 0)
                ok = true
            } catch (_: Throwable) {
            }
        }
        return if (ok) (if (target) "省电模式已开启" else "省电模式已关闭") else "切换省电模式失败"
    }

    @Suppress("DEPRECATION")
    private fun toggleWifi(context: Context): String {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return "无法访问 Wi-Fi 服务"
        val target = !wm.isWifiEnabled
        val ok = wm.setWifiEnabled(target)
        return if (ok) (if (target) "Wi-Fi 已开启" else "Wi-Fi 已关闭") else "切换 Wi-Fi 失败"
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun toggleBluetooth(context: Context): String {
        val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = bm?.adapter ?: BluetoothAdapter.getDefaultAdapter()
        if (adapter == null) return "设备不支持蓝牙"
        val target = !adapter.isEnabled
        val ok = if (target) adapter.enable() else adapter.disable()
        return if (ok) (if (target) "蓝牙已开启" else "蓝牙已关闭") else "切换蓝牙失败"
    }

    private fun toggleFlashlight(context: Context): String {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return "无法访问相机服务"

        if (!sTorchCallbackRegistered) {
            sTorchCallbackRegistered = true
            try {
                cm.registerTorchCallback(object : CameraManager.TorchCallback() {
                    override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                        sTorchEnabled = enabled
                    }
                }, mainHandler)
            } catch (_: Throwable) {
            }
        }

        return try {
            var backCamId: String? = null
            for (id in cm.cameraIdList) {
                val cc = cm.getCameraCharacteristics(id)
                val hasFlash = cc.get(CameraCharacteristics.FLASH_INFO_AVAILABLE)
                val facing = cc.get(CameraCharacteristics.LENS_FACING)
                if (hasFlash == true) {
                    if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                        backCamId = id
                        break
                    }
                    if (backCamId == null) backCamId = id
                }
            }
            if (backCamId == null) return "未找到闪光灯"
            val target = !sTorchEnabled
            cm.setTorchMode(backCamId, target)
            sTorchEnabled = target
            if (target) "手电筒已开启" else "手电筒已关闭"
        } catch (t: Throwable) {
            HookHelper.log("$TAG flashlight failed", t)
            "切换手电筒失败"
        }
    }

    private fun toggleAutoRotate(context: Context): String {
        return try {
            val cur = Settings.System.getInt(
                context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0
            )
            val target = if (cur == 0) 1 else 0
            Settings.System.putInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, target)
            if (target == 1) "自动旋转已开启" else "自动旋转已关闭"
        } catch (t: Throwable) {
            HookHelper.log("$TAG auto_rotate failed", t)
            "切换自动旋转失败"
        }
    }

    private fun toggleDnd(context: Context): String {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return "无法访问通知服务"
        return try {
            val cur = nm.currentInterruptionFilter
            val enableDnd = cur == NotificationManager.INTERRUPTION_FILTER_ALL ||
                cur == NotificationManager.INTERRUPTION_FILTER_UNKNOWN
            nm.setInterruptionFilter(
                if (enableDnd) NotificationManager.INTERRUPTION_FILTER_PRIORITY
                else NotificationManager.INTERRUPTION_FILTER_ALL
            )
            if (enableDnd) "勿扰模式已开启" else "勿扰模式已关闭"
        } catch (t: Throwable) {
            HookHelper.log("$TAG dnd failed", t)
            "切换勿扰模式失败"
        }
    }

    private fun cycleRingerMode(context: Context): String {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return "无法访问音频服务"
        val cur = am.ringerMode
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
        am.ringerMode = next
        return label
    }

    private fun toggleAirplaneMode(context: Context): String {
        val cur = Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0
        val target = !cur
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            if (cm != null) {
                val m = ConnectivityManager::class.java.getMethod("setAirplaneMode", Boolean::class.javaPrimitiveType)
                m.invoke(cm, target)
                return if (target) "飞行模式已开启" else "飞行模式已关闭"
            }
        } catch (_: Throwable) {
        }
        return try {
            Settings.Global.putInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, if (target) 1 else 0)
            val intent = Intent(Intent.ACTION_AIRPLANE_MODE_CHANGED)
            intent.putExtra("state", target)
            context.sendBroadcast(intent)
            if (target) "飞行模式已开启" else "飞行模式已关闭"
        } catch (t: Throwable) {
            HookHelper.log("$TAG airplane failed", t)
            "切换飞行模式失败"
        }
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
