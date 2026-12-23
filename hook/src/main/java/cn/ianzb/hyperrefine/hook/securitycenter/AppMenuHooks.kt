/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.securitycenter

import android.app.Activity
import android.app.AlertDialog
import android.content.DialogInterface
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Menu
import android.view.MenuItem
import android.widget.Toast
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys as SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap

/** 菜单项归属判定的纯逻辑：只有本 Hook 记录过的目标 ID 且等于预期菜单 ID 才归我们处理。 */
internal object AppMenuPolicy {
    fun isOwnedMenuItem(itemId: Int, ownedIds: Set<Int>, expectedMenuId: Int): Boolean =
        itemId == expectedMenuId && itemId in ownedIds

    fun firstValidPackageName(candidates: List<String?>): String? {
        for (candidate in candidates) {
            val trimmed = candidate?.trim()
            if (!trimmed.isNullOrEmpty()) return trimmed
        }
        return null
    }
}

/** 停用应用保护名单与标题纯逻辑（不依赖模块 R 资源或 Android 框架方法）。 */
internal object AppDisablePolicy {
    val DEFAULT_CORE_PROTECTED_PACKAGES: Set<String> = setOf(
        "android",
        "com.android.systemui",
        "com.miui.home",
        "com.android.settings",
        "com.miui.securitycenter",
        "com.miui.packageinstaller",
        "com.android.providers.settings",
        "com.android.phone",
        "com.android.incallui",
        "com.miui.telecom",
        "com.android.permissioncontroller",
        "cn.ianzb.hyperrefine",
        // 参考 HyperCeiler miui_core_app_package_name
        "com.lbe.security.miui",
        "com.android.packageinstaller",
        "com.android.providers.telephony",
        "com.android.shell",
        "com.miui.securitycore",
    )

    fun isProtectedCorePackage(
        pkg: String?,
        coreSet: Set<String> = DEFAULT_CORE_PROTECTED_PACKAGES,
    ): Boolean = pkg.isNullOrBlank() || pkg.trim() in coreSet

    fun menuTitle(isEnabled: Boolean): String = if (isEnabled) "停用应用" else "启用应用"
}

/**
 * 应用详情页目标包名解析器（缓存 Fragment / PackageInfo / ApplicationInfo 字段，不缓存 Activity 强引用）。
 */
private class AppMenuTargetResolver(activityClass: Class<*>, loader: ClassLoader?) {
    private val fragmentFields: List<Field> = collectFields(activityClass) { field ->
        field.type.name == DETAILS_FRAGMENT_CLASS
    }

    private val packageInfoFields: List<Field>
    private val appInfoFields: List<Field>

    init {
        val fragmentFieldTypes = fragmentFields.map { it.type }
        val fragmentClass = fragmentFieldTypes.firstOrNull()
            ?: findClassOrNull(DETAILS_FRAGMENT_CLASS, loader)
        if (fragmentClass != null) {
            packageInfoFields = collectFields(fragmentClass) { it.type == PackageInfo::class.java }
            appInfoFields = collectFields(fragmentClass) { it.type == ApplicationInfo::class.java }
        } else {
            packageInfoFields = emptyList()
            appInfoFields = emptyList()
        }
    }

    fun resolvePackageName(activity: Activity): String? {
        val candidates = ArrayList<String?>()
        try {
            val intent = activity.intent
            candidates.add(intent?.getStringExtra("package_name"))
            candidates.add(intent?.getStringExtra(Intent.EXTRA_PACKAGE_NAME))
        } catch (_: Throwable) {}
        val fragment = fragmentFields.firstNotNullOfOrNull { field ->
            runCatching { field.get(activity) }.getOrNull()
        }
        if (fragment != null) {
            for (field in packageInfoFields) {
                runCatching {
                    (field.get(fragment) as? PackageInfo)?.packageName
                }.getOrNull()?.let { candidates.add(it) }
            }
            for (field in appInfoFields) {
                runCatching {
                    (field.get(fragment) as? ApplicationInfo)?.packageName
                }.getOrNull()?.let { candidates.add(it) }
            }
        }
        return AppMenuPolicy.firstValidPackageName(candidates)
    }

