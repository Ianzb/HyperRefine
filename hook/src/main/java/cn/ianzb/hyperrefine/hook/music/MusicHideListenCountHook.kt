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
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeBefore

class MusicHideListenCountHook : BaseHook() {
    override val key: String get() = MusicKeys.HIDE_LISTEN_COUNT

    override fun init() {
        val loader = target.classLoader
        val clazz = findClassOrNull(PLAY_HISTORY_REPO_CLASS, loader)
            ?: throw IllegalStateException("missing anchor class: $PLAY_HISTORY_REPO_CLASS")
        val methods = clazz.methodsNamed("shouldShowPlayCountAndGetPlayCount")
        check(methods.isNotEmpty()) {
            "missing anchor method: $PLAY_HISTORY_REPO_CLASS#shouldShowPlayCountAndGetPlayCount"
        }
        val pairClass = findClassOrNull("kotlin.Pair", loader) ?: Pair::class.java
        val cachedResult = runCatching {
            Reflect.newInstance(pairClass, false, "")
        }.getOrElse { Pair(false, "") }
        methods.forEach { method ->
            safeBefore(method, label = "$tag#shouldShowPlayCountAndGetPlayCount") { param ->
                param.setResultValue(cachedResult)
            }
        }
    }

    private companion object {
        const val PLAY_HISTORY_REPO_CLASS =
            "com.tencent.qqmusiclite.data.repo.playhistory.PlayHistoryRepo"
    }
}
