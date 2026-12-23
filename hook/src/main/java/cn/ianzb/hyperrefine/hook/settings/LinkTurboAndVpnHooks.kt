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
import android.content.pm.PackageManager
import android.widget.ArrayAdapter
import android.widget.Spinner
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object LinkTurboPolicy {
    const val CACHE_TTL_MS: Long = 60_000L

    /** flags 中不含系统应用位即视为第三方应用。 */
    fun isThirdPartyFlags(flags: Int, flagSystemMask: Int = 1): Boolean =
        flagSystemMask != 0 && (flags and flagSystemMask) == 0

    /** 缓存存在且未过期（含时钟回拨防御）时为新鲜缓存。 */
    fun isCacheFresh(nowMs: Long, cachedAtMs: Long, ttlMs: Long): Boolean =
        cachedAtMs > 0L && ttlMs > 0L && nowMs >= cachedAtMs && (nowMs - cachedAtMs) < ttlMs

    fun dedupePackageNames(names: List<String?>): List<String> =
        names.filterNotNull().filter { it.isNotBlank() }.distinct()
}

/** 相关功能：仅放宽 Link Turbo 默认应用列表返回值，绝不写入系统 Settings 白名单。 */
class LinkTurboRelaxHook : BaseHook() {
    override val key: String = SettingsExtraKeys.LINK_TURBO_RELAX

    @Volatile
    private var cachedPackages: List<String>? = null

    @Volatile
    private var cachedAtMs: Long = 0L

    private val cacheLock: Any = Any()

    override fun init() {
        val loader = target.classLoader
        val cls = findClassOrNull("com.android.settings.wifi.linkturbo.LinkTurboClient", loader)
            ?: throw ClassNotFoundException("com.android.settings.wifi.linkturbo.LinkTurboClient")
        val defaultPnMethod = cls.methodOrNull("getLinkTurboDefaultPn")
            ?: throw NoSuchMethodException("getLinkTurboDefaultPn")
        check(
            defaultPnMethod.parameterTypes.isEmpty() &&
                List::class.java.isAssignableFrom(defaultPnMethod.returnType) &&
                !Modifier.isStatic(defaultPnMethod.modifiers) &&
                !Modifier.isAbstract(defaultPnMethod.modifiers),
        ) { "unexpected getLinkTurboDefaultPn signature" }

        val activityThreadClass = findClassOrNull("android.app.ActivityThread", loader)
        val currentAppMethod = activityThreadClass?.methodOrNull("currentApplication")?.takeIf {
            Modifier.isStatic(it.modifiers) && it.parameterTypes.isEmpty()
        }
        val appGlobalsClass = findClassOrNull("android.app.AppGlobals", loader)
        val initialAppMethod = appGlobalsClass?.methodOrNull("getInitialApplication")?.takeIf {
            Modifier.isStatic(it.modifiers) && it.parameterTypes.isEmpty()
        }

        safeAfter(defaultPnMethod, label = "hook") { param ->
            val context = runCatching {
                (currentAppMethod?.invoke(null) ?: initialAppMethod?.invoke(null)) as? Context
            }.getOrNull() ?: return@safeAfter

            val now = System.currentTimeMillis()
            val cached = cachedPackages
            val resolved: List<String>? = if (cached != null &&
                LinkTurboPolicy.isCacheFresh(now, cachedAtMs, LinkTurboPolicy.CACHE_TTL_MS)
            ) {
                cached
            } else {
                synchronized(cacheLock) {
                    val innerNow = System.currentTimeMillis()
                    val innerCached = cachedPackages
                    if (innerCached != null &&
                        LinkTurboPolicy.isCacheFresh(innerNow, cachedAtMs, LinkTurboPolicy.CACHE_TTL_MS)
                    ) {
                        innerCached
                    } else {
                        val loaded = runCatching {
                            val apps = context.packageManager.getInstalledApplications(
                                PackageManager.ApplicationInfoFlags.of(0L),
                            )
                            val systemMask = android.content.pm.ApplicationInfo.FLAG_SYSTEM
                            LinkTurboPolicy.dedupePackageNames(
                                apps.filter { LinkTurboPolicy.isThirdPartyFlags(it.flags, systemMask) }
                                    .map { it.packageName },
                            )
                        }.getOrNull()
                        if (!loaded.isNullOrEmpty()) {
                            cachedPackages = loaded
                            cachedAtMs = innerNow
                            loaded
                        } else {
                            null
                        }
                    }
                }
            }
            if (!resolved.isNullOrEmpty()) {
                param.result = ArrayList(resolved)
            }
        }
    }
}