    companion object {
        private const val DETAILS_FRAGMENT_CLASS = "com.miui.appmanager.fragment.ApplicationsDetailsFragment"

        private fun collectFields(startClass: Class<*>, predicate: (Field) -> Boolean): List<Field> {
            val out = ArrayList<Field>()
            var current: Class<*>? = startClass
            while (current != null) {
                for (field in current.declaredFields) {
                    if (predicate(field)) {
                        try { field.isAccessible = true } catch (_: Throwable) {}
                        out.add(field)
                    }
                }
                current = current.superclass
            }
            return out
        }
    }
}

/**
 * 原生应用信息菜单入口（独立菜单 ID `0x481101`）：
 * 菜单项引用与 Activity 归属 ID 均弱引用/WeakHashMap 持有，避免泄漏 Activity；
 * `onOptionsItemSelected` before 仅拦截本 Hook 自己创建的菜单项。
 */
class AospAppInfoEntryHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.AOSP_APP_INFO_ENTRY

    private val lock = Any()
    private val activityIds = WeakHashMap<Activity, MutableSet<Int>>()
    private val ownedItems = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<MenuItem, Boolean>()))

    override fun init() {
        val activityClass = findClassOrNull(DETAILS_ACTIVITY_CLASS, target.classLoader)
            ?: throw IllegalStateException("$tag: ApplicationsDetailsActivity not found")
        val resolver = AppMenuTargetResolver(activityClass, target.classLoader)

        val createMenuMethod: Method = activityClass.methodOrNull("onCreateOptionsMenu", Menu::class.java)
            ?.takeIf { it.returnType == Boolean::class.javaPrimitiveType }
            ?: throw IllegalStateException("$tag: onCreateOptionsMenu signature mismatch")
        val selectMenuMethod: Method = activityClass.methodOrNull("onOptionsItemSelected", MenuItem::class.java)
            ?.takeIf { it.returnType == Boolean::class.javaPrimitiveType }
            ?: throw IllegalStateException("$tag: onOptionsItemSelected signature mismatch")

        safeAfter(createMenuMethod, "aosp_app_info_menu_add") { param ->
            val menu = param.args.getOrNull(0) as? Menu ?: return@safeAfter
            val activity = param.thisObject as? Activity ?: return@safeAfter
            if (menu.findItem(MENU_ID_AOSP_APP_INFO) == null) {
                val item = menu.add(Menu.NONE, MENU_ID_AOSP_APP_INFO, Menu.NONE, MENU_TITLE_AOSP)
                synchronized(lock) {
                    val ids = activityIds[activity] ?: mutableSetOf<Int>().also { activityIds[activity] = it }
                    ids.add(item.itemId)
                }
                ownedItems.add(item)
            }
        }

        safeBefore(selectMenuMethod, "aosp_app_info_menu_click") { param ->
            val item = param.args.getOrNull(0) as? MenuItem ?: return@safeBefore
            val activity = param.thisObject as? Activity ?: return@safeBefore
            val ownedIds: Set<Int> = synchronized(lock) {
                activityIds[activity]?.toSet().orEmpty()
            }
            val owned = AppMenuPolicy.isOwnedMenuItem(item.itemId, ownedIds, MENU_ID_AOSP_APP_INFO) ||
                ownedItems.contains(item)
            if (!owned) return@safeBefore

            // 本 Hook 自有菜单项先消费事件，避免落入宿主后续分支。
            param.setResultValue(true)
            try {
                val pkg = resolver.resolvePackageName(activity)
                if (pkg == null) {
                    showToast(activity, "未获取到应用包名")
                } else {
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
                    val resolved = activity.packageManager.resolveActivity(
                        intent,
                        PackageManager.ResolveInfoFlags.of(0L),
                    )
                    if (resolved != null) {
                        activity.startActivity(intent)
                    } else {
                        showToast(activity, "未找到可打开应用信息的系统页面")
                    }
                }
            } catch (_: Throwable) {}
        }
    }

    companion object {
        private const val DETAILS_ACTIVITY_CLASS = "com.miui.appmanager.ApplicationsDetailsActivity"
        const val MENU_ID_AOSP_APP_INFO: Int = 0x481101
        private const val MENU_TITLE_AOSP = "原生应用信息"
    }
}

