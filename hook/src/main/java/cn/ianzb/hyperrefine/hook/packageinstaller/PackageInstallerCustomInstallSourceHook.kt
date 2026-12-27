/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) 2026 HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package cn.ianzb.hyperrefine.hook.packageinstaller

import android.app.Activity
import android.content.pm.PackageManager
import android.widget.TextView
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

class PackageInstallerCustomInstallSourceHook : BaseHook() {

    override val key: String get() = PackageInstallerAdditionalKeys.CUSTOM_INSTALL_SOURCE

    override fun useDexKit(): Boolean = true

    private var appInfoBindMethod: Method? = null

    @Volatile
    private var appLabel: String? = null

    @Volatile
    private var hostUid: Int? = null

    private val launchFailureLogged = AtomicBoolean(false)
    private val labelFailureLogged = AtomicBoolean(false)

    override fun initDexKit(): Boolean {
        appInfoBindMethod = optionalMember<Method>("custom_source_app_info_bind") { bridge ->
            val classData = bridge.findClass {
                matcher {
                    superClass(APP_INFO_VIEW_OBJECT, StringMatchType.Equals)
                    addFieldForType(Boolean::class.javaObjectType)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: app info holder class not found")
            bridge.findMethod {
                matcher {
                    declaredClass(classData.name, StringMatchType.Equals)
                    returnType(Void.TYPE)
                    paramCount(1)
                }
            }.firstOrNull { it.paramTypeNames == listOf(APP_INFO_VIEW_HOLDER) }
                ?: throw IllegalStateException("$tag: app info bind method not found")
        }
        return true
    }

    override fun init() {
        val loader = target.classLoader
        val installStartClass = findClassOrNull(INSTALL_START_CLASS, loader)
        val packageMethod = Activity::class.java.methodOrNull("getLaunchedFromPackage")
        val uidMethod = Activity::class.java.methodOrNull("getLaunchedFromUid")
        var mounted = 0
        if (packageMethod != null) {
            runCatching {
                validateLaunchMethod(packageMethod, String::class.java)
                HookHelper.intercept(packageMethod) { chain ->
                    val original = chain.proceed()
                    try {
                        appLabel = null
                        val activity = chain.thisObject as? Activity
                            ?: return@intercept original
                        val oriPkg = original as? String
                        if (oriPkg == null || oriPkg == PackageInstallerAdditionalKeys.TARGET_PACKAGE ||
                            !fromInstallStart(activity, installStartClass)
                        ) {
                            return@intercept original
                        }
                        val sourcePackage = selectedSourcePackage() ?: return@intercept original
                        val packageManager = activity.packageManager
                        val realLabel = loadAppLabel(packageManager, oriPkg)
                        val fakeLabel = loadAppLabel(packageManager, sourcePackage)
                        appLabel = if (realLabel != null && fakeLabel != null) {
                            "$realLabel ($fakeLabel)"
                        } else {
                            null
                        }
                        sourcePackage
                    } catch (t: Throwable) {
                        logLaunchFailure("spoof launched package failed", t)
                        original
                    }
                }
            }.onSuccess { mounted++ }
                .onFailure { HookHelper.log("$tag: getLaunchedFromPackage hook failed", it) }
        } else {
            HookHelper.log("$tag: Activity.getLaunchedFromPackage not found")
        }
        if (uidMethod != null) {
            runCatching {
                validateLaunchMethod(uidMethod, Int::class.javaPrimitiveType!!)
                HookHelper.intercept(uidMethod) { chain ->
                    val original = chain.proceed()
                    try {
                        val activity = chain.thisObject as? Activity
                            ?: return@intercept original
                        val oriUid = original as? Int
                        if (oriUid == null || !fromInstallStart(activity, installStartClass) ||
                            !isFromOutside(activity, oriUid)
                        ) {
                            return@intercept original
                        }
                        val sourcePackage = selectedSourcePackage() ?: return@intercept original
                        resolveSourceUid(activity, sourcePackage) ?: 0
                    } catch (t: Throwable) {
                        logLaunchFailure("spoof launched uid failed", t)
                        original
                    }
                }
            }.onSuccess { mounted++ }
                .onFailure { HookHelper.log("$tag: getLaunchedFromUid hook failed", it) }
        } else {
            HookHelper.log("$tag: Activity.getLaunchedFromUid not found")
        }
        if (mounted == 0) {
            throw IllegalStateException("$tag: activity launch source anchors not mounted")
        }
        runCatching { installLabelHook() }
            .onFailure { HookHelper.log("$tag: optional install source label hook failed", it) }
    }

    private fun validateLaunchMethod(method: Method, returnType: Class<*>) {
        check(
            !Modifier.isStatic(method.modifiers) &&
                !Modifier.isAbstract(method.modifiers) &&
                !Modifier.isNative(method.modifiers) &&
                method.parameterCount == 0 &&
                method.returnType == returnType
        ) { "$tag: unexpected ${method.name} signature" }
        method.isAccessible = true
    }

    private fun installLabelHook() {
        val bindMethod = appInfoBindMethod ?: return
        val holderClass = findClassOrNull(APP_INFO_VIEW_HOLDER, target.classLoader) ?: return
        check(
            !Modifier.isStatic(bindMethod.modifiers) &&
                !Modifier.isAbstract(bindMethod.modifiers) &&
                !Modifier.isNative(bindMethod.modifiers) &&
                bindMethod.returnType == Void.TYPE &&
                bindMethod.parameterCount == 1 &&
                bindMethod.parameterTypes[0] == holderClass
        ) { "$tag: unexpected app info bind signature" }
        val holderField = PackageInstallerAdditionalReflection.hierarchyFields(bindMethod.declaringClass)
            .firstOrNull { !Modifier.isStatic(it.modifiers) && it.type == holderClass }
            ?: throw NoSuchFieldException("$tag: app info holder field not found")
        holderField.isAccessible = true
        val getTvInstallSource = holderClass.methodOrNull("getTvInstallSource")
            ?: throw NoSuchMethodException("$tag: getTvInstallSource not found")
        check(
            !Modifier.isStatic(getTvInstallSource.modifiers) &&
                !Modifier.isAbstract(getTvInstallSource.modifiers) &&
                !Modifier.isNative(getTvInstallSource.modifiers) &&
                getTvInstallSource.parameterCount == 0 &&
                TextView::class.java.isAssignableFrom(getTvInstallSource.returnType)
        ) { "$tag: unexpected getTvInstallSource signature" }
        getTvInstallSource.isAccessible = true
        bindMethod.isAccessible = true
        HookHelper.hookAfter(bindMethod) { param ->
            try {
                val label = appLabel ?: return@hookAfter
                val owner = param.thisObject ?: return@hookAfter
                val holder = holderField.get(owner) ?: return@hookAfter
                val textView = getTvInstallSource.invoke(holder) as? TextView ?: return@hookAfter
                val hintId = textView.resources.getIdentifier(
                    INSTALL_SOURCE_STRING,
                    "string",
                    PackageInstallerAdditionalKeys.TARGET_PACKAGE,
                )
                if (hintId != 0) {
                    textView.text = textView.context.getString(hintId, label)
                }
            } catch (t: Throwable) {
                if (labelFailureLogged.compareAndSet(false, true)) {
                    HookHelper.log("$tag: install source label hook failed", t)
                }
            }
        }
    }

    private fun fromInstallStart(activity: Activity, installStartClass: Class<*>?): Boolean {
        if (installStartClass != null && installStartClass.isInstance(activity)) return true
        return try {
            Thread.currentThread().stackTrace.any {
                it.className == INSTALL_START_CLASS && it.methodName == "onCreate"
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun isFromOutside(activity: Activity, uid: Int): Boolean {
        val cached = hostUid
        if (cached != null) return uid != cached
        val resolved = runCatching {
            activity.packageManager.getApplicationInfo(
                PackageInstallerAdditionalKeys.TARGET_PACKAGE,
                PackageManager.ApplicationInfoFlags.of(0L),
            ).uid
        }.getOrNull() ?: return false
        hostUid = resolved
        return uid != resolved
    }

    private fun resolveSourceUid(activity: Activity, sourcePackage: String): Int? {
        val packageManager = activity.packageManager
        val uid = runCatching {
            packageManager.getApplicationInfo(
                sourcePackage,
                PackageManager.ApplicationInfoFlags.of(0L),
            ).uid
        }.getOrNull()
        if (uid != null) return uid
        if (sourcePackage == SOURCE_FILE_EXPLORER) return null
        return runCatching {
            packageManager.getApplicationInfo(
                SOURCE_FILE_EXPLORER,
                PackageManager.ApplicationInfoFlags.of(0L),
            ).uid
        }.getOrNull()
    }

    private fun loadAppLabel(packageManager: PackageManager, packageName: String): String? =
        runCatching {
            packageManager.getApplicationInfo(
                packageName,
                PackageManager.ApplicationInfoFlags.of(0L),
            ).loadLabel(packageManager).toString()
        }.getOrNull()

    private fun selectedSourcePackage(): String? {
        val choice = HookPrefs.getString(PackageInstallerAdditionalKeys.CUSTOM_INSTALL_SOURCE, "0")?.trim()
        return when (choice) {
            null, "", "0" -> null
            "1" -> SOURCE_FILE_EXPLORER
            "2" -> SOURCE_MARKET
            "3" -> HookPrefs.getString(PackageInstallerAdditionalKeys.INSTALL_SOURCE_PKG, "")
                .orEmpty()
                .trim()
                .ifEmpty { SOURCE_FILE_EXPLORER }
            else -> SOURCE_FILE_EXPLORER
        }
    }

    private fun logLaunchFailure(message: String, throwable: Throwable) {
        if (launchFailureLogged.compareAndSet(false, true)) {
            HookHelper.log("$tag: $message", throwable)
        }
    }

    private companion object {
        const val INSTALL_START_CLASS = "com.miui.packageInstaller.InstallStart"
        const val APP_INFO_VIEW_OBJECT =
            "com.miui.packageInstaller.ui.listcomponets.AppInfoViewObject"
        const val APP_INFO_VIEW_HOLDER =
            "com.miui.packageInstaller.ui.listcomponets.AppInfoViewObject\$ViewHolder"
        const val INSTALL_SOURCE_STRING = "dialog_install_source"
        const val SOURCE_FILE_EXPLORER = "com.android.fileexplorer"
        const val SOURCE_MARKET = "com.xiaomi.market"
    }
}
