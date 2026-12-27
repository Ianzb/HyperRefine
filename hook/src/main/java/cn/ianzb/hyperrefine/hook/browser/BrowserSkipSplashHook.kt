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

/**
 * 跳过浏览器开屏广告。
 *
 * 覆盖开屏广告请求、系统被动开屏支持判定与第三方白名单判定；
 * 各入口按类名可选挂载，全部缺失时安装失败（fail-closed）。
 *
 * 目标进程：`com.android.browser`。
 */
class BrowserSkipSplashHook : BaseHook() {

    override val key: String = BrowserEnhancementKeys.SKIP_SPLASH

    override fun init() {
        val loader = target.classLoader
        var mounted = 0

        fun mount(className: String, methodName: String, result: Any?) {
            val clazz = findClassOrNull(className, loader) ?: return
            clazz.methodsNamed(methodName).forEach { method ->
                try {
                    HookHelper.hookBefore(method) { param ->
                        try {
                            if (HookPrefs.getBoolean(key, false)) param.setResultValue(result)
                        } catch (t: Throwable) {
                            HookHelper.log("$tag: $methodName failed", t)
                        }
                    }
                    mounted++
                } catch (t: Throwable) {
                    HookHelper.log("$tag: hook $className.$methodName failed", t)
                }
            }
        }

        mount(SPLASH_ACTIVE_AD_MANAGER_CLASS, "requestAd", null)
        mount(SYSTEM_SPLASH_AD_CLASS, "getIsSupportPassiveSplashAd", false)
        mount(SPLASH_AD_MANAGER_CLASS, "shouldRequestThirdPartyAd", false)
        mount(SPLASH_AD_MANAGER_CLASS, "inWhiteList", true)

        if (mounted == 0) {
            throw IllegalStateException("$tag: no splash hooks mounted")
        }
        HookHelper.log("$tag: mounted $mounted splash hooks")
    }

    private companion object {
        const val SPLASH_ACTIVE_AD_MANAGER_CLASS = "com.android.browser.splash.SplashActiveAdManager"
        const val SYSTEM_SPLASH_AD_CLASS = "com.msa.sdk.core.splash.SystemSplashAd"
        const val SPLASH_AD_MANAGER_CLASS = "com.android.browser.splash.SplashAdManager"
    }
}
