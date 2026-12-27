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
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore

class MusicHideBottomTabHook(enabledKeys: List<String>) : BaseHook() {
    override val key: String = enabledKeys.firstOrNull() ?: MusicKeys.HIDE_TAB_LONG_AUDIO
    override val keys: List<String> = enabledKeys.ifEmpty { listOf(key) }

    override fun init() {
        val loader = target.classLoader
        var mounted = 0

        runCatching {
            val concise = findClassOrNull(CONCISE_MODE_CLASS, loader) ?: return@runCatching
            concise.methodsNamed("shouldShowBottomLongAudioTab").forEach { method ->
                safeBefore(method, label = "$tag#shouldShowBottomLongAudioTab") { param ->
                    if (HookPrefs.getBoolean(MusicKeys.HIDE_TAB_LONG_AUDIO, false)) {
                        param.setResultValue(false)
                    }
                }
                mounted++
            }
            concise.methodsNamed("shouldShowBottomQuickPlayTab").forEach { method ->
                safeBefore(method, label = "$tag#shouldShowBottomQuickPlayTab") { param ->
                    if (HookPrefs.getBoolean(MusicKeys.HIDE_TAB_QUICK_PLAY, false)) {
                        param.setResultValue(false)
                    }
                }
                mounted++
            }
            concise.methodsNamed("shouldShowBottomFreeModeTab").forEach { method ->
                safeBefore(method, label = "$tag#shouldShowBottomFreeModeTab") { param ->
                    if (HookPrefs.getBoolean(MusicKeys.HIDE_TAB_FREE_MODE, false)) {
                        param.setResultValue(false)
                    }
                }
                mounted++
            }
        }.onFailure {
            HookHelper.log("$tag: ConciseModeManager hooks failed", it)
        }

        runCatching {
            val baseHome = findClassOrNull(BASE_HOME_FRAGMENT_CLASS, loader) ?: return@runCatching
            val getTabs = baseHome.methodsNamed("getTabs").firstOrNull { it.parameterTypes.isEmpty() }
                ?: return@runCatching
            val updateTabs = baseHome.methodsNamed("updateTabs").firstOrNull() ?: return@runCatching
            val tabIdField = findClassOrNull(TOP_TAB_CLASS, loader)?.fieldOrNull("id")
            safeAfter(updateTabs, label = "$tag#BaseHomeFragment.updateTabs") { param ->
                val self = param.thisObject ?: return@safeAfter
                val kegeEnabled = param.args.getOrNull(0) == true
                @Suppress("UNCHECKED_CAST")
                val tabs = runCatching { getTabs.invoke(self) }.getOrNull() as? MutableList<Any?>
                    ?: return@safeAfter
                val hideLongAudio = HookPrefs.getBoolean(MusicKeys.HIDE_TAB_LONG_AUDIO, false)
                val hideQuickPlay = HookPrefs.getBoolean(MusicKeys.HIDE_TAB_QUICK_PLAY, false)
                val filtered = tabs.filter { tab ->
                    val id = (tabIdField?.let { field -> runCatching { field.get(tab) }.getOrNull() } as? Number)
                        ?.toInt() ?: return@filter true
                    when (id) {
                        TOP_TAB_HOME_ID -> true
                        TOP_TAB_KEGE_ID -> kegeEnabled
                        TOP_TAB_LONG_AUDIO_ID -> !hideLongAudio
                        TOP_TAB_QUICK_PLAY_ID -> !hideQuickPlay
                        else -> true
                    }
                }
                tabs.clear()
                tabs.addAll(filtered)
            }
            mounted++
        }.onFailure {
            HookHelper.log("$tag: BaseHomeFragment updateTabs hook failed", it)
        }

        check(mounted > 0) { "missing bottom tab anchors" }
    }

    private companion object {
        const val CONCISE_MODE_CLASS = "com.tencent.qqmusiclite.util.ConciseModeManager"
        const val BASE_HOME_FRAGMENT_CLASS = "com.tencent.qqmusiclite.fragment.home.BaseHomeFragment"
        const val TOP_TAB_CLASS = "com.tencent.qqmusiclite.data.dto.shelfcard2.TopTab"
        const val TOP_TAB_HOME_ID = 1
        const val TOP_TAB_KEGE_ID = 2
        const val TOP_TAB_LONG_AUDIO_ID = 3
        const val TOP_TAB_QUICK_PLAY_ID = 4
    }
}
