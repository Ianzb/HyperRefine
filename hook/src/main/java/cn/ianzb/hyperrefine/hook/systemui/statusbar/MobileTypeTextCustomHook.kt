/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.reflect.Modifier

internal object MobileTypeTextPolicy {
    /** 自定义文本非空白时返回该文本，否则返回 null 放行原生返回值。 */
    fun customOrNull(raw: String?): String? = raw?.takeIf { it.isNotBlank() }
}

/** 自定义状态栏移动网络类型文字：替换 getMobileTypeName(int) 的全部返回分支。 */
class MobileTypeTextCustomHook : BaseHook() {
    override val key: String = StatusBarExtraKeys.MOBILE_TYPE_TEXT_CUSTOM

    override fun init() {
        val interactorClass = findClassOrNull(
            "com.android.systemui.statusbar.pipeline.mobile.domain.interactor.MiuiMobileIconInteractorImpl",
            target.classLoader,
        ) ?: throw IllegalStateException("MiuiMobileIconInteractorImpl not found")

        val method = interactorClass.methodOrNull("getMobileTypeName", Int::class.javaPrimitiveType!!)
            ?: throw IllegalStateException("getMobileTypeName(int) not found")
        require(method.returnType == String::class.java && !Modifier.isStatic(method.modifiers)) {
            "getMobileTypeName signature mismatch"
        }

        safeAfter(method, label = "mobileTypeText") { param ->
            val custom = MobileTypeTextPolicy.customOrNull(
                HookPrefs.getString(StatusBarExtraKeys.MOBILE_TYPE_TEXT_CUSTOM, ""),
            )
            if (custom != null) {
                param.result = custom
            }
        }
    }
}
