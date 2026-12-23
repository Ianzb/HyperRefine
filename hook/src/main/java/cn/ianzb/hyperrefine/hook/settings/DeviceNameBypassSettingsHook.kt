/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.settings

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 设备名敏感词绕过相关纯判定。 */
internal object SettingsDeviceNamePolicy {

    /** 蓝牙辅助谓词返回值方向：仅 boolean 返回类型允许覆写，否则返回 null 表示不干预。 */
    fun btPredicateOverride(methodName: String, returnType: Class<*>): Boolean? {
        if (returnType != Boolean::class.javaPrimitiveType) return null
        return when (methodName) {
            "isSupportNameComplianceCheck" -> false
            "isInternationalBuild" -> true
            else -> null
        }
    }

    /** 回调接口成功方法签名：resolveResult(String)V。 */
    fun isCallbackResolveMethod(method: Method): Boolean =
        method.name == "resolveResult" &&
            method.returnType == Void::class.javaPrimitiveType &&
            method.parameterTypes.contentEquals(arrayOf(String::class.java))
}

/**
 * 关闭设置侧设备名称 / 热点 SSID / 蓝牙名称敏感词在线校验（Settings 半边）。
 *
 * 锚点均已用当前 settings DEX 核对：
 * - `DeviceNameCheckManager.getDeviceNameCheckResult(Context, String, int, GetResultSuccessCallback)V`：
 *   before 调用回调接口 `resolveResult(String)V` 传入原名称并跳过原联网协程（原方法返回 void，写 null 合法）；
 * - `EditTetherFragment.isSoftApSsidchanged()Z` after 返回 false：原方法内部已先提交
 *   `wifi_ap_ssid_changed=true` 偏好，`onSave` 读到 false 后直接走 `saveConfig` 跳过 `WNCheckManager`；
 * - `MiuiBTUtils.isSupportNameComplianceCheck(Context)Z` before false、`isInternationalBuild()Z` before true。
 */
class DeviceNameBypassSettingsHook : BaseHook() {

    override val key: String = DeviceNameBypassKeys.SETTINGS_SIDE

    override fun init() {
        val loader = target.classLoader
        var mountedCoreCount = 0

        // 1. DeviceNameCheckManager 敏感词校验入口与回调接口
        runCatching {
            val managerClass = findClassOrNull(MANAGER_CLASS, loader)
                ?: throw IllegalStateException("DeviceNameCheckManager not found")
            val cbClass = findClassOrNull(CALLBACK_CLASS, loader)
                ?: throw IllegalStateException("GetResultSuccessCallback not found")
            val cbMethod = cbClass.methodOrNull("resolveResult", String::class.java)
                ?: throw IllegalStateException("resolveResult(String) not found")
            check(SettingsDeviceNamePolicy.isCallbackResolveMethod(cbMethod)) {
                "unexpected callback method signature"
            }
            val intType = Int::class.javaPrimitiveType!!
            val checkMethod = managerClass.methodOrNull(
                "getDeviceNameCheckResult",
                Context::class.java,
                String::class.java,
                intType,
                cbClass,
            ) ?: throw IllegalStateException("getDeviceNameCheckResult not found")
            check(
                checkMethod.returnType == Void::class.javaPrimitiveType &&
                    checkMethod.parameterCount == 4 &&
                    !Modifier.isAbstract(checkMethod.modifiers),
            ) { "unexpected getDeviceNameCheckResult signature" }

            safeBefore(checkMethod, label = "device_name_check_bypass") { param ->
                if (!DeviceNameBypassKeys.isSettingsEnabled()) return@safeBefore
                val name = param.args.getOrNull(1) as? String ?: return@safeBefore
                val callback = param.args.getOrNull(3) ?: return@safeBefore
                if (!cbClass.isInstance(callback)) return@safeBefore
                // 若回调抛出异常则不设置 result，放行原校验（fail-closed 回退原逻辑）。
                cbMethod.invoke(callback, name)
                param.setResultValue(null)
            }
            mountedCoreCount++
        }.onFailure { HookHelper.log("$tag: DeviceNameCheckManager mount failed", it) }

        // 2. 热点编辑页 isSoftApSsidchanged 谓词（保留 SharedPreferences 写入后改返回 false）
        runCatching {
            val tetherClass = findClassOrNull(TETHER_FRAGMENT_CLASS, loader)
                ?: throw IllegalStateException("EditTetherFragment not found")
            val method = tetherClass.methodOrNull("isSoftApSsidchanged")
                ?: throw IllegalStateException("isSoftApSsidchanged() not found")
            check(
                PredicatePolicy.isBooleanMethod(method, emptyList()) &&
                    method.declaringClass == tetherClass,
            ) { "unexpected isSoftApSsidchanged signature" }
            safeAfter(method, label = "tether_ssid_changed_bypass") { param ->
                if (DeviceNameBypassKeys.isSettingsEnabled()) {
                    param.result = false
                }
            }
            // 参考对 onSave 去优化，避免 onSave 内联 isSoftApSsidchanged 绕过 after 回调。
            tetherClass.methodOrNull("onSave")?.let { onSave ->
                runCatching { HookHelper.deoptimize(onSave) }
            }
        }.onFailure { HookHelper.log("$tag: EditTetherFragment mount failed", it) }

        // 3. MiuiBTUtils 两个 boolean 辅助谓词
        runCatching {
            val btClass = findClassOrNull(BT_UTILS_CLASS, loader)
                ?: throw IllegalStateException("MiuiBTUtils not found")

            val complianceMethod = btClass.methodOrNull(
                "isSupportNameComplianceCheck",
                Context::class.java,
            ) ?: throw IllegalStateException("isSupportNameComplianceCheck(Context) not found")
            val complianceOverride = SettingsDeviceNamePolicy.btPredicateOverride(
                "isSupportNameComplianceCheck",
                complianceMethod.returnType,
            )
            if (complianceOverride != null && complianceMethod.parameterCount == 1) {
                safeBefore(complianceMethod, label = "bt_compliance_check_bypass") { param ->
                    if (DeviceNameBypassKeys.isSettingsEnabled()) {
                        param.setResultValue(complianceOverride)
                    }
                }
                mountedCoreCount++
            }

            val intlMethod = btClass.methodOrNull("isInternationalBuild")
                ?: throw IllegalStateException("isInternationalBuild() not found")
            val intlOverride = SettingsDeviceNamePolicy.btPredicateOverride(
                "isInternationalBuild",
                intlMethod.returnType,
            )
            if (intlOverride != null && intlMethod.parameterCount == 0) {
                safeBefore(intlMethod, label = "bt_international_build_bypass") { param ->
                    if (DeviceNameBypassKeys.isSettingsEnabled()) {
                        param.setResultValue(intlOverride)
                    }
                }
                mountedCoreCount++
            }
        }.onFailure { HookHelper.log("$tag: MiuiBTUtils mount failed", it) }

        if (mountedCoreCount == 0) {
            throw IllegalStateException("$tag: no core device-name bypass anchors mounted")
        }
    }

    private companion object {
        const val MANAGER_CLASS = "com.android.settings.DeviceNameCheckManager"
        const val CALLBACK_CLASS = "com.android.settings.DeviceNameCheckManager\$GetResultSuccessCallback"
        const val TETHER_FRAGMENT_CLASS = "com.android.settings.wifi.EditTetherFragment"
        const val BT_UTILS_CLASS = "com.android.settings.bluetooth.MiuiBTUtils"
    }
}
