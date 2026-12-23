/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.securitycenter

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.provider.Settings
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object CarSicknessPolicy {
    const val REMIND_WHILE_DRIVING: Int = 0
    const val REMIND_ALWAYS: Int = 1

    fun resolveSupport(originalSupported: Boolean, hasLinearAccel: Boolean, hasGyroscope: Boolean): Boolean =
        originalSupported || (hasLinearAccel && hasGyroscope)

    fun normalizeRemindTiming(rawTiming: Int): Int =
        if (rawTiming == REMIND_WHILE_DRIVING) REMIND_WHILE_DRIVING else REMIND_ALWAYS

    fun isStaticMethodSignature(
        method: Method?,
        expectedParamTypeNames: List<String>,
        expectedReturnTypeName: String,
    ): Boolean {
        if (method == null || !Modifier.isStatic(method.modifiers)) return false
        if (method.returnType.name != expectedReturnTypeName) return false
        return method.parameterTypes.map { it.name } == expectedParamTypeNames
    }
}

/**
 * 解锁手机管家设置页「晕车缓解」入口与提醒时机下拉框（`CAR_SICKNESS_SETTINGS`）。
 *
 * 当前 ROM `securitycenter` 中工具类被混淆（实测为 `r6.b`），旧键 `is_support_carsick` 不存在，
 * 三个目标方法均硬编码为静态方法：
 * - `support`（当前 `h(Context)Z`）：DexKit 按 `CarSicknessUtils` + `motion_sickness_relief_remind_time`
 *   类字符串、`getDefaultSensor` 调用与传感器常量 10/4 唯一定位。`SecurityFragment` 用它控制晕车缓解
 *   入口 `Preference.setVisible`、搜索 Provider 用它控制搜索入口；原结果为 false 且设备有线性加速度 +
 *   陀螺仪时改判 true（沿用参考语义，无传感器机型不强开）。
 * - `remindSupport`（当前 `i(Context)Z`）：DexKit 按同类声明 + `MotionSicknessReliefSettingsFragment.onCreatePreferences`
 *   调用方（含 `"remind_time_setting"`）唯一定位。原方法当前被硬编码恒 false，`onCreatePreferences`
 *   据此 `removePreference("remind_time_setting")` 移除下拉框；开启时返回 true 保留下拉框并挂监听。
 * - `remindTiming`（当前 `a(Context)I`）：工具类内唯一的静态 `(Context)I` 方法，当前被硬编码恒 1，
 *   但写入方 `m(Context, I)` 正常写 `Settings.System["motion_sickness_relief_remind_time"]`，且
 *   `onPreferenceChange` / 开关 observer / 服务启动 action 均读取 `a`。返回真实设置值并归一为 0/1，
 *   使下拉框显示、持久化、服务启动 action 与通知拦截逻辑一致。
 * 参考中 `addCaller(CarSicknessService)` 在本机无直接调用关系，已按本机 DEX 事实改为唯一签名反射定位。
 * 三项全部解析与签名校验通过后统一挂载，任一失败整体 fail-closed。
 */
class CarSicknessSettingsUnlockHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.CAR_SICKNESS_SETTINGS

    override fun useDexKit(): Boolean = true

    private var supportMethod: Method? = null
    private var remindSupportMethod: Method? = null
    private var remindTimingMethod: Method? = null

    override fun initDexKit(): Boolean {
        val support = requiredMember<Method>("cs_support_method") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass {
                        usingStrings(CLASS_TAG_STRING, REMIND_TIME_SETTING_KEY)
                    }
                    addInvoke(SENSOR_GET_DEFAULT_SENSOR_INVOKE)
                    usingNumbers(Sensor.TYPE_LINEAR_ACCELERATION, Sensor.TYPE_GYROSCOPE)
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramTypes(Context::class.java)
                    paramCount(1)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: support method not unique")
        }
        val utilsClass = support.declaringClass

        val remindSupport = requiredMember<Method>("cs_remind_support_method") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass(utilsClass)
                    addCaller(
                        MethodMatcher()
                            .declaredClass(SETTINGS_FRAGMENT_CLASS)
                            .name("onCreatePreferences")
                            .usingStrings(REMIND_TIME_PREF_KEY)
                    )
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramTypes(Context::class.java)
                    paramCount(1)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: remind support method not unique")
        }

        val remindTiming = utilsClass.declaredMethods.filter { method ->
            Modifier.isStatic(method.modifiers) &&
                method.returnType == Int::class.javaPrimitiveType &&
                method.parameterTypes.contentEquals(arrayOf(Context::class.java))
        }.singleOrNull() ?: throw IllegalStateException("$tag: remind timing reader not unique")

        supportMethod = support
        remindSupportMethod = remindSupport
        remindTimingMethod = remindTiming
        return true
    }

    override fun init() {
        val support = supportMethod ?: throw IllegalStateException("$tag: supportMethod unresolved")
        val remindSupport = remindSupportMethod ?: throw IllegalStateException("$tag: remindSupportMethod unresolved")
        val remindTiming = remindTimingMethod ?: throw IllegalStateException("$tag: remindTimingMethod unresolved")

        val contextParams = listOf("android.content.Context")
        check(CarSicknessPolicy.isStaticMethodSignature(support, contextParams, "boolean"))
        check(CarSicknessPolicy.isStaticMethodSignature(remindSupport, contextParams, "boolean"))
        check(CarSicknessPolicy.isStaticMethodSignature(remindTiming, contextParams, "int"))

        safeAfter(support, "$tag.support") { param ->
            val original = param.result as? Boolean ?: false
            if (original) return@safeAfter
            val context = param.args.getOrNull(0) as? Context ?: return@safeAfter
            val hasAccel = hasDefaultSensor(context, Sensor.TYPE_LINEAR_ACCELERATION)
            val hasGyro = hasDefaultSensor(context, Sensor.TYPE_GYROSCOPE)
            param.result = CarSicknessPolicy.resolveSupport(original, hasAccel, hasGyro)
        }

        safeBefore(remindSupport, "$tag.remindSupport") { param ->
            param.setResultValue(true)
        }

        safeAfter(remindTiming, "$tag.remindTiming") { param ->
            val context = param.args.getOrNull(0) as? Context ?: return@safeAfter
            val raw = try {
                Settings.System.getInt(
                    context.contentResolver,
                    REMIND_TIME_SETTING_KEY,
                    CarSicknessPolicy.REMIND_ALWAYS,
                )
            } catch (_: Throwable) {
                CarSicknessPolicy.REMIND_ALWAYS
            }
            param.result = CarSicknessPolicy.normalizeRemindTiming(raw)
        }
    }

    private fun hasDefaultSensor(context: Context, sensorType: Int): Boolean {
        return try {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return false
            sm.getDefaultSensor(sensorType) != null
        } catch (_: Throwable) {
            false
        }
    }

    companion object {
        private const val CLASS_TAG_STRING = "CarSicknessUtils"
        private const val REMIND_TIME_SETTING_KEY = "motion_sickness_relief_remind_time"
        private const val REMIND_TIME_PREF_KEY = "remind_time_setting"
        private const val SETTINGS_FRAGMENT_CLASS =
            "com.miui.carsickness.ui.CarSicknessReliefSettingsActivity\$MotionSicknessReliefSettingsFragment"
        private const val SENSOR_GET_DEFAULT_SENSOR_INVOKE =
            "Landroid/hardware/SensorManager;->getDefaultSensor(I)Landroid/hardware/Sensor;"
    }
}
