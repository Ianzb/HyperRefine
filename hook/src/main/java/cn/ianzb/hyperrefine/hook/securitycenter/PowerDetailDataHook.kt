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

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys as SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method

/** 详细耗电数据判定方法返回值纯策略。 */
internal object PowerDetailPolicy {
    fun isZeroArgBoolean(returnType: Class<*>, paramCount: Int): Boolean =
        returnType == Boolean::class.javaPrimitiveType && paramCount == 0

    /**
     * 参考 `ScreenUsedTime`：`method1`（`ishtar`/`nuwa`/`fuxi` 机型集合判断 `o()`）返回 true，
     * 其余同组方法（`n()`、`p()`）返回 false。
     * 字节码依据：`f.p()==true` 时 `r(List, List)` 仅保留白名单包名集合中的应用；
     * `f.p()==false` 关闭白名单过滤以显示全部应用耗电；`f.o()==true` 跳过合并的 uid=1000 聚合条目。
     */
    fun resultForMethod(isMethod1: Boolean, showSystem: Boolean = false): Boolean =
        isMethod1 && !showSystem

    fun isSameMethod(a: Method, b: Method?): Boolean =
        b != null && a.declaringClass == b.declaringClass && a.name == b.name
}

/**
 * 显示详细耗电数据（参考 `ScreenUsedTime`）。
 *
 * 当前 13.8.0 DEX 核实：`com.miui.powercenter.legacypowerrank.f`（日志含
 * `"not support screenPowerSplit"`、`"PowerRankHelperHolder"`）中 0 参 boolean 方法为
 * `n()`（私有 static）、`o()`（私有 static）、`p()`（公有 static）。
 */
class PowerDetailDataHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.POWER_DETAIL_DATA

    override fun useDexKit(): Boolean = true

    private var method1: Method? = null
    private var method2: List<Method> = emptyList()

    override fun initDexKit(): Boolean {
        val methods = optionalMemberList<Method>("screen_time_methods") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass {
                        usingEqStrings("not support screenPowerSplit", "PowerRankHelperHolder")
                    }
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramCount(0)
                }
            }
        }.filter {
            PowerDetailPolicy.isZeroArgBoolean(it.returnType, it.parameterCount)
        }
        if (methods.isEmpty()) return false

        val candidate1 = optionalMemberList<Method>("screen_time_method1") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("ishtar", "nuwa", "fuxi")
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramCount(0)
                }
            }
        }.filter {
            PowerDetailPolicy.isZeroArgBoolean(it.returnType, it.parameterCount)
        }.singleOrNull()

        method2 = methods
        method1 = candidate1
        return true
    }

    override fun init() {
        if (method2.isEmpty()) throw IllegalStateException("$tag: screen detail methods empty")
        for (method in method2) {
            check(PowerDetailPolicy.isZeroArgBoolean(method.returnType, method.parameterCount)) {
                "$tag: non-boolean method matched"
            }
            val value = PowerDetailPolicy.isSameMethod(method, method1)
            safeBefore(method, label = "power_detail_${method.name}") { param ->
                param.setResultValue(
                    PowerDetailPolicy.resultForMethod(
                        value,
                        cn.ianzb.hyperrefine.hook.prefs.HookPrefs.getBoolean(
                            SecurityCenterExtraKeys.POWER_DETAIL_SHOW_SYSTEM,
                            false,
                        ),
                    ),
                )
            }
        }
    }
}