/**
 * 应用详情页「停用/启用应用」菜单入口（独立菜单 ID `0x481102`，与 [AospAppInfoEntryHook] 隔离）：
 * 修复参考实现 after 拦截导致原点击已执行、核心包名依赖宿主 R 数组、停用系统应用无确认框三处缺陷。
 */
class AppDisableMenuEntryHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.APP_DISABLE_MENU_ENTRY

    private val lock = Any()
    private val activityIds = WeakHashMap<Activity, MutableSet<Int>>()
    private val ownedItems = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<MenuItem, Boolean>()))

    override fun init() {
        val activityClass = findClassOrNull(DETAILS_ACTIVITY_CLASS, target.classLoader)
            ?: throw IllegalStateException("$tag: ApplicationsDetailsActivity not found")
        val resolver = AppMenuTargetResolver(activityClass, target.classLoader)

        val createMenuMethod: Method = activityClass.methodOrNull("onCreateOptionsMenu", Menu::class.java)
            ?.takeIf { it.returnType == Boolean::class.javaPrimitiveType }
            ?: throw IllegalStateException("$tag: onCreateOptionsMenu signature mismatch")
        val prepareMenuMethod: Method? = activityClass.methodOrNull("onPrepareOptionsMenu", Menu::class.java)
            ?.takeIf { it.returnType == Boolean::class.javaPrimitiveType }
        val selectMenuMethod: Method = activityClass.methodOrNull("onOptionsItemSelected", MenuItem::class.java)
            ?.takeIf { it.returnType == Boolean::class.javaPrimitiveType }
            ?: throw IllegalStateException("$tag: onOptionsItemSelected signature mismatch")

        safeAfter(createMenuMethod, "app_disable_menu_add") { param ->
            val menu = param.args.getOrNull(0) as? Menu ?: return@safeAfter
            val activity = param.thisObject as? Activity ?: return@safeAfter
            if (menu.findItem(MENU_ID_APP_DISABLE) == null) {
                val enabled = runCatching {
                    val pkg = resolver.resolvePackageName(activity) ?: return@runCatching true
                    val appInfo = activity.packageManager.getApplicationInfo(
                        pkg,
                        PackageManager.ApplicationInfoFlags.of(0L),
                    )
                    queryAppEnabled(activity.packageManager, pkg, appInfo)
                }.getOrDefault(true)
                val item = menu.add(
                    Menu.NONE,
                    MENU_ID_APP_DISABLE,
                    Menu.NONE,
                    AppDisablePolicy.menuTitle(enabled),
                )
                synchronized(lock) {
                    val ids = activityIds[activity] ?: mutableSetOf<Int>().also { activityIds[activity] = it }
                    ids.add(item.itemId)
                }
                ownedItems.add(item)
            }
        }

        if (prepareMenuMethod != null) {
            safeAfter(prepareMenuMethod, "app_disable_menu_refresh") { param ->
                val menu = param.args.getOrNull(0) as? Menu ?: return@safeAfter
                val activity = param.thisObject as? Activity ?: return@safeAfter
                val item = menu.findItem(MENU_ID_APP_DISABLE) ?: return@safeAfter
                if (!isOwnedItem(item, activity)) return@safeAfter
                val enabled = runCatching {
                    val pkg = resolver.resolvePackageName(activity) ?: return@runCatching true
                    val appInfo = activity.packageManager.getApplicationInfo(
                        pkg,
                        PackageManager.ApplicationInfoFlags.of(0L),
                    )
                    queryAppEnabled(activity.packageManager, pkg, appInfo)
                }.getOrDefault(true)
                item.setTitle(AppDisablePolicy.menuTitle(enabled))
            }
        }

        safeBefore(selectMenuMethod, "app_disable_menu_click") { param ->
            val item = param.args.getOrNull(0) as? MenuItem ?: return@safeBefore
            val activity = param.thisObject as? Activity ?: return@safeBefore
            if (!isOwnedItem(item, activity)) return@safeBefore

            // 自有菜单项立即消费，原方法不再执行。
            param.setResultValue(true)
            try {
                val pkg = resolver.resolvePackageName(activity)
                if (pkg == null) {
                    showToast(activity, "未获取到应用包名")
                } else if (AppDisablePolicy.isProtectedCorePackage(pkg)) {
                    showToast(activity, "核心系统组件不支持停用")
                } else {
                    val pm = activity.packageManager
                    val appInfo = try {
                        pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0L))
                    } catch (_: PackageManager.NameNotFoundException) {
                        null
                    }
                    if (appInfo == null) {
                        showToast(activity, "应用不存在或已卸载")
                    } else {
                        val enabled = queryAppEnabled(pm, pkg, appInfo)
                        val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                        if (enabled && isSystem) {
                            showDisableSystemConfirmDialog(activity, pkg, pm)
                        } else {
                            applyAppEnabledState(activity, pkg, pm, !enabled)
                        }
                    }
                }
            } catch (_: Throwable) {}
        }
    }

    private fun isOwnedItem(item: MenuItem, activity: Activity): Boolean {
        if (item.itemId != MENU_ID_APP_DISABLE) return false
        val ownedIds: Set<Int> = synchronized(lock) {
            activityIds[activity]?.toSet().orEmpty()
        }
        return AppMenuPolicy.isOwnedMenuItem(item.itemId, ownedIds, MENU_ID_APP_DISABLE) ||
            ownedItems.contains(item)
    }

    private fun queryAppEnabled(pm: PackageManager, pkg: String, appInfo: ApplicationInfo): Boolean {
        val state = runCatching { pm.getApplicationEnabledSetting(pkg) }.getOrNull() ?: return appInfo.enabled
        return state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
            state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
    }

    private fun showDisableSystemConfirmDialog(activity: Activity, pkg: String, pm: PackageManager) {
        runCatching {
            AlertDialog.Builder(activity)
                .setTitle("停用系统应用")
                .setMessage("停用后该应用图标将从桌面消失，部分相关功能可能不可用；之后可回到本页面点击「启用应用」恢复。确定停用吗？")
                .setPositiveButton("确认停用", object : DialogInterface.OnClickListener {
                    override fun onClick(dialog: DialogInterface?, which: Int) {
                        applyAppEnabledState(activity, pkg, pm, false)
                    }
                })
                .setNegativeButton("取消", null)
                .show()
        }.onFailure {
            showToast(activity, "无法弹出确认框，已取消操作")
        }
    }

    private fun applyAppEnabledState(activity: Activity, pkg: String, pm: PackageManager, enable: Boolean) {
        val weakActivity = WeakReference(activity)
        runCatching {
            Thread({
                val error = runCatching {
                    pm.setApplicationEnabledSetting(
                        pkg,
                        if (enable) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                        else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        0,
                    )
                }.exceptionOrNull()

                try {
                    Handler(Looper.getMainLooper()).post {
                        val act = weakActivity.get()
                        if (act != null) {
                            try {
                                if (error == null) {
                                    showToast(act, if (enable) "已启用应用" else "已停用应用")
                                    act.invalidateOptionsMenu()
                                } else {
                                    showToast(act, "操作失败，应用状态未变更")
                                }
                            } catch (_: Throwable) {}
                        }
                    }
                } catch (_: Throwable) {}
            }, "AppDisableWriter").apply {
                isDaemon = true
                start()
            }
        }.onFailure {
            showToast(activity, "操作失败，无法执行停用/启用")
        }
    }

    companion object {
        private const val DETAILS_ACTIVITY_CLASS = "com.miui.appmanager.ApplicationsDetailsActivity"
        const val MENU_ID_APP_DISABLE: Int = 0x481102
    }
}

private fun showToast(activity: Activity, text: String) {
    try {
        Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()
    } catch (_: Throwable) {}
}
