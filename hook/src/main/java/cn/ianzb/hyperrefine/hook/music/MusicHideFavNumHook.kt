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
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore

class MusicHideFavNumHook : BaseHook() {
    override val key: String get() = MusicKeys.HIDE_FAV_NUM

    override fun init() {
        val loader = target.classLoader
        var mounted = 0

        runCatching {
            val mapper = findClassOrNull(SHELF_CARD_MAPPER_CLASS, loader) ?: return@runCatching
            mapper.methodsNamed("extractExtra").forEach { method ->
                safeAfter(method, label = "$tag#ShelfCard2Mapper.extractExtra") { param ->
                    when (val original = param.result) {
                        is LinkedHashMap<*, *> -> {
                            @Suppress("UNCHECKED_CAST")
                            val map = original as MutableMap<Any?, Any?>
                            map.remove("song_fav_num")
                            map.remove("song_fav_show")
                        }
                        is Map<*, *> -> {
                            if (original.containsKey("song_fav_num") || original.containsKey("song_fav_show")) {
                                @Suppress("UNCHECKED_CAST")
                                val copy = LinkedHashMap(original as Map<Any?, Any?>)
                                copy.remove("song_fav_num")
                                copy.remove("song_fav_show")
                                param.setResultValue(copy)
                            }
                        }
                    }
                }
                mounted++
            }
        }.onFailure {
            HookHelper.log("$tag: ShelfCard2Mapper.extractExtra hook failed", it)
        }

        runCatching {
            val favorNumData = findClassOrNull(FAVOR_NUM_DATA_CLASS, loader) ?: return@runCatching
            favorNumData.methodsNamed("getFavNum").forEach { method ->
                safeBefore(method, label = "$tag#FavorNumData.getFavNum") { param ->
                    param.setResultValue(null)
                }
                mounted++
            }
        }.onFailure {
            HookHelper.log("$tag: FavorNumData.getFavNum hook failed", it)
        }

        runCatching {
            val useCase = findClassOrNull(SONG_FAV_NUM_USE_CASE_CLASS, loader) ?: return@runCatching
            useCase.methodsNamed("fetch").forEach { method ->
                safeBefore(method, label = "$tag#SongFavNumUseCase.fetch") { param ->
                    param.setResultValue(emptyMap<String, String>())
                }
                mounted++
            }
        }.onFailure {
            HookHelper.log("$tag: SongFavNumUseCase.fetch hook failed", it)
        }

        check(mounted > 0) { "missing fav num anchors" }
    }

    private companion object {
        const val SHELF_CARD_MAPPER_CLASS = "com.tencent.qqmusiclite.data.mapper.ShelfCard2Mapper"
        const val FAVOR_NUM_DATA_CLASS =
            "com.tencent.qqmusiclite.data.repo.favor.GetSurpriseRepo\$FavorNumData"
        const val SONG_FAV_NUM_USE_CASE_CLASS =
            "com.tencent.qqmusiclite.usecase.favorSong.SongFavNumUseCase"
    }
}
