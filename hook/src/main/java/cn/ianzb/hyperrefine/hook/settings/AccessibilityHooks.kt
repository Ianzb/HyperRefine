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

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.parsePackageSet
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 无障碍直达与白名单自动授予纯函数逻辑。 */
internal object A11yPolicy {
    const val BIND_PERMISSION = "android.permission.BIND_ACCESSIBILITY_SERVICE"
    const val A11Y_META_KEY = "android.accessibilityservice"
    private const val ACTION_ACCESSIBILITY_SETTINGS = "android.settings.ACCESSIBILITY_SETTINGS"

    /**
     * 合并已启用无障碍服务串：保留全部原有非空段与顺序，按原顺序去重后追加新服务（冒号分隔）。
     * 重复合并结果幂等，绝不丢失用户已开启的其它无障碍服务。
     */
    fun mergeEnabledServices(currentRaw: String?, additions: Collection<String>): String {
        val merged = LinkedHashSet<String>()
        currentRaw.orEmpty().split(':').forEach { token ->
            val trimmed = token.trim()
            if (trimmed.isNotEmpty()) merged.add(trimmed)
        }
        additions.forEach { item ->
            val trimmed = item.trim()
            if (trimmed.isNotEmpty()) merged.add(trimmed)
        }
        return merged.joinToString(":")
    }

    /** 服务权限与 meta-data 双重校验：两者同时满足才允许写入系统已启用服务列表。 */
    fun isValidAccessibilityServiceMeta(permission: String?, hasAccessibilityMeta: Boolean): Boolean =
        permission == BIND_PERMISSION && hasAccessibilityMeta

    /** 从 `parsePackageSet` 解析出的白名单条目中提取纯包名（兼容条目写成 `pkg` 或 `pkg/service`）。 */
    fun extractWhitelistPackages(entries: Set<String>): Set<String> =
        entries.mapTo(LinkedHashSet()) { entry ->
            entry.substringBefore('/').trim()
        }.filterTo(LinkedHashSet()) { it.isNotEmpty() }

    fun isAccessibilitySettingsAction(action: String?): Boolean =
        action == ACTION_ACCESSIBILITY_SETTINGS
}

private const val SETTINGS_ACTIVITY_CLASS = "com.android.settings.SettingsActivity"
private const val SUB_SETTINGS_CLASS = "com.android.settings.SubSettings"
private const val A11Y_DETAIL_FRAGMENT =
    "com.android.settings.accessibility.VolumeShortcutToggleAccessibilityServicePreferenceFragment"
private const val A11Y_SERVICE_ACTION = "android.accessibilityservice.AccessibilityService"

private fun resolveSettingsActivityOnCreate(loader: ClassLoader?): Pair<Class<*>, Method> {
    val activityClass = findClassOrNull(SETTINGS_ACTIVITY_CLASS, loader)
        ?: throw IllegalStateException("SettingsActivity class not found")
    check(Activity::class.java.isAssignableFrom(activityClass)) { "SettingsActivity is not an Activity" }
    val method = activityClass.methodOrNull("onCreate", Bundle::class.java)
        ?: throw IllegalStateException("SettingsActivity.onCreate(Bundle) not found")
    // 严格确认挂载在 SettingsActivity 自己声明的 Method 上，不挂基类 Activity 声明。
    check(
        method.declaringClass == activityClass &&
            method.returnType == Void::class.javaPrimitiveType &&
            method.parameterTypes.contentEquals(arrayOf(Bundle::class.java)) &&
            !Modifier.isAbstract(method.modifiers),
    ) { "unexpected SettingsActivity.onCreate declaration/signature" }
    return activityClass to method
}

private fun resolveSenderPackageName(activity: Activity): String? {
    val intent = activity.intent ?: return null
    val field = intent.javaClass.fieldOrNull("mSenderPackageName") ?: return null
    return runCatching { field.get(intent) as? String }.getOrNull()?.takeIf { it.isNotBlank() }
}

