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

import android.content.IntentFilter
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.sogou.FullImeListKeys
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

/** 完整输入法列表包可见性纯判定（无 Android 依赖，供 JVM 单测）。 */
internal object ImeVisibilityPolicy {
    /** 标准输入法服务 intent action 字面量（注意不是 Intent.ACTION_VIEW）。 */
    const val IME_SERVICE_ACTION: String = "android.view.InputMethod"

    /**
     * 是否把 `canQueryViaComponents` 的 false 改为 true：
     * - 被查询目标确实声明了 `android.view.InputMethod` 服务；
     * - 查询方包名非空且在目标输入法集合内；
     * - 目标包名非空且不等于查询方自身包名。
     */
    fun shouldAllowImeQuery(
        queryingPkg: String?,
        targetPkg: String?,
        targetDeclaresImeService: Boolean,
        allowedQueryPackages: Set<String>,
    ): Boolean {
        if (!targetDeclaresImeService) return false
        if (queryingPkg.isNullOrEmpty() || targetPkg.isNullOrEmpty()) return false
        if (queryingPkg == targetPkg) return false
        return queryingPkg in allowedQueryPackages
    }
}

/**
 * 相关功能 完整输入法列表（system 侧 FullImeListKeys.SYSTEM_SIDE）。
 *
 * 当前 `services` DEX 核对：`com.android.server.pm.AppsFilterUtils` 只有一个 `canQueryViaComponents`：
 * `(AndroidPackage, AndroidPackage, WatchedArraySet)Z`（public static 非抽象）。
 * DEX 局部变量调试信息确认参数名依次为 `querying`（arg0 查询方）、`potentialTarget`（arg1 被查询目标）、`protectedBroadcasts`。
 *
 * 「目标是否声明输入法服务」直接读取 `AndroidPackage.getServices()` 的已解析 Manifest 对象
 * （`isExported()`、`getIntents()` → `getIntentFilter()` → `IntentFilter.matchAction("android.view.InputMethod")`，
 * 与参考 `MiuiImeUnlockSystem.isIme` 一致），不调 `PackageManager.queryIntentServices`——避免在 `AppsFilterUtils`
 * 内部重入 PMS 查询/AppsFilter 计算锁导致死锁或递归，且用 WeakHashMap 按 AndroidPackage 快照缓存结果。
 *
 * 目标输入法查询方集合：`FullImeListKeys.TARGET_IME`（`com.sohu.inputmethod.sogou.xiaomi` 搜狗小米版）。
 */
class FullImeListSystemHook : BaseHook() {
    override val key: String = FullImeListKeys.SYSTEM_SIDE

    private val imeCacheLock = Any()
    private val imeCache = WeakHashMap<Any, Boolean>()

    override fun init() {
        val appsFilterClass = findClassOrNull("com.android.server.pm.AppsFilterUtils", target.classLoader)
            ?: throw ClassNotFoundException("com.android.server.pm.AppsFilterUtils")
        val androidPackageClass = findClassOrNull("com.android.server.pm.pkg.AndroidPackage", target.classLoader)
            ?: throw ClassNotFoundException("com.android.server.pm.pkg.AndroidPackage")
        val mainComponentClass = findClassOrNull(
            "com.android.internal.pm.pkg.component.ParsedMainComponent",
            target.classLoader,
        ) ?: throw ClassNotFoundException("ParsedMainComponent")
        val componentClass = findClassOrNull(
            "com.android.internal.pm.pkg.component.ParsedComponent",
            target.classLoader,
        ) ?: throw ClassNotFoundException("ParsedComponent")
        val intentInfoClass = findClassOrNull(
            "com.android.internal.pm.pkg.component.ParsedIntentInfo",
            target.classLoader,
        ) ?: throw ClassNotFoundException("ParsedIntentInfo")

        val methods = appsFilterClass.methodsNamed("canQueryViaComponents") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.returnType == Boolean::class.javaPrimitiveType &&
                m.parameterTypes.size >= 2 &&
                m.parameterTypes[0] == androidPackageClass &&
                m.parameterTypes[1] == androidPackageClass
        }
        if (methods.isEmpty()) {
            throw IllegalStateException("$tag: canQueryViaComponents(AndroidPackage, AndroidPackage, ...)Z not found")
        }