internal object VpnTypesPolicy {
    /** 参考 isLegacyType 放行的旧类型集合（0..5）。 */
    val ALLOWED_LEGACY_TYPES: Set<Int> = setOf(0, 1, 2, 3, 4, 5)

    /** 扩展下拉的类型顺序，与 [DEFAULT_VPN_LABELS] 一一对应（0..8 共 9 项）。 */
    val EXTENDED_VPN_TYPES: List<Int> = listOf(0, 1, 2, 3, 4, 5, 6, 7, 8)

    val DEFAULT_VPN_LABELS: List<String> = listOf(
        "PPTP",
        "L2TP/IPSec PSK",
        "L2TP/IPSec RSA",
        "IPSec Xauth PSK",
        "IPSec Xauth RSA",
        "IPSec Hybrid RSA",
        "IKEv2/IPSec MSCHAPv2",
        "IKEv2/IPSec PSK",
        "IKEv2/IPSec RSA",
    )

    fun isAllowedLegacyType(type: Int): Boolean = type in ALLOWED_LEGACY_TYPES

    fun typeAtIndex(index: Int): Int? = EXTENDED_VPN_TYPES.getOrNull(index)

    fun indexOfType(element: Any?): Int =
        if (element is Int) EXTENDED_VPN_TYPES.indexOf(element) else -1

    /** 前 6 项固定为扩展类型标签；后 3 项优先沿用宿主原下拉标签以保持本地化一致。 */
    fun buildLabels(existingLabels: List<String?>): List<String> {
        val hostTail = existingLabels.take(3).filterNotNull()
        val tail = if (hostTail.size == 3 && hostTail.none { it.isBlank() }) {
            hostTail
        } else {
            DEFAULT_VPN_LABELS.drop(6)
        }
        return DEFAULT_VPN_LABELS.take(6) + tail
    }

    /** 把原 3 项下拉（类型 6,7,8）的选中位置映射到扩展下拉的对应位置。 */
    fun mapOldSelection(oldPosition: Int, oldCount: Int): Int = when {
        oldCount == 3 && oldPosition in 0..2 -> oldPosition + 6
        oldPosition in EXTENDED_VPN_TYPES.indices -> oldPosition
        else -> -1
    }
}

/** 相关功能：扩展 VPN 类型；绝不写 static final VPN_TYPES，只对原 VPN_TYPES 实例做身份限定的读取映射。 */
class MoreVpnTypesHook : BaseHook() {
    override val key: String = SettingsExtraKeys.MORE_VPN_TYPES

    private class VpnUiTarget(
        val setTypesMethod: Method,
        val vpnTypesList: List<*>,
        val getMethod: Method,
        val indexOfMethod: Method,
        val sizeMethod: Method,
    )

