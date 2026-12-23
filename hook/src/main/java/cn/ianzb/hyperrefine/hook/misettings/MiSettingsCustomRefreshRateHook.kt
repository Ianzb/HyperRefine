/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.misettings

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Modifier

internal object MiSettingsRefreshPolicy {
    const val SMART_FPS_FEATURE: String = "support_smart_fps"

    /** 参考旧版「单 boolean 入参 + void」形态，用于识别当前 ROM 已不存在该签名。 */
    fun isLegacyBooleanVoidCategoryMethodSig(
        parameterTypes: List<Class<*>>?,
        returnType: Class<*>?,
    ): Boolean =
        parameterTypes != null &&
            parameterTypes.size == 1 &&
            parameterTypes[0] == java.lang.Boolean.TYPE &&
            returnType == java.lang.Void.TYPE

    /** 当前 ROM 实测：NewRefreshRateFragment.C(int fps, String from, boolean isAdd)V。 */
    fun isCustomFpsCategoryMethodSig(
        parameterTypes: List<Class<*>>?,
        returnType: Class<*>?,
    ): Boolean =
        parameterTypes != null &&
            parameterTypes.size == 3 &&
            parameterTypes[0] == Integer.TYPE &&
            parameterTypes[1] == String::class.java &&
            parameterTypes[2] == java.lang.Boolean.TYPE &&
            returnType == java.lang.Void.TYPE

    /** 满足已验证签名时返回 isAdd 参数下标 2，否则返回 -1 不改动参数。 */
    fun isAddArgIndexOrMinusOne(
        parameterTypes: List<Class<*>>?,
        returnType: Class<*>?,
    ): Int = if (isCustomFpsCategoryMethodSig(parameterTypes, returnType)) 2 else -1

    fun isFeatureQueryMethodSig(
        parameterTypes: List<Class<*>>?,
        returnType: Class<*>?,
    ): Boolean =
        parameterTypes != null &&
            parameterTypes.size == 1 &&
            parameterTypes[0] == String::class.java &&
            returnType == java.lang.Boolean.TYPE

    fun shouldForceSmartFpsFeature(featureName: String?): Boolean = featureName == SMART_FPS_FEATURE
}

/**
 * 相关功能：自定义刷新率入口解锁。
 * 不写任何 static final 字段：通过 `support_smart_fps` 特性查询放行让 RefreshRateActivity 自行算出 b=true，
 * 并把 C(int, String, boolean) 的 isAdd 参数固定为 true，保证 high_refresh_options 挂进 btn_preferce_category。
 */
class MiSettingsCustomRefreshRateHook : BaseHook() {
    override val key: String = MiSettingsExtraKeys.CUSTOM_REFRESH_RATE

    override fun init() {
        val loader = target.classLoader
        val fragmentClass = findClassOrNull(
            "com.xiaomi.misettings.display.RefreshRate.NewRefreshRateFragment",
            loader,
        ) ?: throw ClassNotFoundException(
            "com.xiaomi.misettings.display.RefreshRate.NewRefreshRateFragment",
        )

        val intPrimitive = Integer.TYPE
        val boolPrimitive = java.lang.Boolean.TYPE
        val categoryMethod = fragmentClass.methodOrNull(
            "C",
            intPrimitive,
            String::class.java,
            boolPrimitive,
        ) ?: throw NoSuchMethodException("NewRefreshRateFragment.C(int, String, boolean)")
        val isAddArgIndex = MiSettingsRefreshPolicy.isAddArgIndexOrMinusOne(
            categoryMethod.parameterTypes.toList(),
            categoryMethod.returnType,
        )
        check(
            isAddArgIndex >= 0 &&
                categoryMethod.declaringClass == fragmentClass &&
                !Modifier.isStatic(categoryMethod.modifiers) &&
                !Modifier.isAbstract(categoryMethod.modifiers),
        ) { "unexpected C(int, String, boolean) signature" }

        val featureClass = findClassOrNull("d7.a", loader)
            ?: throw ClassNotFoundException("d7.a")
        val featureMethod = featureClass.methodOrNull("F", String::class.java)
            ?: throw NoSuchMethodException("d7.a.F(String)")
        check(
            Modifier.isStatic(featureMethod.modifiers) &&
                !Modifier.isAbstract(featureMethod.modifiers) &&
                MiSettingsRefreshPolicy.isFeatureQueryMethodSig(
                    featureMethod.parameterTypes.toList(),
                    featureMethod.returnType,
                ),
        ) { "unexpected d7.a.F(String) signature" }

        // 所有解析与签名校验通过后才挂载（不触发 RefreshRateActivity <clinit>）。
        safeBefore(categoryMethod, label = "hook") { param ->
            param.setArg(isAddArgIndex, true)
        }
        safeBefore(featureMethod, label = "hook") { param ->
            val featureName = param.args.getOrNull(0) as? String
            if (MiSettingsRefreshPolicy.shouldForceSmartFpsFeature(featureName)) {
                param.setResultValue(true)
            }
        }
    }
}

class MiSettingsRefreshRateLoad : BaseLoad() {
    override val targetPackages: List<String> = listOf("com.xiaomi.misettings")

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != MiSettingsExtraKeys.TARGET || target.isSystemServer) return
        initHook(
            MiSettingsCustomRefreshRateHook(),
            HookPrefs.getBoolean(MiSettingsExtraKeys.CUSTOM_REFRESH_RATE, false),
        )
    }
}
