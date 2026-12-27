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

import android.view.View
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore

class MarketHideAppSecurityHook : BaseHook() {
    override val key: String get() = MarketKeys.HIDE_APP_SECURITY

    override fun init() {
        val loader = target.classLoader
        var mounted = 0

        runCatching {
            val viewClass = MarketReflection.requireClass(MINE_APP_SECURITY_VIEW_CLASS, loader)
            viewClass.declaredConstructors.filterNot { it.isSynthetic }.forEach { constructor ->
                safeAfter(constructor, label = "$tag#MineAppSecurityView<init>") { param ->
                    (param.thisObject as? View)?.visibility = View.GONE
                }
                mounted++
            }
            viewClass.methodsNamed("checkShown").forEach { method ->
                safeBefore(method, label = "$tag#MineAppSecurityView.checkShown") { param ->
                    param.setResultValue(false)
                }
                mounted++
            }
            viewClass.methodsNamed("checkSettingSwitch").forEach { method ->
                safeBefore(method, label = "$tag#MineAppSecurityView.checkSettingSwitch") { param ->
                    param.setResultValue(false)
                }
                mounted++
            }
        }.onFailure {
            HookHelper.log("$tag: MineAppSecurityView hooks failed", it)
        }

        runCatching {
            val settingsUtils = MarketReflection.requireClass(SETTINGS_UTILS_CLASS, loader)
            settingsUtils.methodsNamed("isSupportAppSecurityCheck").forEach { method ->
                safeBefore(method, label = "$tag#SettingsUtils.isSupportAppSecurityCheck") { param ->
                    param.setResultValue(false)
                }
                mounted++
            }
        }.onFailure {
            HookHelper.log("$tag: SettingsUtils app security hook failed", it)
        }

        check(mounted > 0) { "missing app security anchors" }
    }

    private companion object {
        const val MINE_APP_SECURITY_VIEW_CLASS =
            "com.xiaomi.market.business_ui.main.mine.app_security.MineAppSecurityView"
        const val SETTINGS_UTILS_CLASS = "com.xiaomi.market.util.SettingsUtils"
    }
}
