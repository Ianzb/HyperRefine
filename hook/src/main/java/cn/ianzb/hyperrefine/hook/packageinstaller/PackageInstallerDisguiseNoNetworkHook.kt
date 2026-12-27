/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) 2026 HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package cn.ianzb.hyperrefine.hook.packageinstaller

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method
import java.lang.reflect.Modifier

class PackageInstallerDisguiseNoNetworkHook : BaseHook() {

    override val key: String get() = PackageInstallerAdditionalKeys.DISGUISE_NO_NETWORK

    override fun useDexKit(): Boolean = true

    private var getConnectedStateMethod: Method? = null

    override fun initDexKit(): Boolean {
        val method = requiredMember<Method>("disguise_no_network_state") { bridge ->
            bridge.findMethod {
                matcher {
                    addUsingString("NetworkMonitor", StringMatchType.Equals)
                    addUsingString("getConnectedState", StringMatchType.StartsWith)
                    returnType(Int::class.javaPrimitiveType!!)
                }
            }.singleOrNull() ?: throw NoSuchMethodException("$tag: getConnectedState method not found")
        }
        check(
            !Modifier.isAbstract(method.modifiers) &&
                !Modifier.isNative(method.modifiers) &&
                method.returnType == Int::class.javaPrimitiveType
        ) { "$tag: unexpected getConnectedState signature" }
        method.isAccessible = true
        getConnectedStateMethod = method
        return true
    }

    override fun init() {
        val connectedStateMethod = getConnectedStateMethod
            ?: throw IllegalStateException("$tag: getConnectedState method not initialized")
        HookHelper.hookBefore(connectedStateMethod) { param ->
            param.setResultValue(1)
        }

        val networkInfoClass = findClassOrNull("android.net.NetworkInfo", target.classLoader)
            ?: throw IllegalStateException("$tag: android.net.NetworkInfo not found")
        val isConnected = networkInfoClass.methodOrNull("isConnected")
            ?: throw NoSuchMethodException("$tag: NetworkInfo.isConnected not found")
        val isConnectedOrConnecting = networkInfoClass.methodOrNull("isConnectedOrConnecting")
            ?: throw NoSuchMethodException("$tag: NetworkInfo.isConnectedOrConnecting not found")
        listOf(isConnected, isConnectedOrConnecting).forEach { method ->
            check(
                !Modifier.isStatic(method.modifiers) &&
                    !Modifier.isAbstract(method.modifiers) &&
                    !Modifier.isNative(method.modifiers) &&
                    method.parameterCount == 0 &&
                    method.returnType == Boolean::class.javaPrimitiveType
            ) { "$tag: unexpected ${method.name} signature" }
            method.isAccessible = true
            HookHelper.hookBefore(method) { param ->
                param.setResultValue(false)
            }
        }
    }
}
