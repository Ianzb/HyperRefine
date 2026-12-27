/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) 2026 HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package cn.ianzb.hyperrefine.hook.music

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Modifier

class MusicSkipSplashHook : BaseHook() {
    override val key: String get() = MusicKeys.SKIP_SPLASH

    override fun init() {
        val loader = target.classLoader
        val enableClass = findClassOrNull(ENABLE_CLASS, loader)
            ?: throw IllegalStateException("missing anchor class: $ENABLE_CLASS")
        val valueOf = enableClass.methodOrNull("valueOf", String::class.java)
            ?: throw IllegalStateException("missing anchor method: $ENABLE_CLASS#valueOf")
        check(Modifier.isStatic(valueOf.modifiers)) { "Enable.valueOf is not static" }
        val disableVip = runCatching { valueOf.invoke(null, "DISABLE_VIP") }.getOrNull()
            ?: throw IllegalStateException("missing Enable.DISABLE_VIP")

        val amsGlobal = findClassOrNull(AMS_GLOBAL_CLASS, loader)
            ?: throw IllegalStateException("missing anchor class: $AMS_GLOBAL_CLASS")
        val isNeedAd = amsGlobal.methodsNamed("isNeedAd").firstOrNull()
            ?: throw IllegalStateException("missing anchor method: $AMS_GLOBAL_CLASS#isNeedAd")
        val isNeedSplashAd = amsGlobal.methodsNamed("isNeedSplashAd").firstOrNull()
            ?: throw IllegalStateException("missing anchor method: $AMS_GLOBAL_CLASS#isNeedSplashAd")

        safeBefore(isNeedAd, label = "$tag#isNeedAd") { param ->
            param.setResultValue(disableVip)
        }
        safeBefore(isNeedSplashAd, label = "$tag#isNeedSplashAd") { param ->
            param.setResultValue(disableVip)
        }
    }

    private companion object {
        const val ENABLE_CLASS = "com.tencent.qqmusiclite.business.splashad.data.enums.Enable"
        const val AMS_GLOBAL_CLASS = "com.tencent.qqmusiclite.business.splashad.ams.AmsGlobal"
    }
}
