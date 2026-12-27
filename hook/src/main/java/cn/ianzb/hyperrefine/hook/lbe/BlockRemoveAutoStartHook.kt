/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) 2026 HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package cn.ianzb.hyperrefine.hook.lbe

import android.app.job.JobParameters
import android.os.Bundle
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import java.lang.reflect.Modifier

class BlockRemoveAutoStartHook : BaseHook() {

    override val key: String = LbeKeys.BLOCK_REMOVE_AUTO_STARTUP

    override fun init() {
        val loader = target.classLoader
        var mounted = 0
        val onePushServiceClass = findClassOrNull(ONE_PUSH_SERVICE_CLASS, loader)
        if (onePushServiceClass != null) {
            runCatching {
                val method = onePushServiceClass.methodOrNull("onStartJob", JobParameters::class.java)
                    ?: throw NoSuchMethodException("$tag: OnePushJobService.onStartJob not found")
                check(
                    !Modifier.isStatic(method.modifiers) &&
                        !Modifier.isAbstract(method.modifiers) &&
                        !Modifier.isNative(method.modifiers) &&
                        method.returnType == Boolean::class.javaPrimitiveType &&
                        method.parameterCount == 1
                ) { "$tag: unexpected onStartJob signature" }
                method.isAccessible = true
                HookHelper.hookBefore(method) { param ->
                    param.setResultValue(false)
                }
                mounted++
            }.onFailure { HookHelper.log("$tag: OnePushJobService hook failed", it) }
        } else {
            HookHelper.log("$tag: $ONE_PUSH_SERVICE_CLASS not found")
        }
        val permissionProviderClass = findClassOrNull(PERMISSION_PROVIDER_CLASS, loader)
        if (permissionProviderClass != null) {
            runCatching {
                val method = permissionProviderClass.methodOrNull("dealOnePush", Bundle::class.java)
                    ?: throw NoSuchMethodException("$tag: PermissionManagerProvider.dealOnePush not found")
                check(
                    !Modifier.isStatic(method.modifiers) &&
                        !Modifier.isAbstract(method.modifiers) &&
                        !Modifier.isNative(method.modifiers) &&
                        method.returnType == Bundle::class.java &&
                        method.parameterCount == 1
                ) { "$tag: unexpected dealOnePush signature" }
                method.isAccessible = true
                HookHelper.hookBefore(method) { param ->
                    param.setResultValue(Bundle())
                }
                mounted++
            }.onFailure { HookHelper.log("$tag: PermissionManagerProvider hook failed", it) }
        } else {
            HookHelper.log("$tag: $PERMISSION_PROVIDER_CLASS not found")
        }
        if (mounted == 0) {
            throw IllegalStateException("$tag: no auto-start removal anchor mounted")
        }
    }

    private companion object {
        const val ONE_PUSH_SERVICE_CLASS = "com.hyperos.security.service.OnePushJobService"
        const val PERMISSION_PROVIDER_CLASS =
            "com.hyperos.security.service.provider.PermissionManagerProvider"
    }
}
