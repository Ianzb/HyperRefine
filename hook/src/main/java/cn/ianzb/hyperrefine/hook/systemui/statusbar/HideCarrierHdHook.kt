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
package cn.ianzb.hyperrefine.hook.systemui.statusbar

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.systemui.controlcenter.ControlCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Modifier

/**
 * 锁屏状态栏 / 控制中心运营商旁的 HD / HD+ 标识隐藏。
 *
 * 目标：`ControlCenterCarrierText.updateHDText(boolean, boolean...)`，锁屏与控制中心共用该类，
 * 在回调前把前两个布尔参数（HD / plus）置为 false；开关关闭或参数不足时放行原逻辑。
 * 锚点缺失时抛异常 fail-closed。
 */
class HideCarrierHdHook : BaseHook() {
    override val key: String = ControlCenterExtraKeys.HIDE_CARRIER_HD

    override fun init() {
        val clazz = findClassOrNull(CARRIER_TEXT_CLASS, target.classLoader)
            ?: throw IllegalStateException("$CARRIER_TEXT_CLASS not found")
        val methods = clazz.methodsNamed("updateHDText").filter { method ->
            !Modifier.isStatic(method.modifiers) &&
                method.parameterCount >= 2 &&
                isBooleanish(method.parameterTypes[0]) &&
                isBooleanish(method.parameterTypes[1])
        }
        if (methods.isEmpty()) {
            throw IllegalStateException("$CARRIER_TEXT_CLASS.updateHDText(boolean, boolean...) not found")
        }
        methods.forEach { method ->
            method.isAccessible = true
            safeBefore(method, label = "carrierHideHd") { param ->
                val resolved = CarrierLabelPolicy.resolveHdArgs(
                    HookPrefs.getBoolean(key, false),
                    param.args,
                ) ?: return@safeBefore
                param.setArg(0, resolved.first)
                param.setArg(1, resolved.second)
            }
        }
    }

    private fun isBooleanish(type: Class<*>): Boolean =
        type == Boolean::class.javaPrimitiveType || type == Boolean::class.javaObjectType

    private companion object {
        const val CARRIER_TEXT_CLASS =
            "com.android.systemui.controlcenter.shade.ControlCenterCarrierText"
    }
}
