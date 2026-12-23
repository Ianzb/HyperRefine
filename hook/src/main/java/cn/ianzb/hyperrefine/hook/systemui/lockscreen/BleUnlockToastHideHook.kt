/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemui.lockscreen

import android.content.Context
import android.widget.Toast
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

internal object BleToastPolicy {
    const val BLE_UNLOCK_SUCCESS_RES_ENTRY = "miui_keyguard_ble_unlock_succeed_msg"

    fun isBleUnlockToastResource(entryName: String?): Boolean =
        entryName == BLE_UNLOCK_SUCCESS_RES_ENTRY
}

/** 仅屏蔽「已通过蓝牙设备解锁」成功 Toast：按资源 entry 名识别实例，show 前移除并跳过。 */
class BleUnlockToastHideHook : BaseHook() {
    override val key: String = LockScreenExtraKeys.BLE_UNLOCK_TOAST_HIDE

    override fun init() {
        val makeTextMethod = Toast::class.java.methodOrNull(
            "makeText",
            Context::class.java,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
        ) ?: throw IllegalStateException("Toast.makeText(Context,int,int) not found")
        require(makeTextMethod.returnType == Toast::class.java && Modifier.isStatic(makeTextMethod.modifiers)) {
            "Toast.makeText signature mismatch"
        }

        val showMethod = Toast::class.java.methodOrNull("show")
            ?: throw IllegalStateException("Toast.show not found")
        require(showMethod.returnType == Void.TYPE && showMethod.parameterTypes.isEmpty()) {
            "Toast.show signature mismatch"
        }

        safeAfter(makeTextMethod, label = "bleToastMake") { param ->
            val toast = param.result as? Toast ?: return@safeAfter
            val context = param.args.getOrNull(0) as? Context ?: return@safeAfter
            val resId = param.args.getOrNull(1) as? Int ?: return@safeAfter
            val entryName = runCatching { context.resources.getResourceEntryName(resId) }.getOrNull()
            if (BleToastPolicy.isBleUnlockToastResource(entryName)) {
                BLOCKED_TOASTS.add(toast)
            }
        }

        safeBefore(showMethod, label = "bleToastShow") { param ->
            val toast = param.thisObject as? Toast ?: return@safeBefore
            if (BLOCKED_TOASTS.remove(toast)) {
                param.setResultValue(null)
            }
        }
    }

    private companion object {
        // Toast 未重写 equals/hashCode，WeakHashMap 键即 identity 语义；弱键避免泄漏已销毁 Toast。
        val BLOCKED_TOASTS: MutableSet<Toast> =
            Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Toast, Boolean>()))
    }
}
