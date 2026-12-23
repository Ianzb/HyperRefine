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
import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 未知来源安装放行的纯判定逻辑（无 Android 依赖，供 JVM 单测）。 */
internal object UnknownSourcesPolicy {
    /** AppOpsManager.OP_REQUEST_INSTALL_PACKAGES（SDK 隐藏 int 常量，值已由参考与 AOSP 核对为 66）。 */
    const val OP_REQUEST_INSTALL_PACKAGES: Int = 66
    const val MODE_ALLOWED: Int = 0

    /** 仅对 REQUEST_INSTALL_PACKAGES（op 66）放行，其他所有 AppOps 一律不动。 */
    fun isInstallPackagesOp(opCode: Int): Boolean = opCode == OP_REQUEST_INSTALL_PACKAGES

    /** int 型 op mode 计算：仅 op 66 强制 MODE_ALLOWED(0)，其余返回原值。 */
    fun resolveCheckMode(originalMode: Int, opCode: Int): Int =
        if (isInstallPackagesOp(opCode)) MODE_ALLOWED else originalMode

    /** canRequestPackageInstalls 本身只对应安装请求权限；包名非空时才放行。 */
    fun shouldAllowCanRequestInstalls(packageName: String?): Boolean = !packageName.isNullOrBlank()
}

/** 快速安装 V2（参考 SpeedInstall，android.content.pm.PackageInstaller.isSupportedSpeedInstallV2()Z）。 */
class SpeedInstallV2Hook : BaseHook() {
    override val key: String = SystemServerExtraKeys.SPEED_INSTALL_V2

    override fun init() {
        val clazz = findClassOrNull("android.content.pm.PackageInstaller", target.classLoader)
            ?: throw ClassNotFoundException("android.content.pm.PackageInstaller")
        val methods = clazz.methodsNamed("isSupportedSpeedInstallV2") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.returnType == Boolean::class.javaPrimitiveType &&
                m.parameterCount == 0
        }
        if (methods.isEmpty()) {
            throw IllegalStateException("$tag: isSupportedSpeedInstallV2()Z not found")
        }
        for (m in methods) {
            safeAfter(m, label = "${tag}_isSupportedSpeedInstallV2") { param ->
                param.result = true
            }
        }
    }
}

/**
 * 最低签名方案版本降为 v1（参考 BypassSignCheckForT，prefs 键 corepatch_min_sign_scheme_v1）。
 * 真实效果仅为把最低签名方案要求降为 v1，仍需有效签名，并不跳过或免验签。
 */
class MinSignSchemeV1Hook : BaseHook() {
    override val key: String = SystemServerExtraKeys.MIN_SIGN_SCHEME_V1

    override fun init() {
        val clazz = findClassOrNull("android.util.apk.ApkSignatureVerifier", target.classLoader)
            ?: throw ClassNotFoundException("android.util.apk.ApkSignatureVerifier")
        val methods = clazz.methodsNamed("getMinimumSignatureSchemeVersionForTargetSdk") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.returnType == Int::class.javaPrimitiveType &&
                m.parameterCount >= 1 &&
                m.parameterTypes[0] == Int::class.javaPrimitiveType
        }
        if (methods.isEmpty()) {
            throw IllegalStateException("$tag: getMinimumSignatureSchemeVersionForTargetSdk not found")
        }
        for (m in methods) {
            safeAfter(m, label = "${tag}_minScheme") { param ->
                param.result = MIN_SCHEME_V1
            }
        }
    }

    private companion object {
        const val MIN_SCHEME_V1: Int = 1
    }
}

/**
 * 默认允许全部应用请求未知来源安装（参考 BypassUnknownSourcesRestrictions，严格收窄到 op 66）。
 *
 * 当前 DEX 类型核对：
 * - `AppOpsService.checkOperation*` 返回 int（0 = AppOpsManager.MODE_ALLOWED），after 仅对 args[0]==66 改 0；
 * - `AppOpsService.noteOperation*` 返回 `android.app.SyncNotedAppOp`（不是 int！），其 `mOpMode` 是 private final int，
 *   禁止反射写 final 字段；改为读取原结果的 getOpMode/getAttributionTag/getPackageName，若 mode 非 0 则通过
 *   已核实参数顺序为 `(opMode, opCode, attributionTag, packageName)` 的构造器构造新 `SyncNotedAppOp` 替换返回值；
 * - `IPackageManagerBase.canRequestPackageInstalls(String, int)Z` 与 `ComputerEngine.canRequestPackageInstalls(String, int, int, boolean)Z`
 *   均返回 boolean，after 对非空包名改 true。
 */
class UnknownSourcesHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.BYPASS_UNKNOWN_SOURCES

    override fun init() {
        val appOpsClass = findClassOrNull("com.android.server.appop.AppOpsService", target.classLoader)
            ?: throw ClassNotFoundException("com.android.server.appop.AppOpsService")
        val ipmBaseClass = findClassOrNull("com.android.server.pm.IPackageManagerBase", target.classLoader)
            ?: throw ClassNotFoundException("com.android.server.pm.IPackageManagerBase")
        val computerEngineClass = findClassOrNull("com.android.server.pm.ComputerEngine", target.classLoader)
            ?: throw ClassNotFoundException("com.android.server.pm.ComputerEngine")
        val syncOpClass = findClassOrNull("android.app.SyncNotedAppOp", target.classLoader)
            ?: throw ClassNotFoundException("android.app.SyncNotedAppOp")

        val checkMethods = LinkedHashSet<Method>()
        for (name in listOf("checkOperation", "checkOperationForDevice", "checkOperationRaw", "checkOperationRawForDevice", "checkOperationImpl", "checkOperationUnchecked")) {
            checkMethods.addAll(
                appOpsClass.methodsNamed(name) { m ->
                    !Modifier.isAbstract(m.modifiers) &&
                        m.returnType == Int::class.javaPrimitiveType &&
                        m.parameterCount >= 3 &&
                        m.parameterTypes[0] == Int::class.javaPrimitiveType &&
                        m.parameterTypes[1] == Int::class.javaPrimitiveType &&
                        m.parameterTypes[2] == String::class.java
                },
            )
        }

        val noteMethods = LinkedHashSet<Method>()
        for (name in listOf("noteOperation", "noteOperationForDevice", "noteOperationImpl")) {
            noteMethods.addAll(
                appOpsClass.methodsNamed(name) { m ->
                    !Modifier.isAbstract(m.modifiers) &&
                        m.returnType.name == "android.app.SyncNotedAppOp" &&
                        m.parameterCount >= 4 &&
                        m.parameterTypes[0] == Int::class.javaPrimitiveType
                },
            )
        }

        val canRequestMethods = LinkedHashSet<Method>()
        canRequestMethods.addAll(
            ipmBaseClass.methodsNamed("canRequestPackageInstalls") { m ->
                !Modifier.isAbstract(m.modifiers) && m.returnType == Boolean::class.javaPrimitiveType
            },
        )
        canRequestMethods.addAll(
            computerEngineClass.methodsNamed("canRequestPackageInstalls") { m ->
                !Modifier.isAbstract(m.modifiers) && m.returnType == Boolean::class.javaPrimitiveType
            },
        )

        if (checkMethods.isEmpty() || noteMethods.isEmpty() || canRequestMethods.isEmpty()) {
            throw IllegalStateException(
                "$tag: AppOps or canRequestPackageInstalls anchors incomplete " +
                    "(check=${checkMethods.size}, note=${noteMethods.size}, canRequest=${canRequestMethods.size})",
            )
        }

        val ctor: Constructor<*> = syncOpClass.getDeclaredConstructor(
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            String::class.java,
            String::class.java,
        )
        val getOpMode = syncOpClass.methodOrNull("getOpMode")
            ?.takeIf { it.returnType == Int::class.javaPrimitiveType && it.parameterCount == 0 }
            ?: throw NoSuchMethodException("SyncNotedAppOp.getOpMode()I")
        val getAttributionTag = syncOpClass.methodOrNull("getAttributionTag")
            ?.takeIf { it.returnType == String::class.java && it.parameterCount == 0 }
            ?: throw NoSuchMethodException("SyncNotedAppOp.getAttributionTag()String")
        val getPackageName = syncOpClass.methodOrNull("getPackageName")
            ?.takeIf { it.returnType == String::class.java && it.parameterCount == 0 }
            ?: throw NoSuchMethodException("SyncNotedAppOp.getPackageName()String")

        for (m in checkMethods) {
            safeAfter(m, label = "${tag}_checkOp") { param ->
                val opCode = param.args.getOrNull(0) as? Int ?: return@safeAfter
                val original = param.result as? Int ?: return@safeAfter
                val resolved = UnknownSourcesPolicy.resolveCheckMode(original, opCode)
                if (resolved != original) param.result = resolved
            }
        }

        for (m in noteMethods) {
            safeAfter(m, label = "${tag}_noteOp") { param ->
                val opCode = param.args.getOrNull(0) as? Int ?: return@safeAfter
                if (!UnknownSourcesPolicy.isInstallPackagesOp(opCode)) return@safeAfter
                val resultObj = param.result ?: return@safeAfter
                if (!syncOpClass.isInstance(resultObj)) return@safeAfter
                val currentMode = runCatching { getOpMode.invoke(resultObj) as? Int }.getOrNull()
                if (currentMode == UnknownSourcesPolicy.MODE_ALLOWED) return@safeAfter
                val attrTag = runCatching { getAttributionTag.invoke(resultObj) as? String }.getOrNull()
                val pkgName = runCatching { getPackageName.invoke(resultObj) as? String }.getOrNull()
                    ?: (param.args.getOrNull(2) as? String)
                if (pkgName.isNullOrEmpty()) return@safeAfter
                val replacement = runCatching {
                    ctor.newInstance(UnknownSourcesPolicy.MODE_ALLOWED, opCode, attrTag, pkgName)
                }.getOrNull() ?: return@safeAfter
                param.result = replacement
            }
        }

        for (m in canRequestMethods) {
            safeAfter(m, label = "${tag}_canRequest") { param ->
                val pkg = param.args.getOrNull(0) as? String
                if (UnknownSourcesPolicy.shouldAllowCanRequestInstalls(pkg)) {
                    param.result = true
                }
            }
        }
    }
}

