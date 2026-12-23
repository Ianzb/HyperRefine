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

/**
 * 禁止妙享省电：参考 `PowerSaver` 拦截 `hang_up_enable` 广播接收器回调 `HangUpChangeReceiver` 的处理方法，
 * 阻止妙享投屏挂起/恢复广播触发省电模式切换。
 * 经 dexdump 核实当前 13.8.0 命中方法签名为 `(String, Intent, Context)V`（void 返回），
 * 参考 `param.setResult(null)` 在 void 方法上的语义即跳过执行（`setResultValue(null)` 短路原方法）；
 * 若未来版本变为 boolean 判定则返回 false，其余返回类型 fail-closed 不挂载。
 */
class MisharePowerSaveBlockHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.MISHARE_POWER_SAVE_BLOCK

    override fun useDexKit(): Boolean = true

    private var hangUpHandlerMethod: Method? = null

    override fun initDexKit(): Boolean {
        hangUpHandlerMethod = optionalMember<Method>("mishare_hang_up_receiver_handler") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass {
                        usingStrings(HANG_UP_KEY)
                    }
                    usingStrings(HANG_UP_KEY)
                    paramTypes("java.lang.String", "android.content.Intent", "android.content.Context")
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: hang_up handler not unique")
        }?.takeIf { method ->
            !Modifier.isAbstract(method.modifiers) &&
                SignaturePolicy.voidOrBooleanSkipAction(
                    isVoid = method.returnType == Void.TYPE,
                    isBoolean = method.returnType == Boolean::class.javaPrimitiveType,
                ) != SignaturePolicy.VoidBooleanAction.DO_NOT_HOOK
        }
        return hangUpHandlerMethod != null
    }

    override fun init() {
        val method = hangUpHandlerMethod ?: throw IllegalStateException("$tag: hang_up method missing")
        when (
            SignaturePolicy.voidOrBooleanSkipAction(
                isVoid = method.returnType == Void.TYPE,
                isBoolean = method.returnType == Boolean::class.javaPrimitiveType,
            )
        ) {
            SignaturePolicy.VoidBooleanAction.SKIP_VOID -> {
                safeBefore(method, "mishare_hang_up_skip") { param -> param.setResultValue(null) }
            }
            SignaturePolicy.VoidBooleanAction.RETURN_FALSE -> {
                safeBefore(method, "mishare_hang_up_false") { param -> param.setResultValue(false) }
            }
            SignaturePolicy.VoidBooleanAction.DO_NOT_HOOK -> {
                throw IllegalStateException("$tag: unsupported hang_up return type ${method.returnType.name}")
            }
        }
    }

    companion object {
        private const val HANG_UP_KEY = "hang_up_enable"
    }
}
