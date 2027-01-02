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
import cn.ianzb.hyperrefine.hook.xposed.HookParam
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/** 兼容模式：阻止 HyperOS 窗口策略消费白名单前台应用的物理键盘快捷键。 */
internal object KeyboardPolicyHook {
    private const val TARGET_CLASS = "com.android.server.policy.BaseMiuiPhoneWindowManager"
    private const val FALLBACK_CLASS = "com.android.server.policy.PhoneWindowManager"
    private val KEY_COMBINATION_MANAGER_CLASSES = listOf(
        "com.android.server.input.KeyCombinationManager",
        "com.android.server.policy.KeyCombinationManager",
    )

    private val reported = ConcurrentHashMap.newKeySet<String>()

    fun install(): Boolean {
        var installed = false
        val clazz = try {
            KeyboardRuntime.findClassIfExists(TARGET_CLASS)
        } catch (error: Throwable) {
            logHookException(TARGET_CLASS, "<class_lookup>", error)
            null
        }
        if (clazz == null) {
            HookHelper.log("EXACT_HOOK_SKIPPED class=$TARGET_CLASS reason=not_found")
        } else {
            if (
                installExact(
                    clazz = clazz,
                    methodName = "interceptKeyBeforeDispatching",
                    parameterTypes = arrayOf(IBinder::class.java, KeyEvent::class.java, java.lang.Integer.TYPE),
                    returnType = java.lang.Long.TYPE,
                )
            ) {
                installed = true
            }
            if (
                installExact(
                    clazz = clazz,
                    methodName = "interceptKeyBeforeDispatching",
                    parameterTypes = arrayOf(IBinder::class.java, KeyEvent::class.java),
                    returnType = java.lang.Boolean.TYPE,
                )
            ) {
                installed = true
            }
            if (
                installExact(
                    clazz = clazz,
                    methodName = "handleAltTab",
                    parameterTypes = arrayOf(KeyEvent::class.java),
                    returnType = Void.TYPE,
                )
            ) {
                installed = true
            }
            if (
                installExact(
                    clazz = clazz,
                    methodName = "handleMetaKey",
                    parameterTypes = arrayOf(KeyEvent::class.java),
                    returnType = Void.TYPE,
                )
            ) {
                installed = true
            }
            if (
                installExact(
                    clazz = clazz,
                    methodName = "disableAOSPShortcut",
                    parameterTypes = arrayOf(KeyEvent::class.java),
                    returnType = java.lang.Boolean.TYPE,
                )
            ) {
                installed = true
            }
        }
        if (installPolicyFallback()) installed = true
        if (installKeyCombinationManager()) installed = true
        return installed
    }

    // Android 17 把策略覆盖迁移到双参数布尔方法；若 MIUI 子类不再覆盖，
    // 由 AOSP PhoneWindowManager 直接分发，需在同一白名单门控下拦截。
    private fun installPolicyFallback(): Boolean {
        val clazz = try {
            KeyboardRuntime.findClassIfExists(FALLBACK_CLASS)
        } catch (error: Throwable) {
            logHookException(FALLBACK_CLASS, "<class_lookup>", error)
            null
        }
        if (clazz == null) {
            HookHelper.log("EXACT_HOOK_SKIPPED class=$FALLBACK_CLASS reason=not_found")
            return false
        }
        return installExact(
            clazz = clazz,
            methodName = "interceptKeyBeforeDispatching",
            parameterTypes = arrayOf(IBinder::class.java, KeyEvent::class.java),
            returnType = java.lang.Boolean.TYPE,
        )
    }

    private fun installKeyCombinationManager(): Boolean {
        var clazz: Class<*>? = null
        for (name in KEY_COMBINATION_MANAGER_CLASSES) {
            clazz = try {
                KeyboardRuntime.findClassIfExists(name)
            } catch (error: Throwable) {
                logHookException(name, "<class_lookup>", error)
                null
            }
            if (clazz != null) break
        }
        if (clazz == null) {
            HookHelper.log(
                "EXACT_HOOK_SKIPPED class=${KEY_COMBINATION_MANAGER_CLASSES.first()} " +
                    "method=interceptKey reason=not_found",
            )
            return false
        }
        return installExact(
            clazz = clazz,
            methodName = "interceptKey",
            parameterTypes = arrayOf(KeyEvent::class.java, java.lang.Boolean.TYPE),
            returnType = java.lang.Boolean.TYPE,
        )
    }