    override fun init() {
        val loader = target.classLoader
        val intPrimitive = Int::class.javaPrimitiveType ?: error("int primitive missing")

        val vpnProfileClass = findClassOrNull("com.android.internal.net.VpnProfile", loader)
            ?: throw ClassNotFoundException("com.android.internal.net.VpnProfile")
        val isLegacyMethod = vpnProfileClass.methodOrNull("isLegacyType", intPrimitive)
            ?: throw NoSuchMethodException("VpnProfile.isLegacyType")
        check(
            isLegacyMethod.parameterTypes.size == 1 &&
                isLegacyMethod.parameterTypes[0] == intPrimitive &&
                isLegacyMethod.returnType == Boolean::class.javaPrimitiveType &&
                !Modifier.isAbstract(isLegacyMethod.modifiers),
        ) { "unexpected isLegacyType signature" }

        val resolvedUi = mutableListOf<VpnUiTarget>()
        for (className in listOf(
            "com.android.settings.vpn2.MiuiVpnEditFragment",
            "com.android.settings.vpn2.ConfigDialog",
        )) {
            val cls = findClassOrNull(className, loader) ?: continue
            val vpnTypesField = cls.fieldOrNull("VPN_TYPES") ?: continue
            if (!Modifier.isStatic(vpnTypesField.modifiers) ||
                !List::class.java.isAssignableFrom(vpnTypesField.type)
            ) {
                continue
            }
            val vpnTypesList = runCatching { vpnTypesField.get(null) as? List<*> }.getOrNull() ?: continue
            val listClass = vpnTypesList.javaClass

            val setTypesMethod = cls.methodsNamed("setTypesByFeature", declaredOnly = true) { m ->
                m.parameterTypes.size == 1 &&
                    Spinner::class.java.isAssignableFrom(m.parameterTypes[0]) &&
                    m.returnType == Void.TYPE &&
                    !Modifier.isAbstract(m.modifiers)
            }.firstOrNull() ?: continue

            val getMethod = listClass.methodOrNull("get", intPrimitive)
                ?.takeIf { !Modifier.isAbstract(it.modifiers) && it.parameterTypes.size == 1 } ?: continue
            val indexOfMethod = listClass.methodOrNull("indexOf", Any::class.java)
                ?.takeIf {
                    !Modifier.isAbstract(it.modifiers) &&
                        it.returnType == intPrimitive &&
                        it.parameterTypes.size == 1
                } ?: continue
            val sizeMethod = listClass.methodOrNull("size")
                ?.takeIf {
                    !Modifier.isAbstract(it.modifiers) &&
                        it.returnType == intPrimitive &&
                        it.parameterTypes.isEmpty()
                } ?: continue

            resolvedUi.add(
                VpnUiTarget(setTypesMethod, vpnTypesList, getMethod, indexOfMethod, sizeMethod),
            )
        }
        check(resolvedUi.isNotEmpty()) { "no verified VPN type UI target resolved" }

        safeBefore(isLegacyMethod, label = "hook") { param ->
            val type = param.args.getOrNull(0) as? Int
            if (type != null && VpnTypesPolicy.isAllowedLegacyType(type)) {
                param.setResultValue(true)
            }
        }

        resolvedUi.forEachIndexed { index, ui ->
            safeAfter(ui.setTypesMethod, label = "$index") { param ->
                val spinner = param.args.getOrNull(0) as? Spinner ?: return@safeAfter
                val oldAdapter = spinner.adapter
                val oldCount = oldAdapter?.count ?: 0
                val oldPosition = spinner.selectedItemPosition
                val oldLabels: List<String?> = if (oldAdapter != null) {
                    (0 until oldCount).map { oldAdapter.getItem(it)?.toString() }
                } else {
                    emptyList()
                }
                val labels = VpnTypesPolicy.buildLabels(oldLabels)

                val isMiuixSpinner = spinner.javaClass.name == "miuix.appcompat.widget.Spinner"
                val itemLayout = if (isMiuixSpinner) {
                    val hostId = spinner.context.resources.getIdentifier(
                        "miuix_appcompat_simple_spinner_layout_integrated",
                        "layout",
                        "com.android.settings",
                    )
                    if (hostId != 0) hostId else android.R.layout.simple_spinner_item
                } else {
                    android.R.layout.simple_spinner_item
                }
                val dropLayout = if (isMiuixSpinner) {
                    val hostId = spinner.context.resources.getIdentifier(
                        "miuix_appcompat_simple_spinner_dropdown_item",
                        "layout",
                        "com.android.settings",
                    )
                    if (hostId != 0) hostId else android.R.layout.simple_spinner_dropdown_item
                } else {
                    android.R.layout.simple_spinner_dropdown_item
                }

                val adapter = ArrayAdapter<String>(
                    spinner.context,
                    itemLayout,
                    android.R.id.text1,
                    ArrayList(labels),
                )
                adapter.setDropDownViewResource(dropLayout)
                spinner.setAdapter(adapter)
                val mappedSelection = VpnTypesPolicy.mapOldSelection(oldPosition, oldCount)
                if (mappedSelection >= 0) spinner.setSelection(mappedSelection)
            }

            // 下面三个钩子只处理目标 VPN_TYPES 实例（=== 身份匹配），其余 List 一律放行。
            safeBefore(ui.getMethod, label = "$index") { param ->
                if (param.thisObject !== ui.vpnTypesList) return@safeBefore
                val position = param.args.getOrNull(0) as? Int ?: return@safeBefore
                val mapped = VpnTypesPolicy.typeAtIndex(position) ?: return@safeBefore
                param.setResultValue(mapped)
            }

            safeBefore(ui.indexOfMethod, label = "$index") { param ->
                if (param.thisObject !== ui.vpnTypesList) return@safeBefore
                param.setResultValue(VpnTypesPolicy.indexOfType(param.args.getOrNull(0)))
            }

            safeBefore(ui.sizeMethod, label = "$index") { param ->
                if (param.thisObject !== ui.vpnTypesList) return@safeBefore
                param.setResultValue(VpnTypesPolicy.EXTENDED_VPN_TYPES.size)
            }
        }
    }
}