/** 返回目标包的无障碍服务类名与简介（参考遍历后取匹配项，判空保护缺失 resolveInfo/serviceInfo 的项）。 */
private fun findServiceForPackage(activity: Activity, packageName: String): Pair<String, String?>? {
    val am = activity.getSystemService(AccessibilityManager::class.java) ?: return null
    val pm = activity.packageManager
    val infos = runCatching { am.installedAccessibilityServiceList }.getOrNull().orEmpty()
    var found: Pair<String, String?>? = null
    for (info in infos) {
        val serviceInfo = info.resolveInfo?.serviceInfo ?: continue
        val svcPackage = serviceInfo.packageName ?: continue
        val svcName = serviceInfo.name ?: continue
        if (svcPackage == packageName && svcName.isNotBlank()) {
            val summary: String? = runCatching { info.loadDescription(pm) }.getOrNull()
            found = svcName to summary
        }
    }
    return found
}

private fun showToastSafe(activity: Activity, message: String) {
    try {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
    } catch (_: Throwable) {
        // Toast 失败不影响设置主流程。
    }
}

/**
 * 子功能①：无障碍服务权限直达对应服务授权详情页。
 * 只改跳转目标（打开 `SubSettings` 并传入参考的 fragment 与 args Bundle），不改任何系统安全校验。
 */
class AccessibilityDirectPageHook : BaseHook() {

    override val key: String = SettingsExtraKeys.A11Y_DIRECT_PAGE

    override fun init() {
        val (activityClass, onCreateMethod) = resolveSettingsActivityOnCreate(target.classLoader)
        val subSettingsClass = findClassOrNull(SUB_SETTINGS_CLASS, target.classLoader)
            ?: throw IllegalStateException("$tag: SubSettings not found")
        // 先确认目标详情 Fragment 类在当前设置包存在，避免跳转后宿主抛 ClassNotFound。
        findClassOrNull(A11Y_DETAIL_FRAGMENT, target.classLoader)
            ?: throw IllegalStateException("$tag: target accessibility fragment not found")

        safeAfter(onCreateMethod, label = "a11y_direct_page") { param ->
            if (!HookPrefs.getBoolean(key, false)) return@safeAfter
            val activity = param.thisObject as? Activity ?: return@safeAfter
            if (!activityClass.isInstance(activity)) return@safeAfter
            val intent = activity.intent ?: return@safeAfter
            if (!A11yPolicy.isAccessibilitySettingsAction(intent.action)) return@safeAfter

            val packageName = resolveSenderPackageName(activity) ?: return@safeAfter
            val (serviceName, summary) = findServiceForPackage(activity, packageName) ?: return@safeAfter
            val pm = activity.packageManager
            val appInfo = runCatching {
                pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0L))
            }.getOrNull() ?: return@safeAfter
            val appName = runCatching { pm.getApplicationLabel(appInfo).toString() }
                .getOrNull()
                ?: packageName

            val args = Bundle().apply {
                putParcelable("component_name", ComponentName(packageName, serviceName))
                putString("package", packageName)
                putString("preference_key", "$packageName/$serviceName")
                putString("summary", summary)
            }
            val detailIntent = Intent(activity, subSettingsClass).apply {
                action = Intent.ACTION_MAIN
                putExtra(":settings:show_fragment_title", appName)
                putExtra(":settings:source_metrics", 0)
                putExtra(":settings:show_fragment_title_resid", -1)
                putExtra(":settings:show_fragment", A11Y_DETAIL_FRAGMENT)
                putExtra(":settings:show_fragment_args", args)
            }
            // 跳转失败时保留原无障碍设置页，不 finish、不抛异常。
            try {
                activity.startActivity(detailIntent)
            } catch (_: Throwable) {
                // 保留原无障碍设置页。
            }
        }
    }
}

/**
 * 子功能②：白名单无障碍服务自动授予。
 *
 * 严格校验服务声明的 `BIND_ACCESSIBILITY_SERVICE` 权限与 `android.accessibilityservice` meta-data，
 * 只把新服务追加进 `ENABLED_ACCESSIBILITY_SERVICES`（保留已有全部服务），有新增才写 Secure 设置；
 * 成功写入后按参考行为提示并 `finish()` 当前请求页，已在列表中（无新增）则停留供用户查看/关闭。
 */
