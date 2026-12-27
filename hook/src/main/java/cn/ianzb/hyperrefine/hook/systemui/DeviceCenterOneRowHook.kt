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
package cn.ianzb.hyperrefine.hook.systemui

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeBefore

/** 融合设备中心单行最多 3 个设备的纯策略（与系统类解耦，便于单元测试）。 */
internal object DeviceCenterOneRowPolicy {
    const val MAX_DEVICES = 3

    /** 仅当列表超过 [max] 时返回截断后的新列表；否则返回 null 表示保持原列表。 */
    fun truncate(list: List<*>?, max: Int = MAX_DEVICES): List<*>? =
        if (list != null && list.size > max) list.take(max) else null
}

/**
 * 融合设备中心（控制中心）单行仅保留前 3 个设备。
 *
 * 目标：插件 `DeviceCenterCardController.onDeviceListChanged(List)`；开关开启时在回调前把传入
 * 设备列表截断为前 3 个，原方法继续使用截断后的列表。类或方法缺失时仅记录日志跳过。
 */
class DeviceCenterOneRowHook : BaseHook() {
    override val key: String = KEY

    override fun init() {
        val systemCl = target.classLoader ?: return
        PluginLoader.register(key, systemCl) { pluginCl -> install(pluginCl) }
    }

    private fun install(pluginCl: ClassLoader) {
        val controller = Reflect.findClassIfExists(CARD_CONTROLLER, pluginCl)
        if (controller == null) {
            HookHelper.log("$tag: $CARD_CONTROLLER not found, skip")
            return
        }
        val methods = controller.methodsNamed("onDeviceListChanged").filter {
            it.parameterCount == 1 && List::class.java.isAssignableFrom(it.parameterTypes[0])
        }
        if (methods.isEmpty()) {
            HookHelper.log("$tag: onDeviceListChanged(List) not found, skip")
            return
        }
        methods.forEach { method ->
            method.isAccessible = true
            safeBefore(method, label = "deviceCenterOneRow") { param ->
                if (!HookPrefs.getBoolean(KEY, false)) return@safeBefore
                val devices = param.args.getOrNull(0) as? List<*> ?: return@safeBefore
                val truncated = DeviceCenterOneRowPolicy.truncate(devices) ?: return@safeBefore
                param.setArg(0, truncated)
            }
        }
    }

    companion object {
        const val KEY = "device_center_one_row"

        private const val CARD_CONTROLLER =
            "miui.systemui.controlcenter.panel.main.devicecenter.devices.DeviceCenterCardController"
    }
}
