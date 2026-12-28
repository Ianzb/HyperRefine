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

import android.content.Context
import android.os.Bundle
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.HookParam
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import java.lang.reflect.Field
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 禁止恢复电池优化白名单：跳过系统自动批量写入，保留单项添加；
 * 批量中由用户明确设为「无限制」的应用仍会同步到系统 DeviceIdle 白名单。
 */
@Suppress("UNCHECKED_CAST")
class PreventBatteryWhitelistHook : BaseHook() {

    override val key: String = PowerKeeperKeys.PREVENT_BATTERY_WHITELIST

    override fun useDexKit(): Boolean = true

    private var addWhitelistMethod: Method? = null
    private var contextField: Field? = null
    private var getNoRestrictAppsMethod: Method? = null
    private var systemWhitelistExceptIdleMethod: Method? = null
    private var userWhitelistMethod: Method? = null
    private val queryFailureLogged = AtomicBoolean(false)
    private val removeQueryFailureLogged = AtomicBoolean(false)

    override fun initDexKit(): Boolean {
        val method = requiredMember<Method>("device_idle_add_whitelist") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("addPowerSaveWhitelistApps: ")
                    paramTypes(Array<String>::class.java)
                    returnType(Void.TYPE)
                }
            }.singleOrNull() ?: throw NoSuchMethodException("$tag: addPowerSaveWhitelistApps caller not found")
        }
        check(!Modifier.isStatic(method.modifiers)) { "$tag: unexpected static add whitelist method" }
        check(method.returnType == Void.TYPE) { "$tag: unexpected add whitelist return type" }
        check(
            method.parameterTypes.size == 1 &&
                method.parameterTypes[0] == Array<String>::class.java
        ) { "$tag: unexpected add whitelist parameter types" }
        addWhitelistMethod = method
        return true
    }

    override fun init() {
        val method = addWhitelistMethod ?: error("$tag: add whitelist method not initialized")
        resolveContextField(method)
        resolveNoRestrictLookup()
        HookHelper.hookBefore(method) { param ->
            try {
                handleAddWhitelist(param)
            } catch (t: Throwable) {
                HookHelper.log("$tag: add whitelist failed", t)
            }
        }
        runCatching { installAlwaysWhiteAppsHook() }
            .onFailure { HookHelper.log("$tag: optional initAlwaysWhiteApps hook failed", it) }
        runCatching { installDozeWhitelistHook() }
            .onFailure { HookHelper.log("$tag: optional doze whitelist hook failed", it) }
        runCatching { installRemoveWhitelistHook() }
            .onFailure { HookHelper.log("$tag: optional remove whitelist hook failed", it) }
    }

    private fun resolveContextField(method: Method) {
        contextField = runCatching {
            method.declaringClass.declaredFields.firstOrNull { field ->
                !Modifier.isStatic(field.modifiers) && Context::class.java.isAssignableFrom(field.type)
            }?.apply { isAccessible = true }
        }.getOrNull()
    }

    private fun resolveNoRestrictLookup() {
        getNoRestrictAppsMethod = runCatching {
            findClassOrNull(USER_CONFIGURE_HELPER_CLASS, target.classLoader)
                ?.methodOrNull("getNoRestrictApps", Context::class.java)
                ?.takeIf { method ->
                    Modifier.isStatic(method.modifiers) &&
                        !Modifier.isAbstract(method.modifiers) &&
                        !Modifier.isNative(method.modifiers) &&
                        List::class.java.isAssignableFrom(method.returnType)
                }
                ?.apply { isAccessible = true }
        }.getOrNull()
    }

    private fun handleAddWhitelist(param: HookParam) {
        val args = param.args
        if (args.size != 1) {
            HookHelper.log("$tag: unexpected add whitelist arg count=${args.size}")
            return
        }
        val value = args[0] ?: return
        val raw = value as? Array<*> ?: run {
            HookHelper.log("$tag: unexpected add whitelist argument type=${value.javaClass.name}")
            return
        }
        if (raw.size <= 1) return

        val packages = ArrayList<String>(raw.size)
        for (item in raw) {
            if (item !is String) {
                HookHelper.log("$tag: unexpected add whitelist element type")
                return
            }
            packages.add(item)
        }
        val context = contextField?.let { field ->
            param.thisObject?.let { owner -> runCatching { field.get(owner) as? Context }.getOrNull() }
        }
        val userNoRestrict = context?.let(::queryUserNoRestrictPackages).orEmpty()
        val allowed = PreventBatteryWhitelistPolicy.selectAllowedPackages(packages, userNoRestrict)
        when {
            allowed.isEmpty() -> param.setResultValue(null)
            allowed.size != packages.size -> param.setArg(0, allowed.toTypedArray())
        }
    }

    private fun queryUserNoRestrictPackages(context: Context): Set<String> {
        val method = getNoRestrictAppsMethod ?: return emptySet()
        return try {
            val apps = method.invoke(null, context) as? Collection<*> ?: return emptySet()
            apps.filterIsInstance<String>().filterTo(HashSet()) { it.isNotBlank() }
        } catch (t: Throwable) {
            if (queryFailureLogged.compareAndSet(false, true)) {
                HookHelper.log("$tag: query no-restrict apps failed", t)
            }
            emptySet()
        }
    }

    private fun installAlwaysWhiteAppsHook() {
        val loader = target.classLoader
        val controllerClass = findClassOrNull(DEVICE_IDLE_CONTROLLER_CLASS, loader)
            ?: throw IllegalStateException("$tag: $DEVICE_IDLE_CONTROLLER_CLASS not found")
        val alwaysWhiteAppsField = controllerClass.fieldOrNull("sAlwaysWhiteApps")
            ?: throw NoSuchFieldException("$tag: DeviceIdleController.sAlwaysWhiteApps not found")
        val powerSaveAlwaysWhiteAppsField = controllerClass.fieldOrNull("sPowerSaveModeAlwaysWhiteApps")
            ?: throw NoSuchFieldException("$tag: DeviceIdleController.sPowerSaveModeAlwaysWhiteApps not found")
        listOf(alwaysWhiteAppsField, powerSaveAlwaysWhiteAppsField).forEach { field ->
            check(Modifier.isStatic(field.modifiers) && Set::class.java.isAssignableFrom(field.type)) {
                "$tag: unexpected field ${field.name} type=${field.type.name}"
            }
            field.isAccessible = true
        }
        val initMethod = controllerClass.methodsNamed("initAlwaysWhiteApps").firstOrNull()
            ?: throw NoSuchMethodException("$tag: DeviceIdleController.initAlwaysWhiteApps not found")
        check(!Modifier.isAbstract(initMethod.modifiers) && !Modifier.isNative(initMethod.modifiers)) {
            "$tag: initAlwaysWhiteApps not hookable"
        }
        initMethod.isAccessible = true
        HookHelper.hookBefore(initMethod) { param ->
            try {
                val alwaysWhiteApps = alwaysWhiteAppsField.get(null) as? MutableSet<Any?>
                if (alwaysWhiteApps != null) {
                    alwaysWhiteApps.clear()
                    alwaysWhiteApps.add(DESKCLOCK_PACKAGE)
                }
                val powerSaveAlwaysWhiteApps =
                    powerSaveAlwaysWhiteAppsField.get(null) as? MutableSet<Any?>
                powerSaveAlwaysWhiteApps?.clear()
                param.setResultValue(null)
            } catch (t: Throwable) {
                HookHelper.log("$tag: initAlwaysWhiteApps failed", t)
            }
        }
    }

    private fun installDozeWhitelistHook() {
        val loader = target.classLoader
        val helperClass = findClassOrNull(GLOBAL_FEATURE_HELPER_CLASS, loader)
            ?: throw IllegalStateException("$tag: $GLOBAL_FEATURE_HELPER_CLASS not found")
        val method = helperClass.methodOrNull("getDozeWhiteListApps", Bundle::class.java)
            ?: throw NoSuchMethodException("$tag: getDozeWhiteListApps(Bundle) not found")
        check(
            Modifier.isStatic(method.modifiers) &&
                !Modifier.isAbstract(method.modifiers) &&
                !Modifier.isNative(method.modifiers) &&
                List::class.java.isAssignableFrom(method.returnType)
        ) { "$tag: unexpected getDozeWhiteListApps(Bundle) signature" }
        method.isAccessible = true
        HookHelper.hookBefore(method) { param ->
            param.setResultValue(ArrayList<Any?>())
        }
    }

    private fun installRemoveWhitelistHook() {
        val loader = target.classLoader
        val idleControllerClass = findClassOrNull(IDEVICE_IDLE_CONTROLLER_CLASS, loader)
            ?: throw IllegalStateException("$tag: $IDEVICE_IDLE_CONTROLLER_CLASS not found")
        val removeMethod = idleControllerClass.methodOrNull("removePowerSaveWhitelistApp", String::class.java)
            ?: throw NoSuchMethodException("$tag: IDeviceIdleController.removePowerSaveWhitelistApp not found")
        check(
            !Modifier.isStatic(removeMethod.modifiers) &&
                removeMethod.returnType == Void.TYPE &&
                removeMethod.parameterCount == 1
        ) { "$tag: unexpected removePowerSaveWhitelistApp signature" }
        removeMethod.isAccessible = true
        systemWhitelistExceptIdleMethod = idleControllerClass
            .methodOrNull("getSystemPowerWhitelistExceptIdle")
            ?.takeIf { it.isStringArrayGetter() }
            ?.apply { isAccessible = true }
        userWhitelistMethod = idleControllerClass
            .methodOrNull("getUserPowerWhitelist")
            ?.takeIf { it.isStringArrayGetter() }
            ?.apply { isAccessible = true }
        val adapterClass = findClassOrNull(COMMON_ADAPTER_CLASS, loader)
            ?: throw IllegalStateException("$tag: $COMMON_ADAPTER_CLASS not found")
        val method = adapterClass.methodsNamed("removePowerSaveWhitelistApps").firstOrNull { candidate ->
            candidate.parameterCount == 2 &&
                candidate.parameterTypes[0] == idleControllerClass &&
                candidate.parameterTypes[1] == Array<String>::class.java &&
                candidate.returnType == Void.TYPE
        } ?: throw NoSuchMethodException("$tag: CommonAdapter.removePowerSaveWhitelistApps not found")
        check(!Modifier.isAbstract(method.modifiers) && !Modifier.isNative(method.modifiers)) {
            "$tag: removePowerSaveWhitelistApps not hookable"
        }
        method.isAccessible = true
        HookHelper.hookBefore(method) { param ->
            try {
                val controller = param.args.getOrNull(0)
                val packages = (param.args.getOrNull(1) as? Array<*>)?.filterIsInstance<String>()
                if (controller == null || !idleControllerClass.isInstance(controller) || packages == null) {
                    return@hookBefore
                }
                val removable = if (packages.isEmpty()) {
                    emptyList()
                } else {
                    PreventBatteryWhitelistPolicy.selectRemovablePackages(
                        packages = packages,
                        systemWhitelistExceptIdle = queryWhitelist(controller, systemWhitelistExceptIdleMethod),
                        userWhitelist = queryWhitelist(controller, userWhitelistMethod),
                    )
                }
                var failure: Throwable? = null
                for (pkg in removable) {
                    try {
                        removeMethod.invoke(controller, pkg)
                    } catch (t: Throwable) {
                        val cause = if (t is InvocationTargetException) t.cause ?: t else t
                        if (isSystemWhitelistedRejection(cause)) continue
                        val existing = failure
                        if (existing == null) {
                            failure = cause
                        } else {
                            existing.addSuppressed(cause)
                        }
                    }
                }
                failure?.let { HookHelper.log("$tag: removePowerSaveWhitelistApps failed", it) }
                param.setResultValue(null)
            } catch (t: Throwable) {
                HookHelper.log("$tag: removePowerSaveWhitelistApps hook failed", t)
            }
        }
    }

    private fun Method.isStringArrayGetter(): Boolean =
        !Modifier.isStatic(modifiers) &&
            parameterCount == 0 &&
            returnType == Array<String>::class.java

    private fun queryWhitelist(controller: Any, method: Method?): Set<String> {
        method ?: return emptySet()
        return try {
            val values = method.invoke(controller) as? Array<*> ?: return emptySet()
            values.filterIsInstance<String>().filterTo(HashSet()) { it.isNotBlank() }
        } catch (t: Throwable) {
            if (removeQueryFailureLogged.compareAndSet(false, true)) {
                HookHelper.log("$tag: whitelist lookup failed", t)
            }
            emptySet()
        }
    }

    /** 兜底识别系统白名单拒绝，查询不可用时也不把预期拒绝记为安装失败。 */
    private fun isSystemWhitelistedRejection(cause: Throwable): Boolean =
        cause is UnsupportedOperationException &&
            cause.message == SYSTEM_WHITELISTED_REMOVE_MESSAGE

    private companion object {
        const val DEVICE_IDLE_CONTROLLER_CLASS =
            "com.miui.powerkeeper.controller.DeviceIdleController"
        const val GLOBAL_FEATURE_HELPER_CLASS =
            "com.miui.powerkeeper.provider.GlobalFeatureConfigureHelper"
        const val COMMON_ADAPTER_CLASS = "com.miui.powerkeeper.utils.CommonAdapter"
        const val IDEVICE_IDLE_CONTROLLER_CLASS = "android.os.IDeviceIdleController"
        const val USER_CONFIGURE_HELPER_CLASS = "com.miui.powerkeeper.provider.UserConfigureHelper"
        const val DESKCLOCK_PACKAGE = "com.android.deskclock"
        const val SYSTEM_WHITELISTED_REMOVE_MESSAGE = "Cannot remove system whitelisted app"
    }
}
