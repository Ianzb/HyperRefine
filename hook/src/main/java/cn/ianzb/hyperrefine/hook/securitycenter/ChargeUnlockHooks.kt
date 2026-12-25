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
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys as SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 充电与省电解锁各分支的纯签名/数值判定。 */
internal object ChargeUnlockPolicy {
    fun isVoidMethodWithParams(
        returnType: Class<*>,
        paramTypes: Array<Class<*>>,
        expectedTypes: Array<Class<*>>,
    ): Boolean = returnType == Void.TYPE && paramTypes.contentEquals(expectedTypes)

    fun isPrivateVoidMethodWithParams(
        returnType: Class<*>,
        modifiers: Int,
        paramTypes: Array<Class<*>>,
        expectedTypes: Array<Class<*>>,
    ): Boolean =
        Modifier.isPrivate(modifiers) &&
            isVoidMethodWithParams(returnType, paramTypes, expectedTypes)

    fun isZeroArgBoolean(returnType: Class<*>, paramTypes: Array<Class<*>>): Boolean =
        returnType == Boolean::class.javaPrimitiveType && paramTypes.isEmpty()

    fun isContextArgBoolean(
        returnType: Class<*>,
        paramTypes: Array<Class<*>>,
        contextClass: Class<*>,
    ): Boolean =
        returnType == Boolean::class.javaPrimitiveType &&
            paramTypes.contentEquals(arrayOf(contextClass))

    fun isSmartChargeTarget(
        declaringClassName: String,
        returnType: Class<*>,
        paramTypes: Array<Class<*>>,
    ): Boolean =
        returnType == Boolean::class.javaPrimitiveType &&
            paramTypes.all { it == Int::class.javaPrimitiveType } &&
            !declaringClassName.startsWith("com.miui.gamebooster.")

    fun isBooleanArgVoidSetter(returnType: Class<*>, paramTypes: Array<Class<*>>): Boolean =
        returnType == Void.TYPE &&
            paramTypes.contentEquals(arrayOf(Boolean::class.javaPrimitiveType!!))

    enum class WirelessTipMode { VOID_BOOLEAN_ARG, RETURN_TRUE }

    /** 极速无线充提示锚点兼容布尔 setter 与直接返回 true 两种形式，其余签名忽略。 */
    fun wirelessTipMode(returnType: Class<*>, paramTypes: Array<Class<*>>): WirelessTipMode? = when {
        returnType == Void.TYPE &&
            paramTypes.contentEquals(arrayOf(Boolean::class.javaPrimitiveType!!)) ->
            WirelessTipMode.VOID_BOOLEAN_ARG

        returnType == Boolean::class.javaPrimitiveType ||
            returnType == Boolean::class.javaObjectType -> WirelessTipMode.RETURN_TRUE

        else -> null
    }

    /** 进入省电模式写入 60Hz 锁帧时跳过；离开时恢复原高刷新率（>60）不拦截。 */
    fun shouldSkipRefreshWrite(fps: Int?): Boolean = fps != null && fps <= 60
}

/** 解锁低温超级续航（`low_temperature_extreme_endurance_support` 读取返回 true）。 */
class BatteryLowTempEnduranceHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.BATTERY_LOW_TEMP_ENDURANCE

    override fun useDexKit(): Boolean = true

    private var targetMethod: Method? = null

    override fun initDexKit(): Boolean {
        val method = optionalMemberList<Method>("low_temp_support") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("low_temperature_extreme_endurance_support")
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramCount(1)
                    paramTypes("android.content.Context")
                }
            }
        }.filter {
            ChargeUnlockPolicy.isContextArgBoolean(
                it.returnType,
                it.parameterTypes,
                Context::class.java,
            )
        }.singleOrNull() ?: return false
        targetMethod = method
        return true
    }

    override fun init() {
        val method = targetMethod
            ?: throw IllegalStateException("$tag: low temp support method unresolved")
        check(
            ChargeUnlockPolicy.isContextArgBoolean(
                method.returnType,
                method.parameterTypes,
                Context::class.java,
            ),
        )
        safeBefore(method, label = "low_temp_endurance") { param ->
            param.setResultValue(true)
        }
    }
}

