/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package cn.ianzb.hyperrefine.hook.browser

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import org.json.JSONObject
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 浏览器广告屏蔽（首页热榜 / 猜你想搜 / 应用下载广告 / 错误页推荐）。
 *
 * 偏好开关通过 DexKit 按精确偏好键定位无参布尔读取方法并短路为 `false`；
 * 其余广告入口按类名反射挂载，任一锚点缺失只跳过对应入口，全部缺失时安装失败（fail-closed）。
 *
 * 目标进程：`com.android.browser`。
 */
class BrowserAdBlockHook : BaseHook() {

    override val key: String = BrowserEnhancementKeys.AD_BLOCKER

    override fun useDexKit(): Boolean = true

    private val prefGetters = LinkedHashMap<String, Method>()

    override fun initDexKit(): Boolean {
        for (prefKey in AD_PREF_KEYS) {
            val method = optionalMember<Method>("adblock_$prefKey") { bridge ->
                BrowserPrefLookup.findBooleanGetter(bridge, prefKey)
                    ?: throw NoSuchMethodException("$tag: pref getter $prefKey not found")
            }
            if (method != null &&
                method.returnType == Boolean::class.javaPrimitiveType &&
                method.parameterCount == 0
            ) {
                prefGetters[prefKey] = method
            } else if (method != null) {
                HookHelper.log("$tag: ignore unexpected pref getter shape for $prefKey")
            }
        }
        return true
    }

    override fun init() {
        val loader = target.classLoader
        var mounted = 0

        prefGetters.forEach { (prefKey, method) ->
            try {
                HookHelper.hookBefore(method) { param ->
                    try {
                        if (HookPrefs.getBoolean(key, false)) param.setResultValue(false)
                    } catch (t: Throwable) {
                        HookHelper.log("$tag: $prefKey failed", t)
                    }
                }
                mounted++
            } catch (t: Throwable) {
                HookHelper.log("$tag: hook pref getter $prefKey failed", t)
            }
        }

        val adManager = findClassOrNull(AD_APP_DOWNLOAD_MANAGER_CLASS, loader)
        val check2Show = adManager
            ?.methodsNamed("check2Show")
            ?.filter {
                it.returnType == Boolean::class.javaPrimitiveType &&
                    !Modifier.isAbstract(it.modifiers) && !it.isBridge && !it.isSynthetic
            }
            ?.singleOrNull()
        if (check2Show != null) {
            try {
                HookHelper.hookBefore(check2Show) { param ->
                    try {
                        if (HookPrefs.getBoolean(key, false)) param.setResultValue(false)
                    } catch (t: Throwable) {
                        HookHelper.log("$tag: check2Show failed", t)
                    }
                }
                mounted++
            } catch (t: Throwable) {
                HookHelper.log("$tag: hook check2Show failed", t)
            }
        }

        val actionClass = findClassOrNull(DEFAULT_PAGE_INFO_ACTION_CLASS, loader)
        val dealAction = actionClass
            ?.methodsNamed("dealAction")
            ?.filter {
                it.returnType == String::class.java &&
                    !Modifier.isAbstract(it.modifiers) && !it.isBridge && !it.isSynthetic
            }
            ?.singleOrNull()
        if (dealAction != null) {
            try {
                HookHelper.hookAfter(dealAction) { param ->
                    try {
                        if (!HookPrefs.getBoolean(key, false)) return@hookAfter
                        val original = param.result as? String ?: return@hookAfter
                        val patched = runCatching {
                            JSONObject(original).apply {
                                put("guessYouWantSwitch", false)
                                put("realTimeHotSpotSwitch", false)
                                put("errorPageFeedSwitch", 0)
                                put("errorPageSearchSwitch", 0)
                            }.toString()
                        }.getOrNull() ?: return@hookAfter
                        param.result = patched
                    } catch (t: Throwable) {
                        HookHelper.log("$tag: dealAction patch failed", t)
                    }
                }
                mounted++
            } catch (t: Throwable) {
                HookHelper.log("$tag: hook dealAction failed", t)
            }
        }

        val errorPageFeed = findClassOrNull(ERROR_PAGE_FEED_CLASS, loader)
        if (errorPageFeed != null) {
            listOf("isErrorPageFeed", "isErrorPageSearch").forEach { methodName ->
                errorPageFeed.methodsNamed(methodName)
                    .filter {
                        it.returnType == Boolean::class.javaPrimitiveType && it.parameterCount == 0 &&
                            !Modifier.isAbstract(it.modifiers) && !it.isBridge && !it.isSynthetic
                    }
                    .forEach { method ->
                        try {
                            HookHelper.hookBefore(method) { param ->
                                try {
                                    if (HookPrefs.getBoolean(key, false)) {
                                        param.setResultValue(false)
                                    }
                                } catch (t: Throwable) {
                                    HookHelper.log("$tag: $methodName failed", t)
                                }
                            }
                            mounted++
                        } catch (t: Throwable) {
                            HookHelper.log("$tag: hook $methodName failed", t)
                        }
                    }
            }
        }

        if (mounted == 0) {
            throw IllegalStateException("$tag: no ad block anchors mounted")
        }
        HookHelper.log("$tag: mounted $mounted ad block anchors")
    }

    private companion object {
        const val AD_APP_DOWNLOAD_MANAGER_CLASS = "com.android.browser.ad.AdAppDownloadManager"
        const val DEFAULT_PAGE_INFO_ACTION_CLASS =
            "com.android.browser.hybrid.action.search.GetDefaultPageInfoAction"
        const val ERROR_PAGE_FEED_CLASS =
            "miui.browser.video.player.provider.InfoFlowConfigBean\$Experiment\$ErrorPageFeed"

        val AD_PREF_KEYS = listOf(
            "default_page_real_time_hot_spot_switch",
            "default_page_guess_you_want_switch",
            "ad_app_download_exit_switch",
            "ad_app_download_push_switch",
            "ad_app_download_home_switch",
        )
    }
}
