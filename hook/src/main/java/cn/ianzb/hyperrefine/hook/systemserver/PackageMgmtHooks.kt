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
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method

/** 安装准备窗口跟踪：基于 ThreadLocal 深度计数，支持嵌套调用并在 finally 中可靠恢复。 */
internal class InstallWindowTracker {
    private val depth = ThreadLocal<Int>()

    fun currentDepth(): Int = depth.get() ?: 0

    fun isActive(): Boolean = currentDepth() > 0

    fun enter() {
        depth.set(currentDepth() + 1)
    }

    fun exit() {
        val next = currentDepth() - 1
        if (next <= 0) depth.remove() else depth.set(next)
    }

    fun <T> runInWindow(block: () -> T): T {
        enter()
        try {
            return block()
        } finally {
            exit()
        }
    }
}

/** 安装与包管理限制放宽纯判定逻辑。 */
internal object InstallPolicy {
    /** PackageManager.INSTALL_BYPASS_LOW_TARGET_SDK_BLOCK，已通过 dexdump 核实值为 16777216。 */
    const val INSTALL_BYPASS_LOW_TARGET_SDK_BLOCK: Int = 0x01000000

    /** 仅在 preparePackage 安装窗口内为 installFlags 叠加低 targetSdk 绕过位，其余位原样保留。 */
    fun applyInstallFlags(currentFlags: Int, inInstallWindow: Boolean): Int {
        return if (inInstallWindow) currentFlags or INSTALL_BYPASS_LOW_TARGET_SDK_BLOCK else currentFlags
    }

    /** 仅在安装准备窗口内把 persistent 视为 false，窗口外保持原值。 */
    fun effectivePersistent(originalPersistent: Boolean, inInstallWindow: Boolean): Boolean {
        return originalPersistent && !inInstallWindow
    }
}

internal fun resolvePreparePackageMethod(loader: ClassLoader?): Method {
    val installRequestClass = findClassOrNull("com.android.server.pm.InstallRequest", loader)
        ?: throw ClassNotFoundException("com.android.server.pm.InstallRequest")
    val helperClass = findClassOrNull("com.android.server.pm.InstallPackageHelper", loader)
        ?: throw ClassNotFoundException("com.android.server.pm.InstallPackageHelper")
    val preferredName = if (android.os.Build.VERSION.SDK_INT >= 36) "preparePackage" else "preparePackageLI"
    val fallbackName = if (preferredName == "preparePackage") "preparePackageLI" else "preparePackage"
    val prepareMethod = helperClass.methodOrNull(preferredName, installRequestClass)
        ?: helperClass.methodOrNull(fallbackName, installRequestClass)
    if (prepareMethod == null || prepareMethod.parameterTypes.size != 1) {
        throw IllegalStateException("InstallPackageHelper.preparePackage(InstallRequest) mismatch")
    }
    return prepareMethod
}

internal fun installPrepareWindowHook(executable: Method, tracker: InstallWindowTracker) {
    HookHelper.deoptimize(executable)
    HookHelper.intercept(executable) { chain ->
        tracker.runInWindow { chain.proceed() }
    }
}

/**
 * 禁用低 targetSdk 安装限制：preparePackage 窗口内让 InstallRequest.getInstallFlags() 带上
 * INSTALL_BYPASS_LOW_TARGET_SDK_BLOCK (0x01000000) 位。
 * 不直接反射改写 InstallArgs 的 final 字段 mInstallFlags（已用 dexdump 核实其为 final），
 * 而是拦截非 final 的 getInstallFlags() 返回值，避免 ART 对 final 实例字段的写入限制。
 */
class LowApiBypassHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.PMS_BYPASS_LOW_API

    override fun init() {
        val loader = target.classLoader
        val prepareMethod = resolvePreparePackageMethod(loader)
        val installRequestClass = prepareMethod.parameterTypes[0]
        val getFlagsMethod = installRequestClass.methodOrNull("getInstallFlags")
        if (getFlagsMethod == null ||
            getFlagsMethod.returnType != Int::class.javaPrimitiveType ||
            getFlagsMethod.parameterTypes.isNotEmpty()
        ) {
            throw IllegalStateException("$tag: InstallRequest.getInstallFlags()I mismatch")
        }

        val tracker = InstallWindowTracker()
        installPrepareWindowHook(prepareMethod, tracker)
        safeAfter(getFlagsMethod, label = "${key}_getInstallFlags") { param ->
            val current = param.result as? Int ?: 0
            param.result = InstallPolicy.applyInstallFlags(current, tracker.isActive())
        }
    }
}

/** 允许覆盖更新受 MIUI 限制的系统应用：跳过 PackageManagerServiceImpl.canBeUpdate(String)V 的抛错检查。 */
class AllowSystemUpdateHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.PMS_ALLOW_SYSTEM_UPDATE

    override fun init() {
        val loader = target.classLoader
        val implClass = findClassOrNull("com.android.server.pm.PackageManagerServiceImpl", loader)
            ?: throw ClassNotFoundException("com.android.server.pm.PackageManagerServiceImpl")

        val method = implClass.methodOrNull("canBeUpdate", String::class.java)
        if (method == null || method.returnType != Void.TYPE || method.parameterTypes.size != 1) {
            throw IllegalStateException("$tag: PackageManagerServiceImpl.canBeUpdate(String)V mismatch")
        }

        safeBefore(method, label = "${key}_canBeUpdate") { param ->
            param.setResultValue(null)
        }
    }
}

/**
 * 禁用 persistent 应用安装保护：仅在 preparePackage 安装准备窗口内（ThreadLocal 深度 > 0）
 * 将 PackageSetting.isPersistent() 返回 false；窗口结束或抛异常均经 finally 恢复，不影响其它调用。
 */
class DisablePersistentHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.PMS_DISABLE_PERSISTENT

    override fun init() {
        val loader = target.classLoader
        val prepareMethod = resolvePreparePackageMethod(loader)
        val packageSettingClass = findClassOrNull("com.android.server.pm.PackageSetting", loader)
            ?: throw ClassNotFoundException("com.android.server.pm.PackageSetting")

        val isPersistentMethod = packageSettingClass.methodOrNull("isPersistent")
        if (isPersistentMethod == null ||
            isPersistentMethod.returnType != Boolean::class.javaPrimitiveType ||
            isPersistentMethod.parameterTypes.isNotEmpty()
        ) {
            throw IllegalStateException("$tag: PackageSetting.isPersistent()Z mismatch")
        }

        val tracker = InstallWindowTracker()
        installPrepareWindowHook(prepareMethod, tracker)
        safeAfter(isPersistentMethod, label = "${key}_isPersistent") { param ->
            val original = param.result as? Boolean ?: return@safeAfter
            param.result = InstallPolicy.effectivePersistent(original, tracker.isActive())
        }
    }
}
