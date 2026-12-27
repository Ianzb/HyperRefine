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
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Modifier

class MusicBlockUpdateHook : BaseHook() {
    override val key: String get() = MusicKeys.BLOCK_UPDATE

    override fun init() {
        val loader = target.classLoader
        var mounted = 0

        runCatching {
            val viewModel = findClassOrNull(MAIN_VIEW_MODEL_CLASS, loader) ?: return@runCatching
            val field = viewModel.fieldOrNull("hasCheckUpdate") ?: return@runCatching
            check(Modifier.isStatic(field.modifiers)) { "hasCheckUpdate is not static" }
            field.set(null, true)
            mounted++
        }.onFailure {
            HookHelper.log("$tag: MainActivityViewModel.hasCheckUpdate hook failed", it)
        }

        runCatching {
            val updateInfo = findClassOrNull(UPDATE_INFO_CLASS, loader) ?: return@runCatching
            updateInfo.methodsNamed("isNeedUpdate").forEach { method ->
                safeBefore(method, label = "$tag#UpdateInfo.isNeedUpdate") { param ->
                    param.setResultValue(false)
                }
                mounted++
            }
        }.onFailure {
            HookHelper.log("$tag: UpdateInfo.isNeedUpdate hook failed", it)
        }

        check(mounted > 0) { "missing update anchors" }
    }

    private companion object {
        const val MAIN_VIEW_MODEL_CLASS =
            "com.tencent.qqmusiclite.activity.main.viewmodel.MainActivityViewModel"
        const val UPDATE_INFO_CLASS = "com.tencent.qqmusiclite.business.update.UpdateInfo"
    }
}
