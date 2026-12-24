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

import android.content.Intent
import android.content.pm.ResolveInfo
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.parsePackageSet
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore

/** 应用链接免勾选：DomainVerificationUtils.isDomainVerificationIntent 返回 false。 */
class AppLinkVerifyHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.APP_LINK_VERIFY_BYPASS

    override fun init() {
        val loader = target.classLoader
        val utilsClass = findClassOrNull("com.android.server.pm.verify.domain.DomainVerificationUtils", loader)
            ?: throw ClassNotFoundException("com.android.server.pm.verify.domain.DomainVerificationUtils")

        val methods = utilsClass.methodsNamed("isDomainVerificationIntent", declaredOnly = true) { m ->
            !m.isSynthetic &&
                m.returnType == Boolean::class.javaPrimitiveType &&
                m.parameterTypes.size == 2 &&
                m.parameterTypes[0] == Intent::class.java &&
                m.parameterTypes[1] == Long::class.javaPrimitiveType
        }
        if (methods.isEmpty()) {
            throw IllegalStateException("$tag: isDomainVerificationIntent(Intent, long)Z not found")
        }

        for (m in methods) {
            safeBefore(m, label = "${key}_isDomainVerificationIntent") { param ->
                param.setResultValue(false)
            }
        }
    }
}

internal enum class AppMenuKind { SHARE, OPEN, PROCESS_TEXT }

/** 菜单过滤纯判定逻辑：按各菜单 Intent 特征判定是否过滤，并保护选择器自身。 */
internal object MenuPolicy {
    private const val ACTION_VIEW = "android.intent.action.VIEW"
    private const val ACTION_SEND = "android.intent.action.SEND"
    private const val ACTION_SENDTO = "android.intent.action.SENDTO"
    private const val ACTION_SEND_MULTIPLE = "android.intent.action.SEND_MULTIPLE"
    private const val ACTION_PROCESS_TEXT = "android.intent.action.PROCESS_TEXT"

    private val SHARE_ACTIONS = setOf(ACTION_SEND, ACTION_SENDTO, ACTION_SEND_MULTIPLE)
    private val OPEN_LINK_SCHEMES = setOf("http", "https", "vnd.youtube")
    private val PROTECTED_PACKAGES = setOf("android")

    fun isIntentMatched(
        kind: AppMenuKind,
        action: String?,
        type: String?,
        scheme: String?,
        dataString: String?,
    ): Boolean {
        return when (kind) {
            // 参考仅在纯文本/无带冒号 data 的分享中过滤，避免误伤 content:/mailto: 定向分享
            AppMenuKind.SHARE -> action in SHARE_ACTIONS && (dataString == null || !dataString.contains(":"))
            // 参考对带 MIME type 的 VIEW 或网页链接 VIEW 过滤
            AppMenuKind.OPEN -> action == ACTION_VIEW && (type != null || scheme in OPEN_LINK_SCHEMES)
            AppMenuKind.PROCESS_TEXT -> action == ACTION_PROCESS_TEXT
        }
    }

    fun packageListKey(kind: AppMenuKind): String = when (kind) {
        AppMenuKind.SHARE -> SystemServerExtraKeys.CLEAN_SHARE_MENU_PACKAGES
        AppMenuKind.OPEN -> SystemServerExtraKeys.CLEAN_OPEN_MENU_PACKAGES
        AppMenuKind.PROCESS_TEXT -> SystemServerExtraKeys.CLEAN_PROCESS_TEXT_MENU_PACKAGES
    }

    /** 是否应从菜单候选中剔除该项。空列表、未命中列表或系统选择器自身均返回 false。 */
    fun shouldRemoveEntry(pkgName: String?, className: String?, packages: Set<String>): Boolean {
        if (packages.isEmpty()) return false
        if (pkgName.isNullOrEmpty()) return false
        if (pkgName in PROTECTED_PACKAGES) return false
        if (className != null && (className.contains("ResolverActivity") || className.contains("ChooserActivity"))) {
            return false
        }
        return pkgName in packages
    }
}

/**
 * 清理分享 / 打开方式 / 文本处理菜单候选应用。
 * 挂接 ComputerEngine.queryIntentActivitiesInternal 的 9 参重载（已核实 4 参、5 参重载均汇聚到该 9 参重载），
 * 避免同一调用链重复过滤；返回新 ArrayList 副本，不原地修改原 List（兼容 Collections.emptyList 等不可变列表）。
 */
internal class CleanMenuHook(
    override val key: String,
    private val kind: AppMenuKind,
) : BaseHook() {

    override fun init() {
        val loader = target.classLoader
        val engineClass = findClassOrNull("com.android.server.pm.ComputerEngine", loader)
            ?: throw ClassNotFoundException("com.android.server.pm.ComputerEngine")

        val method = engineClass.methodOrNull(
            "queryIntentActivitiesInternal",
            Intent::class.java,
            String::class.java,
            Long::class.javaPrimitiveType!!,
            Long::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
            Boolean::class.javaPrimitiveType!!,
            Boolean::class.javaPrimitiveType!!,
        )
        if (method == null || method.returnType != List::class.java) {
            throw IllegalStateException("$tag: queryIntentActivitiesInternal 9-arg List overload mismatch")
        }

        safeAfter(method, label = "${key}_queryIntentActivitiesInternal") { param ->
            if (!HookPrefs.getBoolean(key, true)) return@safeAfter
            val intent = param.args.getOrNull(0) as? Intent ?: return@safeAfter
            val original = param.result as? List<*> ?: return@safeAfter
            if (original.isEmpty()) return@safeAfter

            val dataString = try { intent.dataString } catch (_: Throwable) { null }
            val matched = MenuPolicy.isIntentMatched(
                kind = kind,
                action = intent.action,
                type = intent.type,
                scheme = intent.scheme,
                dataString = dataString,
            )
            if (!matched) return@safeAfter

            val packages = parsePackageSet(HookPrefs.getString(MenuPolicy.packageListKey(kind), ""))
            if (packages.isEmpty()) return@safeAfter

            val filtered = ArrayList<Any?>(original.size)
            var removedAny = false
            for (item in original) {
                val info = item as? ResolveInfo
                val ai = info?.activityInfo
                val remove = MenuPolicy.shouldRemoveEntry(
                    pkgName = ai?.packageName,
                    className = ai?.name,
                    packages = packages,
                )
                if (remove) {
                    removedAny = true
                } else {
                    filtered.add(item)
                }
            }
            if (removedAny) {
                param.result = filtered
            }
        }
    }
}
