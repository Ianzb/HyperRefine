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

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.systemui.controlcenter.ControlCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 纯反射签名判定（不依赖 Android 实例状态，便于 JVM 单测）。 */
internal object PredicatePolicy {
    fun isBooleanMethod(method: Method, expectedParams: List<Class<*>> = emptyList()): Boolean =
        method.returnType == Boolean::class.javaPrimitiveType &&
            !Modifier.isAbstract(method.modifiers) &&
            method.parameterTypes.contentEquals(expectedParams.toTypedArray())
}

/**
 * 设置侧解除控制中心样式强制锁定（Settings 半边）。
 *
 * `com.android.settings.utils.StatusBarUtils.isForceUseControlPanel(Context)Z` 是设置页判断
 * 是否强制使用新版控制中心面板的共享谓词。已核对当前 settings DEX 精确签名 `(Context)Z`。
 */
class ControlCenterStyleSettingsHook : BaseHook() {

    override val key: String = ControlCenterExtraKeys.STYLE_UNLOCK

    override fun init() {
        val clazz = findClassOrNull("com.android.settings.utils.StatusBarUtils", target.classLoader)
            ?: throw IllegalStateException("$tag: StatusBarUtils not found")
        val method = clazz.methodOrNull("isForceUseControlPanel", Context::class.java)
            ?: throw IllegalStateException("$tag: isForceUseControlPanel(Context) not found")
        check(PredicatePolicy.isBooleanMethod(method, listOf(Context::class.java))) {
            "$tag: unexpected isForceUseControlPanel signature"
        }
        safeBefore(method, label = "cc_style_settings_$key") { param ->
            if (HookPrefs.getBoolean(key, false)) {
                param.setResultValue(false)
            }
        }
    }
}
