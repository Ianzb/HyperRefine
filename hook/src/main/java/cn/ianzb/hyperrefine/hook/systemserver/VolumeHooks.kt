/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemserver

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Field

/** 安全音量与默认音量流纯策略。 */
internal object VolumePolicy {
    const val SAFE_VOLUME_HIGH_INDEX: Int = Int.MAX_VALUE - 1

    const val STREAM_RING_VALUE: Int = 2
    const val STREAM_MEDIA_VALUE: Int = 3
    const val STREAM_NOTIFICATION_VALUE: Int = 5

    private const val ACTION_ACL_CONNECTED = "android.bluetooth.device.action.ACL_CONNECTED"
    private const val ACTION_ACL_DISCONNECTED = "android.bluetooth.device.action.ACL_DISCONNECTED"
    private const val ACTION_HEADSET_PLUG = "android.intent.action.HEADSET_PLUG"

    /** 返回安全音量上限覆盖值；返回 null 表示不干预原方法结果。 */
    fun safeVolumeOverrideIndex(mode: String?, headsetConnected: Boolean): Int? {
        return when (mode) {
            SystemServerExtraKeys.SAFE_VOLUME_ALL -> SAFE_VOLUME_HIGH_INDEX
            SystemServerExtraKeys.SAFE_VOLUME_HEADSET -> if (headsetConnected) SAFE_VOLUME_HIGH_INDEX else null
            else -> null
        }
    }

    /** 根据耳机/蓝牙广播更新耳机连接状态；未识别的广播或缺失 state 时保持原状态。 */
    fun nextHeadsetConnected(action: String?, plugState: Int?, current: Boolean): Boolean {
        return when (action) {
            ACTION_ACL_CONNECTED -> true
            ACTION_ACL_DISCONNECTED -> false
            ACTION_HEADSET_PLUG -> when (plugState) {
                1 -> true
                0 -> false
                else -> current
            }
            else -> current
        }
    }

    /** 默认音量流映射：default 或未知值返回 null 表示不干预。 */
    fun defaultStreamType(mode: String?): Int? {
        return when (mode) {
            SystemServerExtraKeys.STREAM_RING -> STREAM_RING_VALUE
            SystemServerExtraKeys.STREAM_MEDIA -> STREAM_MEDIA_VALUE
            SystemServerExtraKeys.STREAM_NOTIFICATION -> STREAM_NOTIFICATION_VALUE
            else -> null
        }
    }
}

/**
 * 移除高音量安全限制（DROPDOWN，三档实时生效）。
 * 挂接 miui-services 的 SoundDoseHelperStubImpl.updateSafeMediaVolumeIndex(I)I 与
 * services 的 SoundDoseHelper.safeMediaVolumeIndex(I)I，仅修改返回数值，不改音频设备或路由。
 */
class SafeVolumeModeHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.SAFE_VOLUME_MODE

    @Volatile
    private var headsetConnected = false

    @Volatile
    private var headsetReceiverRegistered = false

    private val receiverLock = Any()

    override fun init() {
        val loader = target.classLoader
        val stubImplClass = findClassOrNull("com.android.server.audio.SoundDoseHelperStubImpl", loader)
            ?: throw ClassNotFoundException("com.android.server.audio.SoundDoseHelperStubImpl")
        val helperClass = findClassOrNull("com.android.server.audio.SoundDoseHelper", loader)
            ?: throw ClassNotFoundException("com.android.server.audio.SoundDoseHelper")

        val intType = Int::class.javaPrimitiveType!!
        val updateMethod = stubImplClass.methodOrNull("updateSafeMediaVolumeIndex", intType)
        val safeIndexMethod = helperClass.methodOrNull("safeMediaVolumeIndex", intType)
        if (updateMethod == null || updateMethod.returnType != intType) {
            throw IllegalStateException("$tag: SoundDoseHelperStubImpl.updateSafeMediaVolumeIndex(I)I mismatch")
        }
        if (safeIndexMethod == null || safeIndexMethod.returnType != intType) {
            throw IllegalStateException("$tag: SoundDoseHelper.safeMediaVolumeIndex(I)I mismatch")
        }
        val contextField: Field? = helperClass.fieldOrNull("mContext")

        safeBefore(updateMethod, label = "${key}_updateSafeMediaVolumeIndex") { param ->
            val mode = HookPrefs.getString(SystemServerExtraKeys.SAFE_VOLUME_MODE, SystemServerExtraKeys.SAFE_VOLUME_DEFAULT)
            val override = VolumePolicy.safeVolumeOverrideIndex(mode, headsetConnected)
            if (override != null) {
                param.setResultValue(override)
            }
        }

        safeBefore(safeIndexMethod, label = "${key}_safeMediaVolumeIndex") { param ->
            val mode = HookPrefs.getString(SystemServerExtraKeys.SAFE_VOLUME_MODE, SystemServerExtraKeys.SAFE_VOLUME_DEFAULT)
            if (mode == SystemServerExtraKeys.SAFE_VOLUME_HEADSET && !headsetReceiverRegistered) {
                val ctx = runCatching { contextField?.get(param.thisObject) as? Context }.getOrNull()
                ensureHeadsetReceiver(ctx)
            }
            val override = VolumePolicy.safeVolumeOverrideIndex(mode, headsetConnected)
            if (override != null) {
                param.setResultValue(override)
            }
        }
    }

    private fun ensureHeadsetReceiver(context: Context?) {
        if (context == null || headsetReceiverRegistered) return
        synchronized(receiverLock) {
            if (headsetReceiverRegistered) return
            try {
                val appContext = context.applicationContext ?: context
                val filter = IntentFilter().apply {
                    addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                    addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
                    addAction(AudioManager.ACTION_HEADSET_PLUG)
                }
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(ctx: Context?, intent: Intent?) {
                        try {
                            val plugState = if (intent != null && intent.hasExtra("state")) {
                                intent.getIntExtra("state", Int.MIN_VALUE)
                            } else {
                                null
                            }
                            headsetConnected = VolumePolicy.nextHeadsetConnected(
                                intent?.action,
                                plugState,
                                headsetConnected,
                            )
                        } catch (_: Throwable) {
                            // 状态解析异常保持原状态，绝不影响宿主
                        }
                    }
                }
                appContext.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
                headsetReceiverRegistered = true
            } catch (t: Throwable) {
                try {
                    HookHelper.log("$tag: headset receiver register failed", t)
                } catch (_: Throwable) {
                }
            }
        }
    }
}

/** 默认调整音量流类型（DROPDOWN）：getActiveStreamType(int) 按选项返回目标流编号。 */
class DefaultVolumeStreamHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.DEFAULT_VOLUME_STREAM

    override fun init() {
        val loader = target.classLoader
        val audioServiceClass = findClassOrNull("com.android.server.audio.AudioService", loader)
            ?: throw ClassNotFoundException("com.android.server.audio.AudioService")

        val intType = Int::class.javaPrimitiveType!!
        val method = audioServiceClass.methodOrNull("getActiveStreamType", intType)
        if (method == null || method.returnType != intType || method.parameterTypes.size != 1) {
            throw IllegalStateException("$tag: AudioService.getActiveStreamType(I)I not found")
        }

        safeBefore(method, label = "${key}_getActiveStreamType") { param ->
            val mode = HookPrefs.getString(SystemServerExtraKeys.DEFAULT_VOLUME_STREAM, SystemServerExtraKeys.STREAM_DEFAULT)
            val stream = VolumePolicy.defaultStreamType(mode)
            if (stream != null) {
                param.setResultValue(stream)
            }
        }
    }
}
