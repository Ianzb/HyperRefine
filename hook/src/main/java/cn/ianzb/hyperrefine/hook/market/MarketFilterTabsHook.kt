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

import android.app.Activity
import android.view.View
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeAfter

class MarketFilterTabsHook : BaseHook() {
    override val key: String get() = MarketKeys.FILTER_TAB_ENABLE

    override fun init() {
        val loader = target.classLoader
        val tabInfoClass = MarketReflection.requireClass(TAB_INFO_CLASS, loader)
        val fromJson = tabInfoClass.methodsNamed("fromJSON").firstOrNull { it.parameterTypes.size == 1 }
            ?: throw IllegalStateException("missing anchor method: $TAB_INFO_CLASS#fromJSON")
        val tagField = tabInfoClass.fieldOrNull("tag")
            ?: throw IllegalStateException("missing anchor field: $TAB_INFO_CLASS#tag")
        check(tagField.type == String::class.java) { "unexpected tag field type: ${tagField.type.name}" }

        safeAfter(fromJson, label = "$tag#TabInfo.fromJSON") { param ->
            val list = param.result as? List<*> ?: return@safeAfter
            val filtered = list.filter { item ->
                val tag = runCatching { tagField.get(item) as? String }.getOrNull()
                    ?: return@filter true
                shouldKeepTag(tag)
            }
            param.setResultValue(filtered)
        }

        installTabContainerHook(loader)
    }

    private fun shouldKeepTag(tag: String): Boolean {
        val ignoreRestrict = HookPrefs.getBoolean(MarketKeys.FILTER_TAB_IGNORE_RESTRICT, false)
        val showHome = !HookPrefs.getBoolean(MarketKeys.HIDE_TAB_HOME, false)
        val showGame = !HookPrefs.getBoolean(MarketKeys.HIDE_TAB_GAME, false)
        val showRank = !HookPrefs.getBoolean(MarketKeys.HIDE_TAB_RANK, false)
        val showAgent = !HookPrefs.getBoolean(MarketKeys.HIDE_TAB_AGENT, false)
        val showAppAssemble = !HookPrefs.getBoolean(MarketKeys.HIDE_TAB_APP_ASSEMBLE, false)
        val showMiniGame = !HookPrefs.getBoolean(MarketKeys.HIDE_TAB_MINI_GAME, false)
        val showMine = !HookPrefs.getBoolean(MarketKeys.HIDE_TAB_MINE, false)
        val showOthers = !HookPrefs.getBoolean(MarketKeys.HIDE_TAB_OTHERS, false)
        return when {
            tag.startsWith("native_market_home") -> !ignoreRestrict || showHome
            tag.startsWith("native_market_game") -> showGame
            tag.startsWith("native_market_rank") -> showRank
            tag.startsWith("native_market_agent") -> showAgent
            tag.startsWith("native_app_assemble") || tag.startsWith("native_market_video") -> showAppAssemble
            tag.startsWith("native_market_quick_game") -> showMiniGame
            tag.startsWith("native_market_mine") -> !ignoreRestrict || showMine
            else -> showOthers
        }
    }

    private fun visibleTabCount(): Int {
        var visible = 0
        if (!HookPrefs.getBoolean(MarketKeys.HIDE_TAB_HOME, false)) visible++
        if (!HookPrefs.getBoolean(MarketKeys.HIDE_TAB_GAME, false)) visible++
        if (!HookPrefs.getBoolean(MarketKeys.HIDE_TAB_RANK, false)) visible++
        if (!HookPrefs.getBoolean(MarketKeys.HIDE_TAB_AGENT, false)) visible++
        if (!HookPrefs.getBoolean(MarketKeys.HIDE_TAB_APP_ASSEMBLE, false)) visible++
        if (!HookPrefs.getBoolean(MarketKeys.HIDE_TAB_MINI_GAME, false)) visible++
        if (!HookPrefs.getBoolean(MarketKeys.HIDE_TAB_MINE, false)) visible++
        return visible
    }

    private fun installTabContainerHook(loader: ClassLoader?) {
        runCatching {
            val wrapper = findClassOrNull(
                "com.xiaomi.market.ui.DoubleTabProxyActivityWrapper",
                loader,
            ) ?: return@runCatching
            val setTabContainer = wrapper.methodsNamed("setTabContainer").firstOrNull() ?: return@runCatching
            val activityField = wrapper.fieldOrNull("mActivity") ?: return@runCatching
            var containerId = 0
            safeAfter(setTabContainer, label = "$tag#setTabContainer") { param ->
                if (!HookPrefs.getBoolean(MarketKeys.FILTER_TAB_IGNORE_RESTRICT, false)) return@safeAfter
                if (visibleTabCount() != 1) return@safeAfter
                val self = param.thisObject ?: return@safeAfter
                val activity = runCatching { activityField.get(self) as? Activity }.getOrNull()
                    ?: return@safeAfter
                if (containerId == 0) {
                    containerId = activity.resources.getIdentifier(
                        "tab_container_layout",
                        "id",
                        MarketKeys.TARGET_PACKAGE,
                    )
                }
                if (containerId != 0) {
                    activity.findViewById<View>(containerId)?.visibility = View.GONE
                }
            }
        }.onFailure {
            HookHelper.log("$tag: optional setTabContainer hook failed", it)
        }
    }

    private companion object {
        const val TAB_INFO_CLASS = "com.xiaomi.market.model.TabInfo"
    }
}
