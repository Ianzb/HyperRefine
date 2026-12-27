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
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import java.lang.reflect.Modifier

/**
 * 同步 WebView User-Agent metadata：桌面 UA（`Linux x86_64`）时把 `MOBILE` 置为 `false`，
 * Android 移动 UA 时清空覆盖。
 *
 * `setUserAgentMetadataFromMap` 在部分版本不存在，缺失时只保留 UA 写入监听。
 *
 * 目标进程：`com.android.browser`。
 */
class BrowserSyncUserAgentMetadataHook : BaseHook() {

    override val key: String = BrowserEnhancementKeys.SYNC_USER_AGENT_METADATA

    override fun init() {
        val loader = target.classLoader
        val awSettings = findClassOrNull(AW_SETTINGS_CLASS, loader)
            ?: throw ClassNotFoundException(AW_SETTINGS_CLASS)
        val setUserAgentString = awSettings.methodOrNull("setUserAgentString", String::class.java)
            ?: throw NoSuchMethodException("$AW_SETTINGS_CLASS.setUserAgentString(String)")
        check(
            !Modifier.isStatic(setUserAgentString.modifiers) &&
                setUserAgentString.returnType == Void.TYPE
        ) { "$tag: unexpected setUserAgentString signature" }

        val setUserAgentMetadata = awSettings.methodsNamed("setUserAgentMetadataFromMap")
            .firstOrNull {
                it.parameterCount == 1 && Map::class.java.isAssignableFrom(it.parameterTypes[0])
            }

        try {
            HookHelper.hookAfter(setUserAgentString) { param ->
                try {
                    if (!HookPrefs.getBoolean(key, false)) return@hookAfter
                    val userAgent = param.args.getOrNull(0) as? String
                    val metadataOverrides: Map<String, Any>? = when {
                        userAgent != null && userAgent.contains("Linux x86_64") ->
                            mapOf<String, Any>(MOBILE_METADATA_KEY to false)
                        userAgent != null && userAgent.contains("Android") &&
                            userAgent.contains("Mobile") -> emptyMap<String, Any>()
                        else -> null
                    }
                    if (metadataOverrides != null && setUserAgentMetadata != null) {
                        val owner = param.thisObject ?: return@hookAfter
                        runCatching { setUserAgentMetadata.invoke(owner, metadataOverrides) }
                            .onFailure { HookHelper.log("$tag: setUserAgentMetadataFromMap failed", it) }
                    }
                } catch (t: Throwable) {
                    HookHelper.log("$tag: sync user agent metadata failed", t)
                }
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: hook setUserAgentString failed", t)
        }
    }

    private companion object {
        const val AW_SETTINGS_CLASS = "org.chromium.android_webview.AwSettings"
        const val MOBILE_METADATA_KEY = "MOBILE"
    }
}
