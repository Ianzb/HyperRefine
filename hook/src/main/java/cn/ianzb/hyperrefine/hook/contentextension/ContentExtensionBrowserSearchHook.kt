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
package cn.ianzb.hyperrefine.hook.contentextension

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.search.BrowserSearchIntents
import cn.ianzb.hyperrefine.hook.search.WebSearchPolicy
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Modifier

/** 传送门搜索改用所选浏览器打开结果。 */
class ContentExtensionBrowserSearchHook : BaseHook() {

    override val key: String = ContentExtensionKeys.BROWSER_SEARCH

    override fun init() {
        val loader = target.classLoader
        val appsUtils = findClassOrNull("com.miui.contentextension.utils.AppsUtils", loader)
            ?: throw ClassNotFoundException("com.miui.contentextension.utils.AppsUtils")
        val openGlobalSearch = appsUtils.methodOrNull(
            "openGlobalSearch",
            Context::class.java,
            String::class.java,
            String::class.java,
        ) ?: throw NoSuchMethodException("AppsUtils.openGlobalSearch(Context, String, String)")
        check(
            Modifier.isStatic(openGlobalSearch.modifiers) &&
                openGlobalSearch.returnType == Void.TYPE &&
                !Modifier.isAbstract(openGlobalSearch.modifiers) &&
                !Modifier.isNative(openGlobalSearch.modifiers) &&
                !openGlobalSearch.isBridge &&
                !openGlobalSearch.isSynthetic
        ) { "$tag: unexpected AppsUtils.openGlobalSearch signature" }

        safeBefore(openGlobalSearch, label = "${tag}_openGlobalSearch") { param ->
            if (!HookPrefs.getBoolean(ContentExtensionKeys.BROWSER_SEARCH, false)) return@safeBefore
            val context = param.args.getOrNull(0) as? Context ?: return@safeBefore
            val query = param.args.getOrNull(1) as? String ?: return@safeBefore
            val target = WebSearchPolicy.plan(
                query = query,
                engine = HookPrefs.getString(
                    ContentExtensionKeys.BROWSER_SEARCH_ENGINE,
                    WebSearchPolicy.ENGINE_SYSTEM,
                ),
                customUrl = HookPrefs.getString(ContentExtensionKeys.BROWSER_SEARCH_CUSTOM_URL, ""),
            ) ?: return@safeBefore
            val intent = BrowserSearchIntents.create(target)
            val started = runCatching { context.startActivity(intent) }
                .onFailure { HookHelper.log("$tag: launch browser search failed", it) }
                .isSuccess
            if (started) {
                param.setResultValue(null)
            }
        }
    }
}
