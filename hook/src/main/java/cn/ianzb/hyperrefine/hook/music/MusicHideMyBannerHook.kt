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
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeBefore

class MusicHideMyBannerHook : BaseHook() {
    override val key: String get() = MusicKeys.HIDE_MY_BANNER

    override fun init() {
        val clazz = findClassOrNull(MY_VIEW_MODEL_CLASS, target.classLoader)
            ?: throw IllegalStateException("missing anchor class: $MY_VIEW_MODEL_CLASS")
        val methods = clazz.methodsNamed("getMyBannerCard")
        check(methods.isNotEmpty()) { "missing anchor method: $MY_VIEW_MODEL_CLASS#getMyBannerCard" }
        methods.forEach { method ->
            safeBefore(method, label = "$tag#getMyBannerCard") { param ->
                param.setResultValue(null)
            }
        }
    }

    private companion object {
        const val MY_VIEW_MODEL_CLASS = "com.tencent.qqmusiclite.fragment.my.MyViewModel"
    }
}
