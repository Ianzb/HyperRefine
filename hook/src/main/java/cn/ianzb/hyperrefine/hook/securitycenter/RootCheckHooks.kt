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
import java.lang.reflect.Modifier

/** Root / 环境检测关闭返回值与签名纯判定。 */
internal object RootCheckPolicy {
    const val DISABLED_CHECK_RESULT = false

    fun isZeroArgBoolean(returnType: Class<*>, paramTypes: Array<Class<*>>): Boolean =
        returnType == Boolean::class.javaPrimitiveType && paramTypes.isEmpty()

    fun isCheckMethod(returnType: Class<*>, paramTypes: Array<Class<*>>, modifiers: Int): Boolean =
        !Modifier.isAbstract(modifiers) && isZeroArgBoolean(returnType, paramTypes)
}

/**
 * 关闭支付安全环境检查中的 Root 检测分支（`DisableRootCheck`）。
 *
 * 当前 13.8.0 DEX 字节码方向核实：
 * - `"key_check_item_root"` 精确布尔 0 参读取方法唯一为 `Lv4/l;->o()Z`；
 * - 调用方 `Lv4/k.l`（日志 tag `"PaySafetyCheckManager"`）执行 `if (l.o() && k.f())`
 *   才回调风险 `c(2)` 并输出 `"background scan : root risk !"`；`l.o()` 返回 false 时
 *   经 `if-eqz` 跳过 Root 风险分支。故返回 false（不是盲目取反）。
 */
class RootCheckDisableHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.SC_ROOT_CHECK_DISABLE

    override fun useDexKit(): Boolean = true

    private var checkSwitchMethod: Method? = null

    override fun initDexKit(): Boolean {
        val method = optionalMemberList<Method>("root_check_switch") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("key_check_item_root")
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramCount(0)
                }
            }
        }.filter {
            RootCheckPolicy.isCheckMethod(it.returnType, it.parameterTypes, it.modifiers)
        }.singleOrNull() ?: return false
        checkSwitchMethod = method
        return true
    }

    override fun init() {
        val method = checkSwitchMethod
            ?: throw IllegalStateException("$tag: root check switch method unresolved")
        check(RootCheckPolicy.isCheckMethod(method.returnType, method.parameterTypes, method.modifiers))
        safeBefore(method, label = "sc_root_check_disable") { param ->
            param.setResultValue(RootCheckPolicy.DISABLED_CHECK_RESULT)
        }
    }
}

/**
 * 关闭体检 / 急救箱 / 支付安全检查中的 `su` 环境检测项（`DisableRootedCheck` 核心 root 分支）。
 *
 * 当前 13.8.0 DEX 核实：`"/system/bin/"` 精确相等字符串 + 0 参 boolean 共唯一命中 4 个方法，
 * 全部已逐一反汇编确认为 `new File(dir, "su").exists()` 的 Root 二进制存在性检查：
 * `PermissionRootModel.checkSystemRoot`、`firstaidkit SystemRootModel.checkSystemRoot`、
 * `Lv4/k.f()`（PaySafety root 分支）与 `antivirus r0.f()`。它们的 `true` 在 `scan()` 中置
 * `AbsModel.State.DANGER`，返回 `false` 时走 `State.SAFE` 且不报 Root 风险。
 * 参考另一半按混淆字段名改 xsof 内部请求 Map 的代码在当前版本结构不符，不挂载。
 */
class RootedEnvCheckDisableHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.SC_ROOTED_ENV_CHECK_DISABLE

    override fun useDexKit(): Boolean = true

    private var checkMethods: List<Method> = emptyList()

    override fun initDexKit(): Boolean {
        val methods = optionalMemberList<Method>("su_path_checks") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("/system/bin/")
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramCount(0)
                }
            }
        }.filter {
            RootCheckPolicy.isCheckMethod(it.returnType, it.parameterTypes, it.modifiers)
        }
        if (methods.isEmpty()) return false
        checkMethods = methods
        return true
    }

    override fun init() {
        if (checkMethods.isEmpty()) throw IllegalStateException("$tag: su check methods empty")
        for (method in checkMethods) {
            check(RootCheckPolicy.isCheckMethod(method.returnType, method.parameterTypes, method.modifiers)) {
                "$tag: invalid su check method signature"
            }
        }
        for (method in checkMethods) {
            safeBefore(
                method,
                label = "sc_rooted_env_${method.declaringClass.name}_${method.name}",
            ) { param ->
                param.setResultValue(RootCheckPolicy.DISABLED_CHECK_RESULT)
            }
        }
    }
}
