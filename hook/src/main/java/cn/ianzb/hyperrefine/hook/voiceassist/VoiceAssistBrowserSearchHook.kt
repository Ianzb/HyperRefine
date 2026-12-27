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
package cn.ianzb.hyperrefine.hook.voiceassist

import android.content.Intent
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.search.BrowserSearchIntents
import cn.ianzb.hyperrefine.hook.search.WebSearchPolicy
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 超级小爱搜索改用浏览器打开。
 *
 * 8.4.30 的 `IntentUtils` 混淆类通过 `sendIntentInner` 向浏览器发送搜索地址；
 * 用唯一错误文案 `"sendIntentInner fail because empty type"` 定位静态 `int` 返回方法，
 * 只拦截 `activity` + `com.android.browser` 且地址含 `word` / `bd_ck` 的搜索请求。
 */
class VoiceAssistBrowserSearchHook : BaseHook() {

    override val key: String = VoiceAssistKeys.BROWSER_SEARCH

    override fun useDexKit(): Boolean = true

    private var openBrowserMethod: Method? = null

    override fun initDexKit(): Boolean {
        val method = requiredMember<Method>("open_browser") { bridge ->
            bridge.findMethod {
                matcher {
                    usingStrings("sendIntentInner fail because empty type")
                    returnType(Int::class.javaPrimitiveType!!)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: open browser method not unique")
        }
        check(
            Modifier.isStatic(method.modifiers) &&
                method.returnType == Int::class.javaPrimitiveType &&
                method.parameterCount == 6 &&
                method.parameterTypes[0] == Intent::class.java &&
                method.parameterTypes[1] == String::class.java &&
                method.parameterTypes[2] == String::class.java &&
                method.parameterTypes[3] == String::class.java &&
                method.parameterTypes[4] == Int::class.javaPrimitiveType &&
                method.parameterTypes[5] == String::class.java &&
                !Modifier.isAbstract(method.modifiers) &&
                !Modifier.isNative(method.modifiers)
        ) { "$tag: unexpected open browser method signature: $method" }
        method.isAccessible = true
        openBrowserMethod = method
        return true
    }

    override fun init() {
        val method = openBrowserMethod
            ?: throw IllegalStateException("$tag: open browser method unresolved")
        safeBefore(method, label = "${tag}_open_browser") { param ->
            if (!HookPrefs.getBoolean(VoiceAssistKeys.BROWSER_SEARCH, false)) return@safeBefore
            val intent = param.args.getOrNull(0) as? Intent ?: return@safeBefore
            if (param.args.getOrNull(1) != "activity") return@safeBefore
            if (param.args.getOrNull(3) != "com.android.browser") return@safeBefore
            val query = WebSearchPolicy.extractQueryFromXiaoAiSearchUrl(intent.dataString)
                ?: return@safeBefore
            val target = WebSearchPolicy.plan(
                query = query,
                engine = HookPrefs.getString(
                    VoiceAssistKeys.BROWSER_SEARCH_ENGINE,
                    WebSearchPolicy.ENGINE_SYSTEM,
                ),
                customUrl = HookPrefs.getString(VoiceAssistKeys.BROWSER_SEARCH_CUSTOM_URL, ""),
            ) ?: return@safeBefore
            val newIntent = BrowserSearchIntents.create(target)
            val intentUri = newIntent.toUri(Intent.URI_INTENT_SCHEME)
            param.setArg(0, newIntent)
            param.setArg(2, intentUri)
            HookHelper.log("$tag: redirected XiaoAi browser search")
        }
    }
}
