/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) 2026 HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package cn.ianzb.hyperrefine.hook.powerkeeper

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

class GmsBackgroundRunningHook : BaseHook() {

    override val key: String get() = PowerKeeperKeys.GMS_BG_RUNNING

    private val callbackFailureLogged = AtomicBoolean(false)

    override fun init() {
        val loader = target.classLoader
        var mounted = 0
        runCatching {
            val clazz = findClassOrNull(GMS_OBSERVER_CLASS, loader)
                ?: throw IllegalStateException("$tag: $GMS_OBSERVER_CLASS not found")
            val method = clazz.methodsNamed("updateFrameworkGmsNetStatus")
                .firstOrNull { it.parameterCount == 1 && it.parameterTypes[0] == Boolean::class.javaPrimitiveType }
                ?: throw NoSuchMethodException("$tag: updateFrameworkGmsNetStatus not found")
            check(!Modifier.isAbstract(method.modifiers) && !Modifier.isNative(method.modifiers)) {
                "$tag: updateFrameworkGmsNetStatus not hookable"
            }
            method.isAccessible = true
            HookHelper.hookBefore(method) { param ->
                try {
                    if (param.args.isNotEmpty()) {
                        param.setArg(0, false)
                    }
                } catch (t: Throwable) {
                    if (callbackFailureLogged.compareAndSet(false, true)) {
                        HookHelper.log("$tag: updateFrameworkGmsNetStatus hook failed", t)
                    }
                }
            }
            mounted++
        }.onFailure { HookHelper.log("$tag: GmsObserver hook failed", it) }

        runCatching {
            val clazz = findClassOrNull(SIMPLE_SETTINGS_MISC_CLASS, loader)
                ?: throw IllegalStateException("$tag: $SIMPLE_SETTINGS_MISC_CLASS not found")
            val method = clazz.methodsNamed("getBoolean")
                .firstOrNull { it.parameterCount == 3 }
                ?: throw NoSuchMethodException("$tag: SimpleSettings.Misc.getBoolean not found")
            check(
                !Modifier.isAbstract(method.modifiers) &&
                    !Modifier.isNative(method.modifiers) &&
                    method.parameterTypes[1] == String::class.java &&
                    method.returnType == Boolean::class.javaPrimitiveType
            ) { "$tag: unexpected getBoolean signature" }
            method.isAccessible = true
            HookHelper.hookBefore(method) { param ->
                try {
                    if (param.args.getOrNull(1) == "gms_control") {
                        param.setResultValue(false)
                    }
                } catch (t: Throwable) {
                    if (callbackFailureLogged.compareAndSet(false, true)) {
                        HookHelper.log("$tag: getBoolean hook failed", t)
                    }
                }
            }
            mounted++
        }.onFailure { HookHelper.log("$tag: SimpleSettings hook failed", it) }

        if (mounted == 0) {
            throw IllegalStateException("$tag: no GMS background running anchor mounted")
        }
    }

    private companion object {
        const val GMS_OBSERVER_CLASS = "com.miui.powerkeeper.utils.GmsObserver"
        const val SIMPLE_SETTINGS_MISC_CLASS = "com.miui.powerkeeper.provider.SimpleSettings\$Misc"
    }
}
