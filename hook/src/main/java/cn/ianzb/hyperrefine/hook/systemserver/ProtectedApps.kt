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
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 受保护应用停用放行的栈帧判定纯逻辑（无 Android 依赖，供 JVM 单测）。 */
internal object ProtectedPolicy {
    private const val MAX_STACK_FRAMES: Int = 100

    /** 挂起与安装替换保护栈片段：命中时必须保留原保护逻辑。 */
    private val PROTECTED_STACK_FRAGMENTS = listOf("SuspendPackageHelper", "InstallPackageHelper")

    fun isProtectedSuspendOrInstallStack(frames: List<String>): Boolean {
        val limit = minOf(frames.size, MAX_STACK_FRAMES)
        for (i in 0 until limit) {
            val line = frames[i]
            if (PROTECTED_STACK_FRAGMENTS.any { line.contains(it) }) return true
        }
        return false
    }

    /** 窄路径（相关功能）：命中设置/包管理器「停用应用」写入路径。 */
    fun isSettingsDisableStack(frames: List<String>): Boolean {
        val limit = minOf(frames.size, MAX_STACK_FRAMES)
        for (i in 0 until limit) {
            val line = frames[i]
            if (line.contains("com.android.server.pm.PackageManagerService") &&
                line.contains("setEnabledSettings")
            ) {
                return true
            }
            if (line.contains("com.android.server.pm.PackageManagerService\$IPackageManagerImpl.setApplicationEnabledSetting")) {
                return true
            }
        }
        return false
    }

    /**
     * 是否跳过 `isPackageStateProtected` 判定（返回 true 表示向调用方返回 false）：
     * - 两关全关 → false；
     * - 栈含挂起/安装保护路径 → 一律 false（即使宽开关开启也不放行）；
     * - 宽开关（PROTECTED_DISABLE_GLOBAL）开 → 其余路径放行；
     * - 仅窄开关（PROTECTED_DISABLE_BYPASS）开 → 仅设置禁用路径命中时放行。
     */
    fun shouldBypassProtectedCheck(
        frames: List<String>,
        narrowEnabled: Boolean,
        wideEnabled: Boolean,
    ): Boolean {
        if (!narrowEnabled && !wideEnabled) return false
        if (isProtectedSuspendOrInstallStack(frames)) return false
        if (wideEnabled) return true
        return isSettingsDisableStack(frames)
    }
}

/**
 * Hook A：相关功能 子开关 1（PROTECTED_FREEZE_ALLOW），跳过 `shouldRestrictEnabledSettingsChange(String, int, int)V`。
 * 同时挂 `PackageManagerServiceImpl` 与父类 `PackageManagerServiceStub` 声明的非抽象 void 实现，
 * 防止子类实现内部调用 `super.` 时绕过限制。
 */
class ProtectedFreezeHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.PROTECTED_FREEZE_ALLOW

    override fun init() {
        val methods = LinkedHashSet<Method>()
        for (className in listOf(
            "com.android.server.pm.PackageManagerServiceImpl",
            "com.android.server.pm.PackageManagerServiceStub",
        )) {
            val clazz = findClassOrNull(className, target.classLoader) ?: continue
            methods.addAll(
                clazz.methodsNamed("shouldRestrictEnabledSettingsChange", declaredOnly = true) { m ->
                    !Modifier.isAbstract(m.modifiers) && m.returnType == java.lang.Void.TYPE
                },
            )
        }
        if (methods.isEmpty()) {
            throw IllegalStateException("$tag: shouldRestrictEnabledSettingsChange non-abstract void method not found")
        }
        for (m in methods) {
            safeBefore(m, label = "${tag}_shouldRestrictEnabledSettingsChange") { param ->
                param.setResultValue(null)
            }
        }
    }
}

/**
 * Hook B：相关功能（窄路径 PROTECTED_DISABLE_BYPASS）与 相关功能 子开关 2（宽路径 PROTECTED_DISABLE_GLOBAL）
 * 共享挂载 `ProtectedPackages.isPackageStateProtected(int userId, String packageName)Z`。
 *
 * 当前 DEX 核实：`com.android.server.pm.ProtectedPackages` 是具体非抽象类，方法签名参数顺序为
 * `(int, String)`（非接口 `PackageManagerInternal` 的 `(String, int)`），返回 boolean。挂该具体类方法即可覆盖
 * `setEnabledSettings`、挂起、安装替换与内部查询等全部 5 个调用点，因此用栈帧与开关收窄。
 */
class ProtectedDisableSharedHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.PROTECTED_DISABLE_BYPASS

    private val enabledKeysSnapshot: List<String> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        listOf(
            SystemServerExtraKeys.PROTECTED_DISABLE_BYPASS,
            SystemServerExtraKeys.PROTECTED_DISABLE_GLOBAL,
        ).filter { HookPrefs.getBoolean(it, false) }
    }

    override val keys: List<String>
        get() = enabledKeysSnapshot

    override fun init() {
        val narrow = SystemServerExtraKeys.PROTECTED_DISABLE_BYPASS in enabledKeysSnapshot
        val wide = SystemServerExtraKeys.PROTECTED_DISABLE_GLOBAL in enabledKeysSnapshot
        if (!narrow && !wide) {
            throw IllegalStateException("$tag: neither narrow nor wide key enabled")
        }

        val clazz = findClassOrNull("com.android.server.pm.ProtectedPackages", target.classLoader)
            ?: throw ClassNotFoundException("com.android.server.pm.ProtectedPackages")
        if (Modifier.isAbstract(clazz.modifiers) || clazz.isInterface) {
            throw IllegalStateException("$tag: ProtectedPackages is not a concrete class")
        }
        val methods = clazz.methodsNamed("isPackageStateProtected") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.returnType == Boolean::class.javaPrimitiveType &&
                m.parameterTypes.size == 2 &&
                m.parameterTypes[0] == Int::class.javaPrimitiveType &&
                m.parameterTypes[1] == String::class.java
        }
        if (methods.isEmpty()) {
            throw IllegalStateException("$tag: ProtectedPackages.isPackageStateProtected(I, String)Z not found")
        }

        for (m in methods) {
            HookHelper.deoptimize(m)
            HookHelper.intercept(m) { chain ->
                val bypass = runCatching {
                    val frames = Thread.currentThread().stackTrace.map { st -> "${st.className}.${st.methodName}" }
                    ProtectedPolicy.shouldBypassProtectedCheck(frames, narrow, wide)
                }.getOrDefault(false)
                if (bypass) false else chain.proceed()
            }
        }
    }
}

/** 受保护应用「禁用/冻结」合并开关组（相关功能 与 相关功能 的 3 个键）。 */
class ProtectedAppsExtraLoad : BaseLoad() {
    override val targetPackages: List<String> = listOf("system")

    override fun onPackageLoaded(target: PackageTarget) {
        if (!target.isSystemServer) return
        if (HookPrefs.getBoolean(SystemServerExtraKeys.PROTECTED_FREEZE_ALLOW, false)) {
            initHook(ProtectedFreezeHook(), true)
        }
        val narrow = HookPrefs.getBoolean(SystemServerExtraKeys.PROTECTED_DISABLE_BYPASS, false)
        val wide = HookPrefs.getBoolean(SystemServerExtraKeys.PROTECTED_DISABLE_GLOBAL, false)
        if (narrow || wide) {
            initHook(ProtectedDisableSharedHook(), true)
        }
    }
}
