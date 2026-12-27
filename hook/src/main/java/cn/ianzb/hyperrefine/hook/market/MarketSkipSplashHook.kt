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
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeBefore

class MarketSkipSplashHook : BaseHook() {
    override val key: String get() = MarketKeys.SKIP_SPLASH

    override fun init() {
        val loader = target.classLoader
        val splashManager = MarketReflection.requireClass(SPLASH_MANAGER_CLASS, loader)
        val tryAdSplash = splashManager.methodsNamed("tryAdSplash").firstOrNull()
            ?: throw IllegalStateException("missing anchor method: $SPLASH_MANAGER_CLASS#tryAdSplash")
        val notifySplashDismiss = splashManager.methodsNamed("notifySplashDismiss").firstOrNull()

        splashManager.methodsNamed("needShowSplash").forEach { method ->
            if (method.parameterTypes.size == 1 && method.parameterTypes[0] == Activity::class.java) {
                safeBefore(method, label = "$tag#needShowSplash") { param ->
                    if (param.args.size == 1 && Activity::class.java.isInstance(param.args[0])) {
                        param.setResultValue(false)
                    }
                }
            }
        }

        safeBefore(tryAdSplash, label = "$tag#tryAdSplash") { param ->
            param.setResultValue(null)
        }

        splashManager.methodsNamed("trySplashWhenApplicationForeground").forEach { method ->
            safeBefore(method, label = "$tag#trySplashWhenApplicationForeground") { param ->
                notifySplashDismiss?.let { dismiss ->
                    runCatching { dismiss.invoke(param.thisObject) }
                }
                param.setResultValue(null)
            }
        }

        runCatching {
            val tabActivity = findClassOrNull(MARKET_TAB_ACTIVITY_CLASS, loader) ?: return@runCatching
            tabActivity.methodsNamed("trySplash").forEach { method ->
                safeBefore(method, label = "$tag#MarketTabActivity.trySplash") { param ->
                    param.setResultValue(null)
                }
            }
        }.onFailure {
            HookHelper.log("$tag: optional MarketTabActivity trySplash hook failed", it)
        }
    }

    private companion object {
        const val SPLASH_MANAGER_CLASS = "com.xiaomi.market.ui.splash.SplashManager"
        const val MARKET_TAB_ACTIVITY_CLASS = "com.xiaomi.market.business_ui.main.MarketTabActivity"
    }
}