/** 禁用隔离应用安装检查（参考 BypassIsolationViolation，verifyIsolationViolation 为 void 方法跳过执行）。 */
class BypassIsolationViolationHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.BYPASS_ISOLATION_VIOLATION

    override fun init() {
        val clazz = findClassOrNull("com.android.server.pm.PackageManagerServiceImpl", target.classLoader)
            ?: throw ClassNotFoundException("com.android.server.pm.PackageManagerServiceImpl")
        val methods = clazz.methodsNamed("verifyIsolationViolation") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.returnType == java.lang.Void.TYPE &&
                m.parameterTypes.size == 2 &&
                m.parameterTypes[0].name == "com.android.internal.pm.parsing.pkg.ParsedPackage" &&
                m.parameterTypes[1].name == "com.android.server.pm.InstallSource"
        }
        if (methods.isEmpty()) {
            throw IllegalStateException("$tag: verifyIsolationViolation(ParsedPackage, InstallSource)V not found")
        }
        for (m in methods) {
            safeBefore(m, label = "${tag}_verifyIsolationViolation") { param ->
                param.setResultValue(null)
            }
        }
    }
}

/** system_server 包安装 / 签名校验相关开关集合。 */
class ServerPackageInstallExtraLoad : BaseLoad() {
    override val targetPackages: List<String> = listOf("system")

    override fun onPackageLoaded(target: PackageTarget) {
        if (!target.isSystemServer) return
        if (HookPrefs.getBoolean(SystemServerExtraKeys.SPEED_INSTALL_V2, false)) {
            initHook(SpeedInstallV2Hook(), true)
        }
        if (HookPrefs.getBoolean(SystemServerExtraKeys.BYPASS_UNKNOWN_SOURCES, false)) {
            initHook(UnknownSourcesHook(), true)
        }
        if (HookPrefs.getBoolean(SystemServerExtraKeys.BYPASS_ISOLATION_VIOLATION, false)) {
            initHook(BypassIsolationViolationHook(), true)
        }
        if (HookPrefs.getBoolean(SystemServerExtraKeys.MIN_SIGN_SCHEME_V1, false)) {
            initHook(MinSignSchemeV1Hook(), true)
        }
    }
}