/**
 * 补全智能充电 / 电池保护子功能。
 *
 * 当前 13.8.0 DEX 中 `"persist.vendor.smartchg"` 布尔判定方法包含多个位掩码分支，
 * 仅保留参数全部为 `int`（0 参或 1 个掩码 int）的充电相关方法，排除
 * `com.miui.gamebooster.*` 下游戏加速开关方法，避免改变游戏加速位开关状态。
 */
class BatterySmartChargeUnlockHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.BATTERY_SMART_CHARGE_UNLOCK

    override fun useDexKit(): Boolean = true

    private var methods: List<Method> = emptyList()

    override fun initDexKit(): Boolean {
        val resolved = optionalMemberList<Method>("smart_charge_flags") { bridge ->
            bridge.findMethod {
                matcher {
                    usingStrings("persist.vendor.smartchg")
                    returnType(Boolean::class.javaPrimitiveType!!)
                }
            }
        }.filter {
            ChargeUnlockPolicy.isSmartChargeTarget(
                it.declaringClass.name,
                it.returnType,
                it.parameterTypes,
            )
        }
        if (resolved.isEmpty()) return false
        methods = resolved
        return true
    }

    override fun init() {
        if (methods.isEmpty()) throw IllegalStateException("$tag: smart charge methods empty")
        for (method in methods) {
            check(
                ChargeUnlockPolicy.isSmartChargeTarget(
                    method.declaringClass.name,
                    method.returnType,
                    method.parameterTypes,
                ),
            ) { "$tag: unexpected smart charge method" }
            safeBefore(
                method,
                label = "smart_charge_${method.declaringClass.name}_${method.name}",
            ) { param ->
                param.setResultValue(true)
            }
        }
    }
}

/** 解锁极速无线充电模式（属性支持返回 true，同时向官方提示 setter 传入 true）。 */
class BatterySuperWirelessHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.BATTERY_SUPER_WIRELESS

    override fun useDexKit(): Boolean = true

    private var propMethod: Method? = null
    private var tipMethod: Method? = null
    private var tipMode: ChargeUnlockPolicy.WirelessTipMode? = null

    override fun initDexKit(): Boolean {
        val prop = optionalMemberList<Method>("super_wls_prop") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("persist.vendor.tx.speed.control")
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramCount(0)
                }
            }
        }.filter {
            ChargeUnlockPolicy.isZeroArgBoolean(it.returnType, it.parameterTypes)
        }.singleOrNull()

        val tipCandidates = optionalMemberList<Method>("super_wls_tip") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("key_is_connected_super_wls_tx")
                }
            }
        }.filter {
            ChargeUnlockPolicy.wirelessTipMode(it.returnType, it.parameterTypes) != null
        }
        val tip = tipCandidates.singleOrNull()
            ?: prop?.let { property ->
                tipCandidates.filter { it.declaringClass == property.declaringClass }.singleOrNull()
            }

        propMethod = prop
        tipMethod = tip
        tipMode = tip?.let { ChargeUnlockPolicy.wirelessTipMode(it.returnType, it.parameterTypes) }
        if (prop == null) HookHelper.log("$tag: super wireless property anchor unavailable")
        if (tip == null) HookHelper.log("$tag: super wireless tip anchor unavailable")
        return prop != null || tip != null
    }

    override fun init() {
        val prop = propMethod
        val tip = tipMethod
        val mode = tipMode
        if (prop == null && tip == null) {
            throw IllegalStateException("$tag: wireless charge anchors unresolved")
        }

        if (prop != null) {
            check(ChargeUnlockPolicy.isZeroArgBoolean(prop.returnType, prop.parameterTypes))
            safeBefore(prop, label = "super_wls_prop") { param ->
                param.setResultValue(true)
            }
        }
        if (tip != null && mode != null) {
            when (mode) {
                ChargeUnlockPolicy.WirelessTipMode.VOID_BOOLEAN_ARG -> {
                    check(ChargeUnlockPolicy.isBooleanArgVoidSetter(tip.returnType, tip.parameterTypes))
                    // 参考误把 void 当装箱 Void 导致返回 true；这里向 void(boolean) setter 明确写入参数 true。
                    safeBefore(tip, label = "super_wls_tip") { param ->
                        param.setArg(0, true)
                    }
                }

                ChargeUnlockPolicy.WirelessTipMode.RETURN_TRUE -> {
                    safeBefore(tip, label = "super_wls_tip") { param ->
                        param.setResultValue(true)
                    }
                }
            }
        }
    }
}

