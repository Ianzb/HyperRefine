/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemui.plugin

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method

internal object CarSicknessTilePolicy {
    private val SUPPORTED_COMPONENTS: Set<String> = setOf(
        "miui.systemui.quicksettings.LocalMiuiQSTilePlugin",
        "miui.systemui.controlcenter.MiuiControlCenter",
    )

    fun isSupportedPluginComponent(componentClassName: String?): Boolean =
        componentClassName != null && componentClassName in SUPPORTED_COMPONENTS

    fun isMethodSignature(
        method: Method?,
        expectedName: String,
        expectedParamTypeNames: List<String>,
        expectedReturnTypeName: String,
    ): Boolean {
        if (method == null || method.name != expectedName) return false
        if (method.returnType.name != expectedReturnTypeName) return false
        return method.parameterTypes.map { it.name } == expectedParamTypeNames
    }

    fun overrideSupportResult(enabled: Boolean): Boolean? = if (enabled) true else null
}

/**
 * 解锁控制中心「晕车缓解」磁贴入口（插件侧能力判定）。
 *
 * 在插件 ClassLoader 内精确校验 `miui.systemui.util.DeviceUtils.isSupportCarSickness(Context)Z`
 * （返回 boolean、单参 Context）后挂载 before hook；开关关闭时放行原判定，不建 View、不注入输入。
 */
class CarSicknessTileHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.CAR_SICKNESS_TILE

    override fun init() {
        val loader = target.classLoader ?: throw IllegalStateException("$tag: SystemUI classLoader is null")
        val registered = SystemUiPluginBridge.register(
            loader = loader,
            key = "a2_car_sickness_tile",
            componentMatcher = { CarSicknessTilePolicy.isSupportedPluginComponent(it) },
            oncePerLoader = true,
            action = { _, pluginCl -> installInPlugin(pluginCl) },
        )
        if (!registered) throw IllegalStateException("$tag: SystemUiPluginBridge register failed")
    }

    private fun installInPlugin(pluginCl: ClassLoader) {
        val deviceUtilsCls = findClassOrNull(DEVICE_UTILS_CLASS, pluginCl) ?: return
        val method = deviceUtilsCls.methodOrNull("isSupportCarSickness", Context::class.java)
            ?: throw NoSuchMethodException("$tag: DeviceUtils.isSupportCarSickness(Context) missing")
        check(
            CarSicknessTilePolicy.isMethodSignature(
                method,
                "isSupportCarSickness",
                listOf("android.content.Context"),
                "boolean",
            )
        ) { "$tag: unexpected isSupportCarSickness signature" }

        val prefKey = SecurityCenterExtraKeys.CAR_SICKNESS_TILE
        safeBefore(method, "$tag.isSupportCarSickness") { param ->
            val override = CarSicknessTilePolicy.overrideSupportResult(HookPrefs.getBoolean(prefKey, false))
                ?: return@safeBefore
            param.setResultValue(override)
        }
    }

    companion object {
        private const val DEVICE_UTILS_CLASS = "miui.systemui.util.DeviceUtils"
    }
}
