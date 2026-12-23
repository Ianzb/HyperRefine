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
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import cn.ianzb.hyperrefine.hook.xposed.setStaticNonFinalBoolean
import java.lang.reflect.Method

/**
 * 禁用应用预加载（触摸预启动 + 系统后台预加载）。
 * 在 miui-services 中核对以下入口（system_server classLoader 可加载）：
 * - PreStartFeedbackImpl.isAllowedPreStartProcess -> boolean false
 * - ProcessManagerService / ProcessStarter / ProcessListStubImpl.preStartProcess -> void 跳过
 * - PreloadAppControllerImpl.preloadAppEnqueue -> void 跳过，isEnable -> boolean false
 * - PreloadAppControllerImpl 非 final static boolean ENABLE 尝试置 false（失败仅记日志）
 */
class DisableAppPreloadHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.DISABLE_APP_PRELOAD

    override fun init() {
        val loader = target.classLoader
        val booleanFalseMethods = LinkedHashSet<Method>()
        val voidSkipMethods = LinkedHashSet<Method>()

        val preStartFeedback = findClassOrNull("com.android.server.am.PreStartFeedbackImpl", loader)
        preStartFeedback?.methodsNamed("isAllowedPreStartProcess", declaredOnly = true) { m ->
            !m.isSynthetic && m.returnType == Boolean::class.javaPrimitiveType
        }?.let { booleanFalseMethods.addAll(it) }

        val preStartVoidHosts = listOf(
            "com.android.server.am.ProcessManagerService",
            "com.android.server.am.ProcessStarter",
            "com.android.server.am.ProcessListStubImpl",
        )
        for (name in preStartVoidHosts) {
            val clazz = findClassOrNull(name, loader) ?: continue
            clazz.methodsNamed("preStartProcess", declaredOnly = true) { m ->
                !m.isSynthetic && m.returnType == Void.TYPE
            }.let { voidSkipMethods.addAll(it) }
        }

        val preloadAppController = findClassOrNull("com.android.server.am.PreloadAppControllerImpl", loader)
        if (preloadAppController != null) {
            preloadAppController.methodsNamed("preloadAppEnqueue", declaredOnly = true) { m ->
                !m.isSynthetic && m.returnType == Void.TYPE
            }.let { voidSkipMethods.addAll(it) }

            preloadAppController.methodsNamed("isEnable", declaredOnly = true) { m ->
                !m.isSynthetic &&
                    m.returnType == Boolean::class.javaPrimitiveType &&
                    m.parameterTypes.isEmpty()
            }.let { booleanFalseMethods.addAll(it) }
        }

        // 至少命中核心预启动拦截点，否则整条开关如实报失败
        if (booleanFalseMethods.isEmpty() || voidSkipMethods.isEmpty()) {
            throw IllegalStateException(
                "$tag: preload interception points incomplete (boolean=${booleanFalseMethods.size}, void=${voidSkipMethods.size})",
            )
        }

        for (m in booleanFalseMethods) {
            safeBefore(m, label = "${key}_boolGate") { param ->
                param.setResultValue(false)
            }
        }
        for (m in voidSkipMethods) {
            safeBefore(m, label = "${key}_voidSkip") { param ->
                param.setResultValue(null)
            }
        }

        if (preloadAppController != null) {
            try {
                setStaticNonFinalBoolean(preloadAppController, "ENABLE", false)
            } catch (t: Throwable) {
                try {
                    HookHelper.log("$tag: PreloadAppControllerImpl.ENABLE write skipped", t)
                } catch (_: Throwable) {
                }
            }
        }
    }
}

/** 绕过链式启动检测器：isAllowedByWakePathRule 与 checkAllowStartActivity 返回 true。 */
class BypassWakePathHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.BYPASS_WAKE_PATH

    override fun init() {
        val loader = target.classLoader
        val clazz = findClassOrNull("com.miui.server.WakePathChecker", loader)
            ?: throw ClassNotFoundException("com.miui.server.WakePathChecker")

        val booleanType = Boolean::class.javaPrimitiveType!!
        val targets = LinkedHashSet<Method>()

        // 已核实 8 参重载：(String, String, String, String, int, int, int, int)Z
        clazz.methodsNamed("isAllowedByWakePathRule", declaredOnly = true) { m ->
            !m.isSynthetic &&
                m.returnType == booleanType &&
                m.parameterTypes.size == 8 &&
                m.parameterTypes.count { it == String::class.java } == 4 &&
                m.parameterTypes.count { it == Int::class.javaPrimitiveType } == 4
        }.let { targets.addAll(it) }

        // 参考同时放行的 5 参入口：(String, String, int, int, Intent)Z
        val checkAllow = clazz.methodOrNull(
            "checkAllowStartActivity",
            String::class.java,
            String::class.java,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
            Intent::class.java,
        )
        if (checkAllow != null && checkAllow.returnType == booleanType) {
            targets.add(checkAllow)
        }

        if (targets.isEmpty()) {
            throw IllegalStateException("$tag: no matching WakePathChecker methods")
        }

        for (m in targets) {
            safeBefore(m, label = "${key}_wakePath") { param ->
                val execMethod = param.executable as? Method
                if (execMethod != null && execMethod.returnType == Boolean::class.javaPrimitiveType) {
                    param.setResultValue(true)
                }
            }
        }
    }
}
