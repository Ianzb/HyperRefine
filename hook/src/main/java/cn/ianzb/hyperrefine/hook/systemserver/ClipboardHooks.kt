/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemserver

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.parsePackageSet
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore

/** 剪贴板后台读取白名单纯判定逻辑（不依赖 Android 类，便于 JVM 单测）。 */
internal object ClipboardWhitelistPolicy {

    /**
     * 仅当开关开启、包名参数下标有效且包名在白名单中时放行剪贴板读取。
     * packageName 必须取自 callingPackage 参数位置，不能混入 AppOps op 字符串或 attributionTag。
     */
    fun isWhitelistedAccess(
        pkgArgIndexValid: Boolean,
        packageName: String?,
        enabled: Boolean,
        whitelist: Set<String>,
    ): Boolean {
        if (!enabled || !pkgArgIndexValid) return false
        if (packageName.isNullOrEmpty()) return false
        return packageName in whitelist
    }

    /**
     * 校验是否为已核实的 clipboardAccessAllowed 重载：
     * (int op, String callingPackage, String attributionTag, int uid, int userId, int deviceId, [boolean...]) 返回 boolean。
     * 已核实第 0 参为 int 类型的 op、第 1 参为 callingPackage、第 3 参为 uid。
     */
    fun isSupportedSignature(
        returnType: Class<*>,
        paramTypes: List<Class<*>>,
    ): Boolean {
        if (returnType != Boolean::class.javaPrimitiveType) return false
        if (paramTypes.size !in 6..8) return false
        if (paramTypes[0] != Int::class.javaPrimitiveType) return false
        if (paramTypes[1] != String::class.java) return false
        if (paramTypes[3] != Int::class.javaPrimitiveType) return false
        return true
    }

    const val CALLING_PACKAGE_INDEX = 1
}

/** 禁止剪贴板读取提示 Toast：拦截 showAccessNotificationLocked 返回 false（未展示提示）。 */
class ClipboardToastHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.CLIPBOARD_TOAST_BLOCK

    override fun init() {
        val loader = target.classLoader
        val serviceClass = findClassOrNull("com.android.server.clipboard.ClipboardService", loader)
            ?: throw ClassNotFoundException("com.android.server.clipboard.ClipboardService")

        val methods = serviceClass.methodsNamed("showAccessNotificationLocked", declaredOnly = true) { m ->
            !m.isSynthetic &&
                m.returnType == Boolean::class.javaPrimitiveType &&
                m.parameterTypes.size == 5 &&
                m.parameterTypes[0] == String::class.java
        }
        if (methods.isEmpty()) {
            throw IllegalStateException("$tag: showAccessNotificationLocked boolean overload not found")
        }

        for (m in methods) {
            safeBefore(m, label = "${key}_showAccessNotificationLocked") { param ->
                param.setResultValue(false)
            }
        }
    }
}

/**
 * 后台读取剪贴板白名单：clipboardAccessAllowed 的 callingPackage 命中白名单时返回 true。
 * 列表内容在回调中实时读取，修改白名单无需重启。
 */
class ClipboardBgWhitelistHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.CLIPBOARD_BG_WHITELIST_ENABLE

    override fun init() {
        val loader = target.classLoader
        val serviceClass = findClassOrNull("com.android.server.clipboard.ClipboardService", loader)
            ?: throw ClassNotFoundException("com.android.server.clipboard.ClipboardService")

        val methods = serviceClass.methodsNamed("clipboardAccessAllowed", declaredOnly = true) { m ->
            !m.isSynthetic &&
                ClipboardWhitelistPolicy.isSupportedSignature(m.returnType, m.parameterTypes.toList())
        }
        if (methods.isEmpty()) {
            throw IllegalStateException("$tag: clipboardAccessAllowed overloads not found")
        }

        for (m in methods) {
            safeAfter(m, label = "${key}_clipboardAccessAllowed") { param ->
                if (param.result !is Boolean) return@safeAfter
                val whitelist = parsePackageSet(HookPrefs.getString(SystemServerExtraKeys.CLIPBOARD_BG_WHITELIST_PACKAGES, ""))
                val pkg = param.args.getOrNull(ClipboardWhitelistPolicy.CALLING_PACKAGE_INDEX) as? String
                val enabled = HookPrefs.getBoolean(SystemServerExtraKeys.CLIPBOARD_BG_WHITELIST_ENABLE, true)
                val allow = ClipboardWhitelistPolicy.isWhitelistedAccess(
                    pkgArgIndexValid = param.args.size > ClipboardWhitelistPolicy.CALLING_PACKAGE_INDEX,
                    packageName = pkg,
                    enabled = enabled,
                    whitelist = whitelist,
                )
                if (allow) {
                    param.result = true
                }
            }
        }
    }
}
