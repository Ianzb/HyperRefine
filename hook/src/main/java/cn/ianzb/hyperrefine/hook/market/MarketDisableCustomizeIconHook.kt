/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) 2026 HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package cn.ianzb.hyperrefine.hook.market

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeBefore

class MarketDisableCustomizeIconHook : BaseHook() {
    override val key: String get() = MarketKeys.DISABLE_CUSTOMIZE_ICON

    override fun init() {
        val loader = target.classLoader
        var mounted = 0
        listOf(EDITOR_CLASS, COMPANION_CLASS).forEach { className ->
            runCatching {
                val clazz = findClassOrNull(className, loader) ?: return@runCatching
                clazz.methodsNamed("isSystemSupportCustomizeIcon").forEach { method ->
                    safeBefore(method, label = "$tag#$className.isSystemSupportCustomizeIcon") { param ->
                        param.setResultValue(false)
                    }
                    mounted++
                }
            }.onFailure {
                HookHelper.log("$tag: customize icon hook failed: $className", it)
            }
        }
        check(mounted > 0) { "missing customize icon anchors" }
    }

    private companion object {
        const val EDITOR_CLASS = "com.xiaomi.market.customize_icon.CustomizeIconDataEditor"
        const val COMPANION_CLASS = "com.xiaomi.market.customize_icon.CustomizeIconDataEditor\$Companion"
    }
}
