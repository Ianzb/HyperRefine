/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) 2026 HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package cn.ianzb.hyperrefine.hook.systemui.plugin

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.systemui.PluginLoader
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method

/**
 * 超级岛通知白名单解锁（插件侧签名与通知判定）。
 *
 * 插件通过以下方法限制哪些应用可以发送 / 自定义焦点通知：
 * - `SignatureChecker.checkSignatures(String)Z`：校验通知来源是否与 SystemUI 签名一致；
 * - `NotificationSettingsManager.canShowFocus(Context, String)Z`：是否允许展示焦点通知；
 * - `NotificationSettingsManager.canCustomFocus(String)Z`：是否允许自定义焦点通知样式。
 *
 * 目标类位于 MIUISystemUIPlugin 插件（`miui.systemui.plugin`）。开启时在插件 ClassLoader 内先精确校验
 * 各锚点签名再挂载 before hook 返回 true；关闭、类 / 方法缺失或签名不符时仅记录日志并放行官方原逻辑，
 * 不伪造结果、不抛出异常。回调实时读取开关，插件 ClassLoader 捕获后切换开关无需重启系统界面。
 */
class IslandNotificationWhitelistHook : BaseHook() {

    override val key: String = SuperIslandKeys.NOTIFICATION_WHITELIST

    override fun init() {
        val systemCl = target.classLoader
        if (systemCl == null) {
            HookHelper.log("$tag: SystemUI classLoader is null, skip")
            return
        }
        PluginLoader.register(key, systemCl) { pluginCl -> install(pluginCl) }
    }

    private fun install(pluginCl: ClassLoader) {
        installSignatureCheck(pluginCl)
        installSettingsManagerChecks(pluginCl)
    }

    private fun installSignatureCheck(pluginCl: ClassLoader) {
        val checkerCls = findClassOrNull(SuperIslandPolicy.SIGNATURE_CHECKER_CLASS, pluginCl)
        if (checkerCls == null) {
            HookHelper.log("$tag: ${SuperIslandPolicy.SIGNATURE_CHECKER_CLASS} not found, skip")
            return
        }
        val method = checkerCls.methodOrNull(SuperIslandPolicy.CHECK_SIGNATURES, String::class.java)
        if (method == null) {
            HookHelper.log("$tag: ${SuperIslandPolicy.CHECK_SIGNATURES}(String) not found, skip")
            return
        }
        if (!SuperIslandPolicy.isSignatureCheckMethod(method)) {
            HookHelper.log("$tag: unexpected ${SuperIslandPolicy.CHECK_SIGNATURES} signature, skip")
            return
        }
        hookOverride(method)
    }

    private fun installSettingsManagerChecks(pluginCl: ClassLoader) {
        val managerCls = findClassOrNull(SuperIslandPolicy.SETTINGS_MANAGER_CLASS, pluginCl)
        if (managerCls == null) {
            HookHelper.log("$tag: ${SuperIslandPolicy.SETTINGS_MANAGER_CLASS} not found, skip")
            return
        }
        val canShowFocus = managerCls.methodOrNull(
            SuperIslandPolicy.CAN_SHOW_FOCUS,
            Context::class.java,
            String::class.java,
        )
        if (canShowFocus == null) {
            HookHelper.log("$tag: ${SuperIslandPolicy.CAN_SHOW_FOCUS}(Context, String) not found, skip")
        } else if (!SuperIslandPolicy.isCanShowFocusMethod(canShowFocus)) {
            HookHelper.log("$tag: unexpected ${SuperIslandPolicy.CAN_SHOW_FOCUS} signature, skip")
        } else {
            hookOverride(canShowFocus)
        }

        val canCustomFocus = managerCls.methodOrNull(
            SuperIslandPolicy.CAN_CUSTOM_FOCUS,
            String::class.java,
        )
        if (canCustomFocus == null) {
            HookHelper.log("$tag: ${SuperIslandPolicy.CAN_CUSTOM_FOCUS}(String) not found, skip")
        } else if (!SuperIslandPolicy.isCanCustomFocusMethod(canCustomFocus)) {
            HookHelper.log("$tag: unexpected ${SuperIslandPolicy.CAN_CUSTOM_FOCUS} signature, skip")
        } else {
            hookOverride(canCustomFocus)
        }
    }

    private fun hookOverride(method: Method) {
        val prefKey = key
        runCatching {
            safeBefore(method, "$tag.${method.name}") { param ->
                val override = SuperIslandPolicy.overrideWhitelistResult(HookPrefs.getBoolean(prefKey, false))
                    ?: return@safeBefore
                param.setResultValue(override)
            }
        }.onFailure { HookHelper.log("$tag: hook ${method.name} failed", it) }
    }
}
