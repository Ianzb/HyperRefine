/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.settings

import android.content.Context
import android.content.Intent
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.browser.BrowserKeys
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter

/** 路由管理页跳转条件纯判定。 */
internal object RouterPolicy {
    const val ROUTER_UTILS_CLASS = "com.android.settings.wifi.XiaomiRouterUtils"
    const val ROUTER_METHOD = "showManageRouter"
    private const val ACTION_VIEW = "android.intent.action.VIEW"

    /** 单行内同时命中来源类与方法名，且限制在前 60 帧内，避免跨行拼接误判。 */
    fun hasCallerFrame(stackLines: List<String>): Boolean {
        val limit = minOf(stackLines.size, 60)
        for (i in 0 until limit) {
            val line = stackLines[i]
            if (line.contains(ROUTER_UTILS_CLASS) && line.contains(ROUTER_METHOD)) return true
        }
        return false
    }

    fun shouldReplaceRouterIntent(
        action: String?,
        scheme: String?,
        host: String?,
        hasWhitespace: Boolean,
        stackLines: List<String>,
    ): Boolean =
        action == ACTION_VIEW &&
            (scheme == "http" || scheme == "https") &&
            !host.isNullOrBlank() &&
            !hasWhitespace &&
            hasCallerFrame(stackLines)
}

/**
 * 使用系统默认浏览器打开小米路由管理页。
 *
 * 原方法 `openwifi.Utils.getDefaultBrowserPkgIntent(Context, Intent)Intent` 会把传入 Intent 的包名改成
 * 内置浏览器（国行为 `com.android.browser`）。after 中核对 `ACTION_VIEW`、http(s) 地址与
 * `XiaomiRouterUtils.showManageRouter` 栈帧来源后，换成不含 package/component 的全新 VIEW Intent。
 */
class RouterDefaultBrowserHook : BaseHook() {

    override val key: String = BrowserKeys.ROUTER_SETTINGS

    override fun init() {
        val utilityClass = findClassOrNull("com.android.settings.wifi.openwifi.Utils", target.classLoader)
            ?: throw IllegalStateException("$tag: openwifi.Utils not found")
        val method = utilityClass.methodOrNull(
            "getDefaultBrowserPkgIntent",
            Context::class.java,
            Intent::class.java,
        ) ?: throw IllegalStateException("$tag: getDefaultBrowserPkgIntent not found")
        check(
            method.returnType == Intent::class.java &&
                method.parameterTypes.contentEquals(arrayOf(Context::class.java, Intent::class.java)),
        ) { "$tag: unexpected getDefaultBrowserPkgIntent signature" }

        safeAfter(method, label = "router_default_browser") { param ->
            if (!HookPrefs.getBoolean(key, true)) return@safeAfter
            val intent = param.result as? Intent ?: return@safeAfter
            val data = intent.data ?: return@safeAfter
            val normalizedUri = data.normalizeScheme()
            val stackLines = Thread.currentThread().stackTrace.take(60).map { element ->
                "${element.className}.${element.methodName}"
            }
            val uriText = normalizedUri.toString()
            val replace = RouterPolicy.shouldReplaceRouterIntent(
                action = intent.action,
                scheme = normalizedUri.scheme,
                host = normalizedUri.host,
                hasWhitespace = uriText.any { it.isWhitespace() },
                stackLines = stackLines,
            )
            if (!replace) return@safeAfter

            val newIntent = Intent(Intent.ACTION_VIEW, normalizedUri)
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .setFlags(intent.flags)
            // 新 Intent 从未设置 package 或 component，确保交给系统默认浏览器处理。
            param.result = newIntent
        }
    }
}
