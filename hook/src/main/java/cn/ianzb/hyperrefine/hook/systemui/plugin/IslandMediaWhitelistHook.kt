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

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.systemui.PluginLoader
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeBefore

/**
 * 超级岛媒体小窗白名单解锁。
 *
 * 插件 `NotificationSettingsManager.mediaIslandSupportMiniWindow(String)Z` 决定哪些媒体应用
 * 可以在超级岛内以小窗展示。目标类位于 MIUISystemUIPlugin 插件（`miui.systemui.plugin`）。
 * 开启时先精确校验方法签名（单 String 参数、返回 boolean）再挂载 before hook 返回 true；
 * 方法缺失或签名不符时仅记录日志并跳过，关闭时放行官方原逻辑。
 * 回调实时读取开关，插件 ClassLoader 捕获后切换开关无需重启系统界面。
 */
class IslandMediaWhitelistHook : BaseHook() {

    override val key: String = SuperIslandKeys.MEDIA_WHITELIST

    override fun init() {
        val systemCl = target.classLoader
        if (systemCl == null) {
            HookHelper.log("$tag: SystemUI classLoader is null, skip")
            return
        }
        PluginLoader.register(key, systemCl) { pluginCl -> install(pluginCl) }
    }

    private fun install(pluginCl: ClassLoader) {
        val managerCls = findClassOrNull(SuperIslandPolicy.SETTINGS_MANAGER_CLASS, pluginCl)
        if (managerCls == null) {
            HookHelper.log("$tag: ${SuperIslandPolicy.SETTINGS_MANAGER_CLASS} not found, skip")
            return
        }
        val method = managerCls.methodOrNull(
            SuperIslandPolicy.MEDIA_ISLAND_SUPPORT_MINI_WINDOW,
            String::class.java,
        )
        if (method == null) {
            HookHelper.log(
                "$tag: ${SuperIslandPolicy.MEDIA_ISLAND_SUPPORT_MINI_WINDOW}(String) not found, skip"
            )
            return
        }
        if (!SuperIslandPolicy.isMediaIslandSupportMiniWindowMethod(method)) {
            HookHelper.log("$tag: unexpected ${SuperIslandPolicy.MEDIA_ISLAND_SUPPORT_MINI_WINDOW} signature, skip")
            return
        }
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
