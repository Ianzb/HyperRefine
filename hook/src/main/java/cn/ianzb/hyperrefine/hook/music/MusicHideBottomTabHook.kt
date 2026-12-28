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
import java.lang.reflect.Modifier

class MusicHideBottomTabHook(enabledKeys: List<String>) : BaseHook() {
    override val key: String = enabledKeys.firstOrNull() ?: MusicKeys.HIDE_TAB_LONG_AUDIO
    override val keys: List<String> = enabledKeys.ifEmpty { listOf(key) }

    override fun init() {
        val loader = target.classLoader
        var mounted = 0

        runCatching {
            val concise = findClassOrNull(CONCISE_MODE_CLASS, loader) ?: return@runCatching
            concise.methodsNamed("shouldShowBottomLongAudioTab")
                .filter { method ->
                    !Modifier.isStatic(method.modifiers) &&
                        method.returnType == Boolean::class.javaPrimitiveType &&
                        !Modifier.isAbstract(method.modifiers) && !method.isBridge && !method.isSynthetic
                }
                .forEach { method ->
                    safeBefore(method, label = "$tag#shouldShowBottomLongAudioTab") { param ->
                        if (HookPrefs.getBoolean(MusicKeys.HIDE_TAB_LONG_AUDIO, false)) {
                            param.setResultValue(false)
                        }
                    }
                    mounted++
                }
            concise.methodsNamed("shouldShowBottomQuickPlayTab")
                .filter { method ->
                    !Modifier.isStatic(method.modifiers) &&
                        method.returnType == Boolean::class.javaPrimitiveType &&
                        !Modifier.isAbstract(method.modifiers) && !method.isBridge && !method.isSynthetic
                }
                .forEach { method ->
                    safeBefore(method, label = "$tag#shouldShowBottomQuickPlayTab") { param ->
                        if (HookPrefs.getBoolean(MusicKeys.HIDE_TAB_QUICK_PLAY, false)) {
                            param.setResultValue(false)
                        }
                    }
                    mounted++
                }
            concise.methodsNamed("shouldShowBottomFreeModeTab")
                .filter { method ->
                    !Modifier.isStatic(method.modifiers) &&
                        method.returnType == Boolean::class.javaPrimitiveType &&
                        !Modifier.isAbstract(method.modifiers) && !method.isBridge && !method.isSynthetic
                }
                .forEach { method ->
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
            val getTabs = baseHome.methodsNamed("getTabs")
                .filter { method ->
                    !Modifier.isStatic(method.modifiers) &&
                        method.parameterTypes.isEmpty() &&
                        List::class.java.isAssignableFrom(method.returnType) &&
                        !Modifier.isAbstract(method.modifiers) && !method.isBridge && !method.isSynthetic
                }
                .singleOrNull()
                ?: return@runCatching
            val updateTabs = baseHome.methodsNamed("updateTabs")
                .filter { method ->
                    !Modifier.isStatic(method.modifiers) &&
                        !Modifier.isAbstract(method.modifiers) && !method.isBridge && !method.isSynthetic &&
                        method.parameterTypes.size == 1 &&
                        isBooleanType(method.parameterTypes[0])
                }
                .singleOrNull()
                ?: return@runCatching
            val tabIdField = findClassOrNull(TOP_TAB_CLASS, loader)?.fieldOrNull("id")
                ?.takeIf { !Modifier.isStatic(it.modifiers) && isNumericType(it.type) }
                ?: return@runCatching
            safeAfter(updateTabs, label = "$tag#BaseHomeFragment.updateTabs") { param ->
                val self = param.thisObject ?: return@safeAfter
                val kegeEnabled = param.args.getOrNull(0) == true
                @Suppress("UNCHECKED_CAST")
                val tabs = runCatching { getTabs.invoke(self) }.getOrNull() as? MutableList<Any?>
                    ?: return@safeAfter
                val hideLongAudio = HookPrefs.getBoolean(MusicKeys.HIDE_TAB_LONG_AUDIO, false)
                val hideQuickPlay = HookPrefs.getBoolean(MusicKeys.HIDE_TAB_QUICK_PLAY, false)
                val filtered = tabs.filter { tab ->
                    val id = (runCatching { tabIdField.get(tab) }.getOrNull() as? Number)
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

    private fun isBooleanType(type: Class<*>): Boolean =
        type == Boolean::class.javaPrimitiveType || type == java.lang.Boolean::class.java

    private fun isNumericType(type: Class<*>): Boolean =
        type == Int::class.javaPrimitiveType || Number::class.java.isAssignableFrom(type)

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
