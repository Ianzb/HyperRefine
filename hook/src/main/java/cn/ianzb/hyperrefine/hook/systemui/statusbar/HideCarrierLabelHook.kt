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

import android.content.res.Resources
import android.view.View
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.systemui.controlcenter.ControlCenterExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.lockscreen.LockScreenExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 锁屏 / 控制中心运营商名称隐藏（SIM1 / SIM2 分位置开关）。
 *
 * 目标：`ControlCenterCarrierText$mCarrierTextCallback$1.onCarrierTextChanged(int, String, int)`。
 * 回调持有对应 `ControlCenterCarrierText`（`this$0` 字段），该视图由布局构造时按头部位置
 * 写入公开字段 `isKeyguardLayout`；回调前按位置、视图资源 id 与实时开关清空传入文本
 *（第二个参数置为空字符串）。核心锚点缺失时 fail-closed 抛异常。
 */
class HideCarrierLabelHook : BaseHook() {

    override val key: String = LockScreenExtraKeys.HIDE_CARRIER_SIM1
    override val keys: List<String> = listOf(
        LockScreenExtraKeys.HIDE_CARRIER_SIM1,
        LockScreenExtraKeys.HIDE_CARRIER_SIM2,
        ControlCenterExtraKeys.HIDE_CARRIER_SIM1,
        ControlCenterExtraKeys.HIDE_CARRIER_SIM2,
    )

    @Volatile
    private var cachedIds: Pair<Int, Int>? = null

    override fun init() {
        val loader = target.classLoader
        val carrierClass = findClassOrNull(CARRIER_CLASS, loader)
            ?: throw IllegalStateException("$CARRIER_CLASS not found")
        if (!View::class.java.isAssignableFrom(carrierClass)) {
            throw IllegalStateException("$CARRIER_CLASS is not a View")
        }
        val isKeyguardLayoutField = carrierClass.fieldOrNull(KEYGUARD_LAYOUT_FIELD)
            ?: throw IllegalStateException("$CARRIER_CLASS.$KEYGUARD_LAYOUT_FIELD not found")
        if (Modifier.isStatic(isKeyguardLayoutField.modifiers) ||
            isKeyguardLayoutField.type != Boolean::class.javaPrimitiveType
        ) {
            throw IllegalStateException("$CARRIER_CLASS.$KEYGUARD_LAYOUT_FIELD is not an instance boolean")
        }

        val callbackClass = findClassOrNull(CALLBACK_CLASS, loader)
            ?: throw IllegalStateException("$CALLBACK_CLASS not found")
        val carrierField = findCarrierField(callbackClass, carrierClass)
        val callbackMethod = findCallbackMethod(callbackClass)

        callbackMethod.isAccessible = true
        safeBefore(callbackMethod, label = "carrierTextChanged") { param ->
            val callback = param.thisObject ?: return@safeBefore
            val carrier = carrierField.get(callback) as? View ?: return@safeBefore
            val position = CarrierLabelPolicy.resolvePosition(
                isKeyguardLayoutField.getBoolean(carrier),
            )
            val packageName = carrier.context?.packageName ?: SYSTEMUI_PACKAGE
            val ids = cachedIds ?: resolveIds(carrier.resources, packageName).also { resolved ->
                if (resolved.first != 0 && resolved.second != 0) cachedIds = resolved
            }
            if (ids.first == 0 && ids.second == 0) return@safeBefore
            val shouldClear = CarrierLabelPolicy.shouldClearText(
                position = position,
                viewId = carrier.id,
                sim1Id = ids.first,
                sim2Id = ids.second,
                lockscreenSim1 = HookPrefs.getBoolean(LockScreenExtraKeys.HIDE_CARRIER_SIM1, false),
                lockscreenSim2 = HookPrefs.getBoolean(LockScreenExtraKeys.HIDE_CARRIER_SIM2, false),
                ccSim1 = HookPrefs.getBoolean(ControlCenterExtraKeys.HIDE_CARRIER_SIM1, false),
                ccSim2 = HookPrefs.getBoolean(ControlCenterExtraKeys.HIDE_CARRIER_SIM2, false),
            )
            if (shouldClear) {
                param.setArg(1, "")
            }
        }
    }

    private fun findCarrierField(callbackClass: Class<*>, carrierClass: Class<*>): Field {
        var current: Class<*>? = callbackClass
        while (current != null && current != Any::class.java) {
            val fields = try {
                current.declaredFields
            } catch (_: Throwable) {
                emptyArray<Field>()
            }
            val matched = fields.firstOrNull { field ->
                !Modifier.isStatic(field.modifiers) &&
                    carrierClass.isAssignableFrom(field.type)
            }
            if (matched != null) {
                matched.isAccessible = true
                return matched
            }
            current = current.superclass
        }
        throw IllegalStateException("$CALLBACK_CLASS carrier field not found")
    }

    private fun findCallbackMethod(callbackClass: Class<*>): Method {
        val method = callbackClass.methodsNamed("onCarrierTextChanged") { candidate ->
            !Modifier.isStatic(candidate.modifiers) &&
                !candidate.isBridge &&
                !candidate.isSynthetic &&
                candidate.returnType == Void.TYPE &&
                candidate.parameterCount >= 2 &&
                candidate.parameterTypes[1] == String::class.java
        }.firstOrNull()
        return method
            ?: throw IllegalStateException("$CALLBACK_CLASS.onCarrierTextChanged(int, String, ...) not found")
    }

    private fun resolveIds(resources: Resources, packageName: String): Pair<Int, Int> {
        fun find(name: String): Int {
            val primary = resources.getIdentifier(name, "id", SYSTEMUI_PACKAGE)
            if (primary != 0) return primary
            if (packageName.isEmpty() || packageName == SYSTEMUI_PACKAGE) return 0
            return resources.getIdentifier(name, "id", packageName)
        }
        return find(CARRIER_VIEW_ID) to find(CARRIER_SECOND_VIEW_ID)
    }

    private companion object {
        const val SYSTEMUI_PACKAGE = "com.android.systemui"
        const val CARRIER_CLASS =
            "com.android.systemui.controlcenter.shade.ControlCenterCarrierText"
        const val CALLBACK_CLASS =
            "com.android.systemui.controlcenter.shade.ControlCenterCarrierText\$mCarrierTextCallback\$1"
        const val KEYGUARD_LAYOUT_FIELD = "isKeyguardLayout"
        const val CARRIER_VIEW_ID = "normal_control_center_carrier_view"
        const val CARRIER_SECOND_VIEW_ID = "normal_control_center_carrier_second_view"
    }
}
