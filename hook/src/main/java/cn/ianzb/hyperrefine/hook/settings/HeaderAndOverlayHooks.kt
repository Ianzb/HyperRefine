/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * Unknown-sources permission redirection is adapted from XiaomiHelper
 * (https://github.com/HowieHChen/XiaomiHelper), Copyright (C) HowieHChen,
 * licensed under GPL-3.0-or-later.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.settings

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Google 设置入口项的纯数据描述，仅包含用于去重判定的字段。 */
internal data class HeaderInfo(
    val id: Long,
    val title: String?,
    val componentClass: String?,
    val componentPackage: String?,
)

internal object GoogleHeaderPolicy {
    /** 候选与现有项按资源 id、组件名或非空标题任一一致即视为同一入口。 */
    fun isSameHeaderEntry(existing: HeaderInfo, candidate: HeaderInfo): Boolean {
        if (candidate.id != 0L && existing.id == candidate.id) return true
        val candidateClass = candidate.componentClass
        if (!candidateClass.isNullOrBlank() && existing.componentClass == candidateClass) {
            val candidatePkg = candidate.componentPackage
            val existingPkg = existing.componentPackage
            if (candidatePkg.isNullOrBlank() || existingPkg.isNullOrBlank() || existingPkg == candidatePkg) {
                return true
            }
        }
        val candidateTitle = candidate.title?.trim()
        return !candidateTitle.isNullOrEmpty() && existing.title?.trim() == candidateTitle
    }

    /** 候选列表非空且没有任何候选已出现在现有列表中时，才允许补充官方 Google 头。 */
    fun shouldAddGoogleHeaders(existing: List<HeaderInfo>, candidates: List<HeaderInfo>): Boolean =
        candidates.isNotEmpty() && candidates.none { candidate ->
            existing.any { isSameHeaderEntry(it, candidate) }
        }
}

/** 相关功能：国际版 Google 设置入口补充（只改 updateHeaderList 原地列表，不碰返回值 void）。 */
class GoogleHeaderShowHook : BaseHook() {
    override val key: String = SettingsExtraKeys.GOOGLE_HEADER_SHOW

    override fun init() {
        val loader = target.classLoader
        val cls = findClassOrNull("com.android.settings.MiuiSettings", loader)
            ?: throw ClassNotFoundException("com.android.settings.MiuiSettings")
        val updateMethod = cls.methodOrNull("updateHeaderList", List::class.java)
            ?: throw NoSuchMethodException("updateHeaderList(List)")
        check(
            updateMethod.parameterTypes.size == 1 &&
                List::class.java.isAssignableFrom(updateMethod.parameterTypes[0]) &&
                updateMethod.returnType == Void.TYPE &&
                !Modifier.isStatic(updateMethod.modifiers) &&
                !Modifier.isAbstract(updateMethod.modifiers),
        ) { "unexpected updateHeaderList signature" }

        val addMethod = cls.methodOrNull("AddGoogleSettingsHeaders", List::class.java)
            ?: throw NoSuchMethodException("AddGoogleSettingsHeaders(List)")
        check(
            addMethod.returnType == Void.TYPE &&
                !Modifier.isStatic(addMethod.modifiers) &&
                !Modifier.isAbstract(addMethod.modifiers),
        ) { "unexpected AddGoogleSettingsHeaders signature" }

        val headerClass = findClassOrNull(
            "com.android.settingslib.miuisettings.preference.PreferenceActivity\$Header",
            loader,
        )
        val idField = headerClass?.fieldOrNull("id")?.takeIf { it.type == Long::class.javaPrimitiveType }
        val titleField = headerClass?.fieldOrNull("title")
        val intentField = headerClass?.fieldOrNull("intent")?.takeIf { Intent::class.java.isAssignableFrom(it.type) }

        val asmClass = findClassOrNull("com.android.settings.utils.AppStartupManager", loader)
        val getInstanceMethod: Method? = asmClass?.methodOrNull("getInstance")?.takeIf {
            Modifier.isStatic(it.modifiers) && it.parameterTypes.isEmpty()
        }
        val getTaskMethod: Method? = asmClass?.methodOrNull("get", String::class.java)?.takeIf {
            it.parameterTypes.size == 1 && it.returnType == Any::class.java
        }

        safeAfter(updateMethod, label = "hook") { param ->
            val thisObj = param.thisObject ?: return@safeAfter
            val rawList = param.args.getOrNull(0)
            val mutableList = rawList as? MutableList<*> ?: return@safeAfter
            if (getInstanceMethod == null || getTaskMethod == null) return@safeAfter

            val candidatesRaw = runCatching {
                val manager = getInstanceMethod.invoke(null) ?: return@runCatching null
                getTaskMethod.invoke(manager, "getGoogleTarget") as? List<*>
            }.getOrNull() ?: return@safeAfter

            val candidates = candidatesRaw.mapNotNull {
                toHeaderInfo(it, idField, titleField, intentField)
            }
            if (candidates.isEmpty()) return@safeAfter

            val existing = mutableList.mapNotNull {
                toHeaderInfo(it, idField, titleField, intentField)
            }
            if (GoogleHeaderPolicy.shouldAddGoogleHeaders(existing, candidates)) {
                addMethod.invoke(thisObj, rawList)
            }
        }
    }

    private fun toHeaderInfo(
        item: Any?,
        idField: Field?,
        titleField: Field?,
        intentField: Field?,
    ): HeaderInfo? {
        item ?: return null
        val resolvedId = idField ?: item.javaClass.fieldOrNull("id")?.takeIf {
            it.type == Long::class.javaPrimitiveType
        }
        val resolvedTitle = titleField ?: item.javaClass.fieldOrNull("title")
        val resolvedIntent = intentField ?: item.javaClass.fieldOrNull("intent")
        val id = runCatching { resolvedId?.getLong(item) ?: 0L }.getOrDefault(0L)
        val title = runCatching { resolvedTitle?.get(item)?.toString() }.getOrNull()
        val intent = runCatching { resolvedIntent?.get(item) as? Intent }.getOrNull()
        val component = intent?.component
        return HeaderInfo(id, title, component?.className, component?.packageName)
    }
}

internal object OverlayDirectPolicy {
    const val OVERLAY_ACTION: String = "android.settings.action.MANAGE_OVERLAY_PERMISSION"
    const val UNKNOWN_SOURCES_ACTION: String = "android.settings.MANAGE_UNKNOWN_APP_SOURCES"
    const val DRAW_OVERLAY_FRAGMENT: String = "com.android.settings.applications.appinfo.DrawOverlayDetails"
    const val EXTERNAL_SOURCES_FRAGMENT: String = "com.android.settings.applications.appinfo.ExternalSourcesDetails"
    const val PACKAGE_EXTRA: String = "package"
    val FRAGMENT_ARGS_KEYS: List<String> = listOf(":android:show_fragment_args", ":settings:show_fragment_args")

    /** 仅拦截权限管理 Intent 且 data 为带非空包名的 package: scheme。 */
    fun shouldRedirectPermission(
        action: String?,
        scheme: String?,
        schemeSpecificPart: String?,
        expectedAction: String,
    ): Boolean =
        action == expectedAction && scheme == "package" && !schemeSpecificPart.isNullOrBlank()

    fun shouldRedirectOverlay(
        action: String?,
        scheme: String?,
        schemeSpecificPart: String?,
        expectedAction: String = OVERLAY_ACTION,
    ): Boolean = shouldRedirectPermission(action, scheme, schemeSpecificPart, expectedAction)

    fun shouldRedirectUnknownSources(
        action: String?,
        scheme: String?,
        schemeSpecificPart: String?,
        expectedAction: String = UNKNOWN_SOURCES_ACTION,
    ): Boolean = shouldRedirectPermission(action, scheme, schemeSpecificPart, expectedAction)
}

/** 权限管理页直达：保留原 Intent data，并把目标 Fragment 与包名参数补齐到 Intent 中。 */
abstract class PackagePermissionDirectHook(
    override val key: String,
    private val targetFragment: String,
    private val policy: (String?, String?, String?) -> Boolean,
) : BaseHook() {

    override fun init() {
        val loader = target.classLoader
        val cls = findClassOrNull("com.android.settings.SettingsActivity", loader)
            ?: throw ClassNotFoundException("com.android.settings.SettingsActivity")
        findClassOrNull(targetFragment, loader)
            ?: throw ClassNotFoundException(targetFragment)

        val redirectMethod = cls.methodOrNull("redirectTabletActivity", Bundle::class.java)
            ?: throw NoSuchMethodException("redirectTabletActivity(Bundle)")
        check(
            redirectMethod.parameterTypes.contentEquals(arrayOf(Bundle::class.java)) &&
                redirectMethod.returnType == Void.TYPE &&
                !Modifier.isAbstract(redirectMethod.modifiers),
        ) { "unexpected redirectTabletActivity signature" }

        val fragmentField = cls.fieldOrNull("initialFragmentName")
            ?: throw NoSuchFieldException("initialFragmentName")
        check(
            fragmentField.type == String::class.java &&
                !Modifier.isStatic(fragmentField.modifiers) &&
                !Modifier.isFinal(fragmentField.modifiers),
        ) { "initialFragmentName must be non-final String field" }

        safeBefore(redirectMethod, label = "hook") { param ->
            val activity = param.thisObject as? Activity ?: return@safeBefore
            val intent = activity.intent ?: return@safeBefore
            val data = intent.data
            if (!policy(intent.action, data?.scheme, data?.schemeSpecificPart)) {
                return@safeBefore
            }
            val packageName = data?.schemeSpecificPart ?: return@safeBefore
            fragmentField.set(activity, targetFragment)
            intent.putExtra(OverlayDirectPolicy.PACKAGE_EXTRA, packageName)
            for (argKey in OverlayDirectPolicy.FRAGMENT_ARGS_KEYS) {
                val existingArgs = intent.getBundleExtra(argKey) ?: continue
                val argsCopy = Bundle(existingArgs)
                argsCopy.putString(OverlayDirectPolicy.PACKAGE_EXTRA, packageName)
                intent.putExtra(argKey, argsCopy)
            }
        }
    }
}

/** 相关功能：第三方悬浮窗权限页直达，保留原 Intent data 并补齐包名参数。 */
class OverlayPermissionDirectHook : PackagePermissionDirectHook(
    SettingsExtraKeys.OVERLAY_PERMISSION_DIRECT,
    OverlayDirectPolicy.DRAW_OVERLAY_FRAGMENT,
    { action, scheme, schemeSpecificPart ->
        OverlayDirectPolicy.shouldRedirectOverlay(action, scheme, schemeSpecificPart)
    },
)

/** 相关功能：第三方安装未知应用权限页直达，保留原 Intent data 并补齐包名参数。 */
class UnknownSourcesPermissionDirectHook : PackagePermissionDirectHook(
    SettingsExtraKeys.UNKNOWN_SOURCES_PERMISSION_DIRECT,
    OverlayDirectPolicy.EXTERNAL_SOURCES_FRAGMENT,
    { action, scheme, schemeSpecificPart ->
        OverlayDirectPolicy.shouldRedirectUnknownSources(action, scheme, schemeSpecificPart)
    },
)
