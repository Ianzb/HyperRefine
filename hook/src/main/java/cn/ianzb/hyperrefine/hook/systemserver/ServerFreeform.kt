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
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 小窗栈数等纯判定逻辑（无 Android 依赖，供 JVM 单测）。 */
internal object FreeformPolicy {
    const val DEFAULT_RELAXED_STACK: Int = 6
    const val MAX_SAFE_STACK: Int = 8

    /**
     * 计算放宽后的小窗最大栈数：
     * - 系统原值小于目标值时提升到 [targetCap]（默认 6）；
     * - 硬上限 [MAX_SAFE_STACK]（8），绝不返回参考里的 256，防止多窗口任务膨胀。
     */
    fun relaxedStackLimit(original: Int, targetCap: Int = DEFAULT_RELAXED_STACK): Int {
        val safeTarget = targetCap.coerceIn(1, MAX_SAFE_STACK)
        return minOf(maxOf(original, safeTarget), MAX_SAFE_STACK)
    }
}

/**
 * 去小窗黑名单（对应参考 DisableFreeformBlackList，prefs 键 system_framework_disable_freeform_blacklist）。
 *
 * 收窄安全修正：
 * - 直接清空 `MiuiMultiWindowAdapter` / `MiuiMultiWindowUtils` 的小窗黑名单查询返回（每次返回新 ArrayList，不写 static final 字段）；
 * - 借用官方 `mDevEnableNonResizableMultiWindow` 开关放行不可缩放应用进入多窗口，并跳过 SettingsObserver 重置；
 * - 不全局强改 `Task.isResizeable()` / `ActivityTaskManager.supportsSplitScreen()`，避免影响分屏与普通窗口缩放语义。
 */
class FreeformBlacklistHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.FREEFORM_BLACKLIST_BYPASS

    override fun init() {
        val adapterClass = findClassOrNull("android.util.MiuiMultiWindowAdapter", target.classLoader)
            ?: throw ClassNotFoundException("android.util.MiuiMultiWindowAdapter")
        val utilsClass = findClassOrNull("android.util.MiuiMultiWindowUtils", target.classLoader)
            ?: throw ClassNotFoundException("android.util.MiuiMultiWindowUtils")
        val atmClass = findClassOrNull("com.android.server.wm.ActivityTaskManagerService", target.classLoader)
            ?: throw ClassNotFoundException("com.android.server.wm.ActivityTaskManagerService")
        val observerClass = findClassOrNull(
            "com.android.server.wm.WindowManagerService\$SettingsObserver",
            target.classLoader,
        )

        val adapterListMethods = LinkedHashSet<Method>()
        for (name in BLACKLIST_LIST_GETTERS) {
            adapterListMethods.addAll(
                adapterClass.methodsNamed(name) { m ->
                    !Modifier.isAbstract(m.modifiers) && List::class.java.isAssignableFrom(m.returnType)
                },
            )
        }
        if (adapterListMethods.isEmpty()) {
            throw IllegalStateException("$tag: no blacklist list getters found on ${adapterClass.name}")
        }

        val adapterPinBoolFalse = adapterClass.methodsNamed("isInForegroundPinAppBlackList") { m ->
            !Modifier.isAbstract(m.modifiers) && m.returnType == Boolean::class.javaPrimitiveType
        }

        val utilsListMethods = LinkedHashSet<Method>()
        for (name in listOf("getFreeformBlackList", "getAbnormalFreeformBlackList")) {
            utilsListMethods.addAll(
                utilsClass.methodsNamed(name) { m ->
                    !Modifier.isAbstract(m.modifiers) && List::class.java.isAssignableFrom(m.returnType)
                },
            )
        }

        val utilsBoolTrueMethods = LinkedHashSet<Method>()
        for (name in listOf("isForceResizeable", "supportFreeform")) {
            utilsBoolTrueMethods.addAll(
                utilsClass.methodsNamed(name) { m ->
                    !Modifier.isAbstract(m.modifiers) && m.returnType == Boolean::class.javaPrimitiveType
                },
            )
        }

        val devField = atmClass.fieldOrNull("mDevEnableNonResizableMultiWindow")
            ?.takeIf { f ->
                f.type == Boolean::class.javaPrimitiveType &&
                    !Modifier.isStatic(f.modifiers) &&
                    !Modifier.isFinal(f.modifiers)
            }
        val retrieveMethods = if (devField != null) {
            atmClass.methodsNamed("retrieveSettings") { m ->
                !Modifier.isAbstract(m.modifiers) && m.returnType == java.lang.Void.TYPE
            }
        } else {
            emptyList()
        }
        val observerSkipMethods = observerClass?.methodsNamed("updateDevEnableNonResizableMultiWindow") { m ->
            !Modifier.isAbstract(m.modifiers) && m.returnType == java.lang.Void.TYPE
        }.orEmpty()

        // 解析全部完成后再统一挂载，保证 fail-closed 时不会留下半套 hook。
        for (m in adapterListMethods + utilsListMethods) {
            safeAfter(m, label = "${tag}_list") { param ->
                param.result = ArrayList<String>()
            }
        }
        for (m in adapterPinBoolFalse) {
            safeAfter(m, label = "${tag}_pin_bool") { param ->
                param.result = false
            }
        }
        for (m in utilsBoolTrueMethods) {
            safeAfter(m, label = "${tag}_utils_bool") { param ->
                param.result = true
            }
        }
        if (devField != null) {
            for (m in retrieveMethods) {
                safeAfter(m, label = "${tag}_dev_multiwindow") { param ->
                    val self = param.thisObject ?: return@safeAfter
                    try {
                        devField.setBoolean(self, true)
                    } catch (_: Throwable) {
                    }
                }
            }
        }
        for (m in observerSkipMethods) {
            safeBefore(m, label = "${tag}_observer_skip") { param ->
                param.setResultValue(null)
            }
        }
    }

    private companion object {
        val BLACKLIST_LIST_GETTERS = listOf(
            "getFreeformBlackList",
            "getFreeformBlackListFromCloud",
            "getAbnormalFreeformBlackList",
            "getAbnormalFreeformBlackListFromCloud",
            "getStartFromFreeformBlackList",
            "getStartFromFreeformBlackListFromCloud",
            "getForegroundPinAppBlackList",
            "getForegroundPinAppBlackListFromCloud",
        )
    }
}

