/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar

import android.view.View
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

internal object BatteryDetailPolicy {
    const val VIS_VISIBLE = 0
    const val VIS_GONE = 8

    const val STYLE_HOLLOW_ICON = 1
    const val STYLE_CLASSIC_ICON = 2

    fun fieldNamesForKey(key: String): List<String> = when (key) {
        StatusBarExtraKeys.BATTERY_HIDE_ICON -> listOf("mBatteryIconView", "mHollowBatteryIconView")
        StatusBarExtraKeys.BATTERY_HIDE_DIGITAL -> listOf("mBatteryPercentView")
        StatusBarExtraKeys.BATTERY_HIDE_PERCENT_MARK -> listOf("mBatteryPercentMarkView")
        StatusBarExtraKeys.BATTERY_HIDE_CHARGE -> listOf("mBatteryChargingView")
        else -> emptyList()
    }

    /** 返回目标 View 应有的可见性（0=VISIBLE、8=GONE），关闭时按原生逻辑精确恢复。 */
    fun visibilityFor(
        key: String,
        enabled: Boolean,
        fieldName: String,
        batteryStyle: Int,
        charging: Boolean,
        addBatteryIsland: Boolean,
    ): Int {
        if (fieldName !in fieldNamesForKey(key)) return VIS_VISIBLE
        if (enabled) return VIS_GONE
        return when (fieldName) {
            "mBatteryIconView" ->
                if (batteryStyle == STYLE_HOLLOW_ICON) VIS_GONE else VIS_VISIBLE

            "mHollowBatteryIconView" ->
                if (batteryStyle == STYLE_HOLLOW_ICON) VIS_VISIBLE else VIS_GONE

            "mBatteryChargingView" ->
                if (charging && (batteryStyle == STYLE_HOLLOW_ICON || batteryStyle == STYLE_CLASSIC_ICON) &&
                    !addBatteryIsland
                ) {
                    VIS_VISIBLE
                } else {
                    VIS_GONE
                }

            else -> VIS_VISIBLE
        }
    }
}

/** 电池区域子部件独立隐藏 Hook：仅读写 View.setVisibility，不改写任何 View 字段。 */
class BatteryDetailHideHook(
    override val key: String,
) : BaseHook() {

    override fun init() {
        val fieldNames = BatteryDetailPolicy.fieldNamesForKey(key)
        require(fieldNames.isNotEmpty()) { "Unsupported battery detail key: $key" }

        val meterClass = findClassOrNull(
            "com.android.systemui.statusbar.views.MiuiBatteryMeterView",
            target.classLoader,
        ) ?: throw IllegalStateException("MiuiBatteryMeterView not found")
        require(View::class.java.isAssignableFrom(meterClass)) { "MiuiBatteryMeterView is not a View" }

        val targetFields: List<Field> = fieldNames.map { name ->
            val f = meterClass.fieldOrNull(name)
                ?: throw IllegalStateException("Battery field not found: $name")
            require(View::class.java.isAssignableFrom(f.type) && !Modifier.isStatic(f.modifiers)) {
                "Battery field is not instance View: $name"
            }
            f
        }
        val styleField = meterClass.requiredIntField("mBatteryStyle")
        val chargingField = meterClass.requiredBooleanField("mCharging")
        val addIslandField = meterClass.requiredBooleanField("mIsAddBatteryIsland")

        val updateChargeMethod = meterClass.methodOrNull("updateChargeAndText")
            ?: throw IllegalStateException("updateChargeAndText not found")
        val styleChangedMethod = meterClass.methodOrNull("onBatteryStyleChanged", Int::class.javaPrimitiveType!!)
            ?: throw IllegalStateException("onBatteryStyleChanged not found")
        val updateAllMethod = meterClass.methodOrNull("updateAll")
            ?: throw IllegalStateException("updateAll not found")
        require(
            updateChargeMethod.returnType == Void.TYPE &&
                styleChangedMethod.returnType == Void.TYPE &&
                updateAllMethod.returnType == Void.TYPE
        ) { "Battery update method return type mismatch" }

        val touchedMeters: MutableSet<View> =
            Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))

        val applyToMeter: (Any?) -> Unit = { self ->
            val meter = self as? View
            if (meter != null && meterClass.isInstance(meter)) {
                val enabled = HookPrefs.getBoolean(key, false)
                val wasTouched = if (enabled) touchedMeters.add(meter) else touchedMeters.remove(meter)
                if (enabled || wasTouched) {
                    val style = styleField.getInt(meter)
                    val charging = chargingField.getBoolean(meter)
                    val island = addIslandField.getBoolean(meter)
                    for (index in targetFields.indices) {
                        val view = targetFields[index].get(meter) as? View
                        if (view != null) {
                            val targetVis = BatteryDetailPolicy.visibilityFor(
                                key = key,
                                enabled = enabled,
                                fieldName = fieldNames[index],
                                batteryStyle = style,
                                charging = charging,
                                addBatteryIsland = island,
                            )
                            if (view.visibility != targetVis) view.visibility = targetVis
                            if (!enabled && targetVis == BatteryDetailPolicy.VIS_VISIBLE) view.alpha = 1f
                        }
                    }
                }
            }
        }

        safeAfter(updateChargeMethod, label = "batteryCharge_${key}") { param ->
            applyToMeter(param.thisObject)
        }
        safeAfter(styleChangedMethod, label = "batteryStyle_${key}") { param ->
            applyToMeter(param.thisObject)
        }
        safeAfter(updateAllMethod, label = "batteryAll_${key}") { param ->
            applyToMeter(param.thisObject)
        }
    }

    private fun Class<*>.requiredIntField(name: String): Field {
        val f = fieldOrNull(name) ?: throw IllegalStateException("Missing int field $name")
        require(f.type == Int::class.javaPrimitiveType && !Modifier.isStatic(f.modifiers)) {
            "Field $name is not instance int"
        }
        return f
    }

    private fun Class<*>.requiredBooleanField(name: String): Field {
        val f = fieldOrNull(name) ?: throw IllegalStateException("Missing boolean field $name")
        require(f.type == Boolean::class.javaPrimitiveType && !Modifier.isStatic(f.modifiers)) {
            "Field $name is not instance boolean"
        }
        return f
    }
}