        val getPackageNameMethod: Method = androidPackageClass.methodOrNull("getPackageName")
            ?.takeIf { it.returnType == String::class.java && it.parameterCount == 0 }
            ?: throw NoSuchMethodException("AndroidPackage.getPackageName()")
        val getServicesMethod: Method = androidPackageClass.methodOrNull("getServices")
            ?.takeIf { List::class.java.isAssignableFrom(it.returnType) && it.parameterCount == 0 }
            ?: throw NoSuchMethodException("AndroidPackage.getServices()")
        val isExportedMethod: Method = mainComponentClass.methodOrNull("isExported")
            ?.takeIf { it.returnType == Boolean::class.javaPrimitiveType && it.parameterCount == 0 }
            ?: throw NoSuchMethodException("ParsedMainComponent.isExported()")
        val getIntentsMethod: Method = componentClass.methodOrNull("getIntents")
            ?.takeIf { List::class.java.isAssignableFrom(it.returnType) && it.parameterCount == 0 }
            ?: throw NoSuchMethodException("ParsedComponent.getIntents()")
        val getIntentFilterMethod: Method = intentInfoClass.methodOrNull("getIntentFilter")
            ?.takeIf { it.parameterCount == 0 && IntentFilter::class.java.isAssignableFrom(it.returnType) }
            ?: throw NoSuchMethodException("ParsedIntentInfo.getIntentFilter()")

        val allowedQueryPackages: Set<String> = setOf(FullImeListKeys.TARGET_IME)

        for (m in methods) {
            safeAfter(m, label = "${tag}_canQueryViaComponents") { param ->
                if (param.result == true) return@safeAfter
                val queryingObj = param.args.getOrNull(0)
                val targetObj = param.args.getOrNull(1)
                if (queryingObj == null || targetObj == null ||
                    !androidPackageClass.isInstance(queryingObj) || !androidPackageClass.isInstance(targetObj)
                ) {
                    return@safeAfter
                }

                val queryingPkg = runCatching { getPackageNameMethod.invoke(queryingObj) as? String }.getOrNull()
                // 非目标输入法调用方直接放行，不做服务遍历，把开销降到最小
                if (queryingPkg.isNullOrEmpty() || queryingPkg !in allowedQueryPackages) return@safeAfter
                val targetPkg = runCatching { getPackageNameMethod.invoke(targetObj) as? String }.getOrNull()
                if (targetPkg.isNullOrEmpty() || targetPkg == queryingPkg) return@safeAfter

                val targetDeclaresIme = isImePackage(
                    targetObj = targetObj,
                    isExportedMethod = isExportedMethod,
                    getServicesMethod = getServicesMethod,
                    getIntentsMethod = getIntentsMethod,
                    getIntentFilterMethod = getIntentFilterMethod,
                )
                if (ImeVisibilityPolicy.shouldAllowImeQuery(
                        queryingPkg = queryingPkg,
                        targetPkg = targetPkg,
                        targetDeclaresImeService = targetDeclaresIme,
                        allowedQueryPackages = allowedQueryPackages,
                    )
                ) {
                    param.result = true
                }
            }
        }
    }

    private fun isImePackage(
        targetObj: Any,
        isExportedMethod: Method,
        getServicesMethod: Method,
        getIntentsMethod: Method,
        getIntentFilterMethod: Method,
    ): Boolean {
        synchronized(imeCacheLock) {
            val cached = imeCache[targetObj]
            if (cached != null) return cached
        }
        var isIme = false
        try {
            val services = getServicesMethod.invoke(targetObj) as? List<*>
            if (services != null) {
                serviceLoop@ for (svc in services) {
                    if (svc == null || !isExportedMethod.declaringClass.isInstance(svc)) continue
                    if (isExportedMethod.invoke(svc) != true) continue
                    val intents = if (getIntentsMethod.declaringClass.isInstance(svc)) {
                        getIntentsMethod.invoke(svc) as? List<*>
                    } else {
                        null
                    } ?: continue
                    for (intentInfo in intents) {
                        if (intentInfo == null || !getIntentFilterMethod.declaringClass.isInstance(intentInfo)) continue
                        val filter = getIntentFilterMethod.invoke(intentInfo) as? IntentFilter ?: continue
                        if (filter.matchAction(ImeVisibilityPolicy.IME_SERVICE_ACTION)) {
                            isIme = true
                            break@serviceLoop
                        }
                    }
                }
            }
        } catch (_: Throwable) {
            isIme = false
        }
        synchronized(imeCacheLock) {
            imeCache[targetObj] = isIme
        }
        return isIme
    }
}

/** 相关功能 完整输入法列表 system 侧 Load。 */
class FullImeServerLoad : BaseLoad() {
    override val targetPackages: List<String> = listOf("system")

    override fun onPackageLoaded(target: PackageTarget) {
        if (!target.isSystemServer) return
        if (FullImeListKeys.isSystemEnabled()) {
            initHook(FullImeListSystemHook(), true)
        }
    }
}
