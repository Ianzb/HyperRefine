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
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeBefore

/**
 * 设置入口布尔谓词解锁（单开关键实例化）。
 *
 * 仅对核对过的 boolean 无参/Context 谓词挂载 before 返回 true；不修改任何全局静态字段。
 * 每个子开关独立 `BaseHook`，失败只影响自身键的状态上报。
 */
class SettingsEntryUnlockHook(
    override val key: String,
    private val targetClassName: String,
    private val methodName: String,
    private val parameterTypes: Array<Class<*>>,
) : BaseHook() {

    override val tag: String get() = "SettingsEntryUnlock[$key]"

    override fun init() {
        val clazz = findClassOrNull(targetClassName, target.classLoader)
            ?: throw IllegalStateException("$tag: class not found: $targetClassName")
        val method = clazz.methodOrNull(methodName, *parameterTypes)
            ?: throw IllegalStateException("$tag: method not found: $methodName")
        check(PredicatePolicy.isBooleanMethod(method, parameterTypes.toList())) {
            "$tag: unexpected method signature for $methodName"
        }
        safeBefore(method, label = "entry_unlock_$key") { param ->
            if (HookPrefs.getBoolean(key, false)) {
                param.setResultValue(true)
            }
        }
    }
}