/**
 * 省电模式下保留触感振动。
 *
 * 字节码核实 `Lmh/f;`（实现 `Lmh/g`）的 `b(Context)V` 在开启省电模式时把
 * `haptic_feedback_enabled` 写 0 并暂存原值到 `power_center_haptic_feed_back_mode`；
 * `a(Context)V` 负责退出省电时恢复原值。此处只跳过写 0 的方法（以数值 `1` 结构特征
 * 区分于恢复方法 `a`，离线唯一命中 `Lmh/f.b`），保留恢复方法不破坏后续状态恢复。
 */
class BatterySaverHapticHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.BATTERY_SAVER_HAPTIC

    override fun useDexKit(): Boolean = true

    private var disableMethod: Method? = null

    override fun initDexKit(): Boolean {
        val method = optionalMemberList<Method>("haptic_disable") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings(
                        "power_center_haptic_feed_back_mode",
                        "haptic_feedback_enabled",
                    )
                    usingNumbers(1)
                    returnType(Void.TYPE)
                    paramCount(1)
                    paramTypes("android.content.Context")
                }
            }
        }.filter {
            ChargeUnlockPolicy.isVoidMethodWithParams(
                it.returnType,
                it.parameterTypes,
                arrayOf(Context::class.java),
            )
        }.singleOrNull() ?: return false
        disableMethod = method
        return true
    }

    override fun init() {
        val method = disableMethod
            ?: throw IllegalStateException("$tag: haptic disable method unresolved")
        check(
            ChargeUnlockPolicy.isVoidMethodWithParams(
                method.returnType,
                method.parameterTypes,
                arrayOf(Context::class.java),
            ),
        )
        safeBefore(method, label = "battery_saver_haptic") { param ->
            param.setResultValue(null)
        }
    }
}

/** 省电模式锁定当前帧率（跳过进入省电模式时写入 <=60Hz 的刷新率）。 */
class BatterySaverLockFpsHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.BATTERY_SAVER_LOCK_FPS

    override fun useDexKit(): Boolean = true

    private var writeFpsMethod: Method? = null

    override fun initDexKit(): Boolean {
        val method = optionalMemberList<Method>("lock_fps_write") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("user_refresh_rate", "miui_refresh_rate")
                    returnType(Void.TYPE)
                    paramCount(2)
                    paramTypes("android.content.Context", "int")
                }
            }
        }.filter {
            ChargeUnlockPolicy.isPrivateVoidMethodWithParams(
                it.returnType,
                it.modifiers,
                it.parameterTypes,
                arrayOf(Context::class.java, Int::class.javaPrimitiveType!!),
            )
        }.singleOrNull() ?: return false
        writeFpsMethod = method
        return true
    }

    override fun init() {
        val method = writeFpsMethod
            ?: throw IllegalStateException("$tag: fps write method unresolved")
        check(
            ChargeUnlockPolicy.isPrivateVoidMethodWithParams(
                method.returnType,
                method.modifiers,
                method.parameterTypes,
                arrayOf(Context::class.java, Int::class.javaPrimitiveType!!),
            ),
        )
        safeBefore(method, label = "battery_saver_lock_fps") { param ->
            val fps = param.args.getOrNull(1) as? Int
            if (ChargeUnlockPolicy.shouldSkipRefreshWrite(fps)) {
                param.setResultValue(null)
            }
        }
    }
}
