/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.settings

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object EnhancePredicatePolicy {
    fun targetMethodNames(key: String): List<String> = when (key) {
        SettingsExtraKeys.DISPLAY_ENHANCE_AI -> listOf("isAiSupport", "getAiStatus")
        SettingsExtraKeys.DISPLAY_ENHANCE_MEMC -> listOf("isMemcSupport", "getMemcStatus")
        SettingsExtraKeys.DISPLAY_ENHANCE_SR -> listOf(
            "isSrForVideoSupport",
            "isSrForImageSupport",
            "isS2hSupport",
            "getSrForVideoStatus",
            "getSrForImageStatus",
            "getS2hStatus",
        )
        else -> emptyList()
    }

    fun coreMethodNames(key: String): List<String> = when (key) {
        SettingsExtraKeys.DISPLAY_ENHANCE_AI -> listOf("isAiSupport")
        SettingsExtraKeys.DISPLAY_ENHANCE_MEMC -> listOf("isMemcSupport")
        SettingsExtraKeys.DISPLAY_ENHANCE_SR -> listOf(
            "isSrForVideoSupport",
            "isSrForImageSupport",
            "isS2hSupport",
        )
        else -> emptyList()
    }

    /** 只认基本类型 boolean，其它返回类型（含 int 与包装类）一律返回 null 跳过。 */
    fun overrideResultOrNull(returnType: Class<*>?): Boolean? =
        if (returnType == java.lang.Boolean.TYPE) true else null
}

/** 相关功能：显示增强三个独立子开关共用的参数化 Hook（按各自 key 独立 fail-closed）。 */
class DisplayEnhanceHook(override val key: String) : BaseHook() {
    override fun init() {
        val coreNames = EnhancePredicatePolicy.coreMethodNames(key).toSet()
        val targetNames = EnhancePredicatePolicy.targetMethodNames(key)
        if (coreNames.isEmpty() || targetNames.isEmpty()) {
            throw IllegalArgumentException("unsupported display enhance key")
        }
        val cls = findClassOrNull(
            "com.android.settings.display.ScreenEnhanceEngineStatusCheck",
            target.classLoader,
        ) ?: throw ClassNotFoundException(
            "com.android.settings.display.ScreenEnhanceEngineStatusCheck",
        )

        val coreMethods = LinkedHashSet<Method>()
        val extraMethods = LinkedHashSet<Method>()
        for (name in targetNames) {
            val candidates = runCatching {
                cls.methodsNamed(name, declaredOnly = false)
            }.getOrElse { emptyList() }
            val matched = candidates.filter { m ->
                !Modifier.isAbstract(m.modifiers) &&
                    EnhancePredicatePolicy.overrideResultOrNull(m.returnType) != null
            }
            if (name in coreNames) coreMethods.addAll(matched) else extraMethods.addAll(matched)
        }
        if (coreMethods.isEmpty()) {
            throw IllegalStateException("no core enhance predicate resolved for $key")
        }

        var mountedCore = 0
        for (method in coreMethods) {
            val label = methodLabel(method)
            val ok = runCatching {
                safeBefore(method, label = label) { param -> param.setResultValue(true) }
            }.isSuccess
            if (ok) mountedCore++
        }
        if (mountedCore == 0) {
            throw IllegalStateException("no core enhance predicate mounted for $key")
        }

        for (method in extraMethods) {
            if (method in coreMethods) continue
            val label = methodLabel(method)
            try {
                safeBefore(method, label = label) { param -> param.setResultValue(true) }
            } catch (_: Throwable) {
                // 附加状态谓词失败不影响已生效的核心谓词。
            }
        }
    }

    private fun methodLabel(method: Method): String =
        "$key.${method.name}(${method.parameterTypes.joinToString(",") { it.name }})"
}

internal object DevEntryPolicy {
    fun controllerClassName(key: String): String? = when (key) {
        SettingsExtraKeys.DEV_FREEZER_SHOW ->
            "com.android.settings.development.CachedAppsFreezerPreferenceController"
        SettingsExtraKeys.DEV_SPEED_MODE_SHOW ->
            "com.android.settings.development.SpeedModeToolsPreferenceController"
        SettingsExtraKeys.DEV_PEAK_FPS_SHOW ->
            "com.android.settings.development.ForcePeakRefreshRatePreferenceController"
        else -> null
    }

    fun methodNamesForKey(key: String): List<String> = when (key) {
        SettingsExtraKeys.DEV_FREEZER_SHOW -> listOf("isAvailable")
        SettingsExtraKeys.DEV_SPEED_MODE_SHOW -> listOf("getAvailabilityStatus", "isAvailable")
        SettingsExtraKeys.DEV_PEAK_FPS_SHOW -> listOf("isAvailable")
        else -> emptyList()
    }

    /** 按方法名与真实返回类型严格匹配：isAvailable 只回 Boolean，getAvailabilityStatus 只回 Int 0。 */
    fun availabilityOverrideOrNull(methodName: String?, returnType: Class<*>?): Any? = when {
        methodName == "isAvailable" && returnType == java.lang.Boolean.TYPE -> true
        methodName == "getAvailabilityStatus" && returnType == Integer.TYPE -> 0
        else -> null
    }
}

/** 相关功能：开发者选项三个独立入口（冻结器 / 速度模式 / 峰值刷新率）参数化 Hook。 */
class DevEntryShowHook(override val key: String) : BaseHook() {
    override fun init() {
        val controllerName = DevEntryPolicy.controllerClassName(key)
            ?: throw IllegalArgumentException("unsupported dev entry key")
        val cls = findClassOrNull(controllerName, target.classLoader)
            ?: throw ClassNotFoundException(controllerName)

        val candidates = LinkedHashMap<Method, Any>()
        for (name in DevEntryPolicy.methodNamesForKey(key)) {
            val methods = runCatching {
                cls.methodsNamed(name, declaredOnly = true)
            }.getOrElse { emptyList() }
            for (method in methods) {
                // 严格只匹配控制器自身声明的方法，绝不改到公共父类 isAvailable。
                if (method.declaringClass != cls ||
                    Modifier.isAbstract(method.modifiers) ||
                    Modifier.isStatic(method.modifiers) ||
                    method.parameterTypes.isNotEmpty()
                ) {
                    continue
                }
                val value = DevEntryPolicy.availabilityOverrideOrNull(method.name, method.returnType)
                    ?: continue
                candidates[method] = value
            }
        }
        if (candidates.isEmpty()) {
            throw IllegalStateException("no declared dev availability method resolved for $key")
        }

        for ((method, value) in candidates) {
            val label = "$key.${method.name}"
            safeAfter(method, label = label) { param -> param.result = value }
        }
    }
}