/** 小窗气泡/多小窗支持（对应参考 FreeformBubble，prefs 键 system_framework_freeform_bubble）。 */
class FreeformBubbleHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.FREEFORM_BUBBLE

    override fun init() {
        val implClass = findClassOrNull("com.android.server.wm.MiuiFreeformServiceImpl", target.classLoader)
        val methods = implClass?.methodsNamed("multiFreeFormSupported") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.returnType == Boolean::class.javaPrimitiveType &&
                m.parameterTypes.size == 1 &&
                m.parameterTypes[0].name == "android.content.Context"
        }.orEmpty()
        if (methods.isEmpty()) {
            throw IllegalStateException("$tag: multiFreeFormSupported(Context) not found")
        }
        for (m in methods) {
            safeBefore(m, label = "${tag}_multiFreeFormSupported") { param ->
                param.setResultValue(true)
            }
        }
    }
}

/** 放宽小窗最大栈数（对应参考 FreeFormCount，prefs 键 system_framework_freeform_count；256 收敛至 6/上限 8）。 */
class FreeformMaxStackHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.FREEFORM_MAX_STACK

    override fun init() {
        val strategyClass = findClassOrNull(
            "com.android.server.wm.MiuiFreeFormStackDisplayStrategy",
            target.classLoader,
        ) ?: throw ClassNotFoundException("com.android.server.wm.MiuiFreeFormStackDisplayStrategy")

        val methods = LinkedHashSet<Method>()
        for (name in listOf("getMaxMiuiFreeFormStackCount", "getMaxMiuiFreeFormStackCountForFlashBack")) {
            methods.addAll(
                strategyClass.methodsNamed(name) { m ->
                    !Modifier.isAbstract(m.modifiers) &&
                        m.returnType == Int::class.javaPrimitiveType
                },
            )
        }
        if (methods.isEmpty()) {
            throw IllegalStateException("$tag: getMaxMiuiFreeFormStackCount not found")
        }
        for (m in methods) {
            safeAfter(m, label = "${tag}_stackCount") { param ->
                val original = param.result as? Int ?: 0
                param.result = FreeformPolicy.relaxedStackLimit(original)
            }
        }
    }
}

/** 贴边小窗保持前台活动（对应参考 UnForegroundPin.java，prefs 键 system_framework_freeform_foreground_pin）。 */
class FreeformPinForegroundHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.FREEFORM_PIN_FOREGROUND

    override fun init() {
        val gestureClass = findClassOrNull(
            "com.android.server.wm.MiuiFreeFormGestureController",
            target.classLoader,
        ) ?: throw ClassNotFoundException("com.android.server.wm.MiuiFreeFormGestureController")

        val methods = gestureClass.methodsNamed("needForegroundPin") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.returnType == Boolean::class.javaPrimitiveType &&
                m.parameterTypes.size == 1 &&
                m.parameterTypes[0].name == "com.android.server.wm.MiuiFreeFormActivityStack"
        }
        if (methods.isEmpty()) {
            throw IllegalStateException("$tag: needForegroundPin not found")
        }
        for (m in methods) {
            safeBefore(m, label = "${tag}_needForegroundPin") { param ->
                param.setResultValue(true)
            }
        }
    }
}

/** system_server 小窗能力解锁（4 个独立子开关）。 */
class ServerFreeformExtraLoad : BaseLoad() {
    override val targetPackages: List<String> = listOf("system")

    override fun onPackageLoaded(target: PackageTarget) {
        if (!target.isSystemServer) return
        if (HookPrefs.getBoolean(SystemServerExtraKeys.FREEFORM_BLACKLIST_BYPASS, false)) {
            initHook(FreeformBlacklistHook(), true)
        }
        if (HookPrefs.getBoolean(SystemServerExtraKeys.FREEFORM_BUBBLE, false)) {
            initHook(FreeformBubbleHook(), true)
        }
        if (HookPrefs.getBoolean(SystemServerExtraKeys.FREEFORM_MAX_STACK, false)) {
            initHook(FreeformMaxStackHook(), true)
        }
        if (HookPrefs.getBoolean(SystemServerExtraKeys.FREEFORM_PIN_FOREGROUND, false)) {
            initHook(FreeformPinForegroundHook(), true)
        }
        initHook(FreeformJumpHook(), true)
    }
}
