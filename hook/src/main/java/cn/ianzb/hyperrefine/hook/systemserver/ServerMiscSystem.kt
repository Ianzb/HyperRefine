/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemserver

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Modifier

/**
 * 隐藏流量加速 Toast（合并 相关功能 与 相关功能 同一键 LINK_TURBO_TOAST_HIDE；参考 LinkTurboToast）。
 * `com.xiaomi.NetworkBoost.slaservice.SLAToast` 位于 miui-services，由 system_server 类加载器加载。
 * 仅当入参为 true（显示「正在使用流量加速」提示）时改为 false，不误改关闭状态调用。
 */
class LinkTurboToastHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.LINK_TURBO_TOAST_HIDE

    override fun init() {
        val clazz = findClassOrNull("com.xiaomi.NetworkBoost.slaservice.SLAToast", target.classLoader)
            ?: throw ClassNotFoundException("com.xiaomi.NetworkBoost.slaservice.SLAToast")
        val methods = clazz.methodsNamed("setLinkTurboStatus") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.returnType == java.lang.Void.TYPE &&
                m.parameterTypes.size == 1 &&
                m.parameterTypes[0] == Boolean::class.javaPrimitiveType
        }
        if (methods.isEmpty()) {
            throw IllegalStateException("$tag: setLinkTurboStatus(boolean)V not found")
        }
        for (m in methods) {
            safeBefore(m, label = "${tag}_setLinkTurboStatus") { param ->
                if (param.args.getOrNull(0) == true) {
                    param.setArg(0, false)
                }
            }
        }
    }
}

/** 禁用 72 小时锁屏密码强验证定时调度（参考 DisablePinVerifyPer72h）。 */
class Disable72hPinVerifyHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.DISABLE_72H_PIN_VERIFY

    override fun init() {
        val clazz = findClassOrNull("com.android.server.locksettings.LockSettingsStrongAuth", target.classLoader)
            ?: throw ClassNotFoundException("com.android.server.locksettings.LockSettingsStrongAuth")
        val methods = clazz.methodsNamed("rescheduleStrongAuthTimeoutAlarm") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.returnType == java.lang.Void.TYPE &&
                m.parameterTypes.size == 2 &&
                m.parameterTypes[0] == Long::class.javaPrimitiveType &&
                m.parameterTypes[1] == Int::class.javaPrimitiveType
        }
        if (methods.isEmpty()) {
            throw IllegalStateException("$tag: rescheduleStrongAuthTimeoutAlarm(J, I)V not found")
        }
        for (m in methods) {
            safeBefore(m, label = "${tag}_rescheduleStrongAuthTimeoutAlarm") { param ->
                param.setResultValue(null)
            }
        }
    }
}

/** system_server 其它独立系统开关（流量加速 Toast、72h 密码强验证）。 */
class ServerMiscExtraLoad : BaseLoad() {
    override val targetPackages: List<String> = listOf("system")

    override fun onPackageLoaded(target: PackageTarget) {
        if (!target.isSystemServer) return
        if (HookPrefs.getBoolean(SystemServerExtraKeys.LINK_TURBO_TOAST_HIDE, false)) {
            initHook(LinkTurboToastHook(), true)
        }
        if (HookPrefs.getBoolean(SystemServerExtraKeys.DISABLE_72H_PIN_VERIFY, false)) {
            initHook(Disable72hPinVerifyHook(), true)
        }
    }
}