class AccessibilityAutoGrantHook : BaseHook() {

    override val key: String = SettingsExtraKeys.A11Y_AUTO_GRANT

    override fun init() {
        val (activityClass, onCreateMethod) = resolveSettingsActivityOnCreate(target.classLoader)
        safeAfter(onCreateMethod, label = "a11y_auto_grant") { param ->
            // 运行中实时检查总开关，用户关闭后立即停止自动授予。
            if (!HookPrefs.getBoolean(SettingsExtraKeys.A11Y_AUTO_GRANT, false)) return@safeAfter
            val activity = param.thisObject as? Activity ?: return@safeAfter
            if (!activityClass.isInstance(activity)) return@safeAfter
            val intent = activity.intent ?: return@safeAfter
            if (!A11yPolicy.isAccessibilitySettingsAction(intent.action)) return@safeAfter

            val whitelistEntries = parsePackageSet(
                HookPrefs.getString(SettingsExtraKeys.A11Y_WHITELIST, ""),
            )
            if (whitelistEntries.isEmpty()) return@safeAfter
            val whitelistPackages = A11yPolicy.extractWhitelistPackages(whitelistEntries)
            if (whitelistPackages.isEmpty()) return@safeAfter

            val packageName = resolveSenderPackageName(activity) ?: return@safeAfter
            if (packageName !in whitelistPackages) return@safeAfter

            val additions = collectValidWhitelistedServices(activity, whitelistPackages)
            if (additions.isEmpty()) return@safeAfter

            val resolver = activity.contentResolver
            val currentRaw = runCatching {
                Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            }.getOrNull()
            val merged = A11yPolicy.mergeEnabledServices(currentRaw, additions)
            val currentNormalized = A11yPolicy.mergeEnabledServices(currentRaw, emptyList())

            // 仅在有新增服务（合并结果与当前值不同）时写 Secure 设置，避免每次 onCreate 重复写入。
            if (merged == currentNormalized) return@safeAfter

            try {
                val saved = Settings.Secure.putString(
                    resolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    merged,
                )
                if (saved) {
                    Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
                    showToastSafe(activity, "已自动授予白名单应用的无障碍权限")
                    activity.finish()
                } else {
                    showToastSafe(activity, "自动授予无障碍权限失败：系统拒绝写入")
                }
            } catch (se: SecurityException) {
                showToastSafe(activity, "自动授予无障碍权限失败：缺少系统权限")
            } catch (t: Throwable) {
                showToastSafe(activity, "自动授予无障碍权限失败")
            }
        }
    }

    private fun collectValidWhitelistedServices(
        activity: Activity,
        whitelistPackages: Set<String>,
    ): Set<String> {
        val pm = activity.packageManager
        val metaFlags = PackageManager.GET_META_DATA.toLong()
        // 明确查询声明 AccessibilityService intent-filter 的服务，排除其它无关服务。
        val query = Intent(A11Y_SERVICE_ACTION)
        val services = runCatching {
            pm.queryIntentServices(query, PackageManager.ResolveInfoFlags.of(metaFlags))
        }.getOrNull().orEmpty()

        val result = LinkedHashSet<String>()
        for (ri in services) {
            val serviceInfo = ri.serviceInfo ?: continue
            val pkg = serviceInfo.packageName ?: continue
            val name = serviceInfo.name ?: continue
            if (pkg !in whitelistPackages || pkg.isBlank() || name.isBlank()) continue

            val hasMeta = run {
                val cachedMeta = serviceInfo.metaData
                val resolvedMeta = if (cachedMeta != null) {
                    cachedMeta
                } else {
                    runCatching {
                        pm.getServiceInfo(
                            ComponentName(pkg, name),
                            PackageManager.ComponentInfoFlags.of(metaFlags),
                        ).metaData
                    }.getOrNull()
                }
                resolvedMeta?.containsKey(A11yPolicy.A11Y_META_KEY) == true
            }
            if (!A11yPolicy.isValidAccessibilityServiceMeta(serviceInfo.permission, hasMeta)) {
                continue
            }
            result.add(ComponentName(pkg, name).flattenToString())
        }
        return result
    }
}
