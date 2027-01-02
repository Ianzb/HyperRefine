/*
 * Adapted from HyperOSKeyboardFix 1.6.0 (https://github.com/HMQYHM/HyperOSKeyboardFix)
 * Copyright (C) 2026 HMQYHM
 * Modified for HyperRefine in 2027-01. See NOTICE.md and LICENSES/HyperOSKeyboardFix.txt.
 *
 * This program is free software: you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by the Free
 * Software Foundation, version 3 of the License.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <https://www.gnu.org/licenses/gpl-3.0.html>.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package cn.ianzb.hyperrefine.hook.keyboard

import android.os.IBinder
import android.view.KeyEvent
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Modifier

/** 直通模式：白名单前台应用的物理键盘事件绕开 HyperOS 按键策略直接送入用户空间。 */
internal object KeyboardDirectHook {
    private const val CALLBACK_CLASS = "com.android.server.wm.InputManagerCallback"
    private const val ACTION_PASS_TO_USER = 1

    fun install(): Boolean {
        val callbackClass = KeyboardRuntime.findClassIfExists(CALLBACK_CLASS)
        if (callbackClass == null) {
            HookHelper.log("EXACT_HOOK_SKIPPED class=$CALLBACK_CLASS reason=not_found")
            return false
        }
        var installed = false

        val queueingMethods = callbackClass.methodsNamed("interceptKeyBeforeQueueing") { method ->
            !Modifier.isAbstract(method.modifiers) &&
                method.returnType == Int::class.javaPrimitiveType &&
                method.parameterCount == 2 &&
                method.parameterTypes[0] == KeyEvent::class.java &&
                method.parameterTypes[1] == Int::class.javaPrimitiveType
        }
        for (method in queueingMethods) {
            val hooked = runCatching {
                safeBefore(method, label = "keyboard_direct_interceptKeyBeforeQueueing") { param ->
                    val event = param.args.getOrNull(0) as? KeyEvent ?: return@safeBefore
                    if (isDirectChannelActive(event)) {
                        param.setResultValue(ACTION_PASS_TO_USER)
                    }
                }
            }.onFailure { error ->
                HookHelper.log(
                    "EXACT_HOOK_SKIPPED class=$CALLBACK_CLASS " +
                        "method=interceptKeyBeforeQueueing " +
                        "reason=${error.javaClass.simpleName}",
                    error,
                )
            }.isSuccess
            if (hooked) installed = true
        }

        // Android 17 把长按超时结果合并为消费布尔值；同时兼容三参数秒数版本。
        val dispatchingMethods = callbackClass.methodsNamed("interceptKeyBeforeDispatching") { method ->
            !Modifier.isAbstract(method.modifiers) &&
                method.parameterCount >= 2 &&
                method.parameterTypes[0] == IBinder::class.java &&
                method.parameterTypes[1] == KeyEvent::class.java &&
                (
                    (method.parameterCount == 3 &&
                        method.parameterTypes[2] == Int::class.javaPrimitiveType &&
                        method.returnType == java.lang.Long.TYPE) ||
                        (method.parameterCount == 2 &&
                            method.returnType == java.lang.Boolean.TYPE)
                    )
        }
        for (method in dispatchingMethods) {
            val result: Any = if (method.parameterCount == 3) 0L else false
            val hooked = runCatching {
                safeBefore(method, label = "keyboard_direct_interceptKeyBeforeDispatching") { param ->
                    val event = param.args.getOrNull(1) as? KeyEvent ?: return@safeBefore
                    if (isDirectChannelActive(event)) {
                        param.setResultValue(result)
                    }
                }
            }.onFailure { error ->
                HookHelper.log(
                    "EXACT_HOOK_SKIPPED class=$CALLBACK_CLASS " +
                        "method=interceptKeyBeforeDispatching " +
                        "reason=${error.javaClass.simpleName}",
                    error,
                )
            }.isSuccess
            if (hooked) installed = true
        }

        if (installed) {
            HookHelper.log(
                "EXACT_HOOK_INSTALLED class=$CALLBACK_CLASS " +
                    "method=directInputChannel " +
                    "signature=[interceptKeyBeforeQueueing,interceptKeyBeforeDispatching] " +
                    "mode=direct_channel",
            )
        } else {
            HookHelper.log(
                "EXACT_HOOK_SKIPPED class=$CALLBACK_CLASS " +
                    "method=interceptKeyBeforeQueueing " +
                    "reason=no_matching_method",
            )
        }
        return installed
    }

    private fun isDirectChannelActive(event: KeyEvent): Boolean =
        KeyboardPolicy.shouldBypassDirect(
            config = KeyboardConfig.snapshot(),
            deviceId = event.deviceId,
            source = event.source,
            foregroundPackage = KeyboardForeground.currentPackage(),
        )
}