    private fun installExact(
        clazz: Class<*>,
        methodName: String,
        parameterTypes: Array<Class<*>>,
        returnType: Class<*>,
    ): Boolean {
        try {
            val method = clazz.getDeclaredMethod(methodName, *parameterTypes)
            if (method.returnType != returnType) {
                HookHelper.log(
                    "EXACT_HOOK_SKIPPED class=${clazz.name} method=$methodName " +
                        "reason=return_type_mismatch expected=${returnType.name} " +
                        "actual=${method.returnType.name}",
                )
                return false
            }
            try {
                method.isAccessible = true
            } catch (_: Throwable) {
            }
            safeBefore(method, label = "keyboard_policy_${method.name}") { param ->
                handleBefore(method, param)
            }
            if (method.name == "interceptKeyBeforeDispatching") {
                safeAfter(method, label = "keyboard_policy_${method.name}_after") { param ->
                    handleAfter(method, param)
                }
            }
            HookHelper.log(
                "EXACT_HOOK_INSTALLED " +
                    "class=${method.declaringClass.name} " +
                    "method=${method.name} " +
                    "signature=${signature(method)}",
            )
            return true
        } catch (_: NoSuchMethodException) {
            HookHelper.log(
                "EXACT_HOOK_SKIPPED class=${clazz.name} method=$methodName " +
                    "reason=not_found",
            )
            return false
        } catch (error: Throwable) {
            logHookException(clazz.name, methodName, error)
            return false
        }
    }

    private fun handleBefore(method: Method, param: HookParam) {
        try {
            val event = keyEventArg(param) ?: return
            if (!isTakeoverEnabled(event)) return
            when (method.name) {
                "interceptKeyBeforeDispatching" ->
                    param.setResultValue(if (method.parameterCount == 3) 0L else false)
                "handleAltTab" -> if (
                    KeyboardPolicy.isAltTab(event.keyCode, event.metaState) ||
                    KeyboardPolicy.isAltKey(event.keyCode)
                ) {
                    param.setResultValue(null)
                }
                "handleMetaKey" -> if (
                    KeyboardPolicy.isMetaKey(event.keyCode) ||
                    (event.metaState and KeyEvent.META_META_ON) != 0
                ) {
                    param.setResultValue(null)
                }
                "disableAOSPShortcut" -> param.setResultValue(true)
                "interceptKey" -> param.setResultValue(false)
            }
        } catch (error: Throwable) {
            logHookException(method.declaringClass.name, method.name, error)
        }
    }

    private fun handleAfter(method: Method, param: HookParam) {
        val consumed = if (method.parameterCount == 3) {
            param.result == -1L
        } else {
            param.result == true
        }
        if (!consumed) return
        try {
            val event = keyEventArg(param) ?: return
            if (!isTakeoverEnabled(event)) return
            param.result = if (method.parameterCount == 3) 0L else false
        } catch (error: Throwable) {
            logHookException(method.declaringClass.name, method.name, error)
        }
    }

    private fun keyEventArg(param: HookParam): KeyEvent? {
        val args = param.args
        if (args.isEmpty()) return null
        if (args.size >= 2 && args[0] is IBinder) return args[1] as? KeyEvent
        return args[0] as? KeyEvent
    }

    private fun isTakeoverEnabled(event: KeyEvent): Boolean =
        KeyboardPolicy.shouldTakeOverCompatibility(
            config = KeyboardConfig.snapshot(),
            deviceId = event.deviceId,
            source = event.source,
            keyCode = event.keyCode,
            metaState = event.metaState,
            foregroundPackage = KeyboardForeground.lookupPackage(),
        )

    private fun signature(method: Method): String =
        "${method.returnType.name} ${method.name}(" +
            method.parameterTypes.joinToString { it.name } + ")"

    private fun logHookException(className: String, methodName: String, error: Throwable) {
        val key = "$className#$methodName#${error.javaClass.name}"
        if (!reported.add(key)) return
        HookHelper.log(
            "HOOK_EXCEPTION class=$className method=$methodName " +
                "exception=${error.javaClass.name}: ${error.message}",
            error,
        )
    }
}
