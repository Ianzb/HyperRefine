/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 7b8a0b8f779f585f10773902127f5c60f2e1ed93.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: the four verified HyperOS 4 hosts keep the capsule inside MiuiBatteryMeterView
 * with native battery tint/measure/layout callbacks; the control center plugin header uses a standalone
 * session via PluginLoader, and unknown hosts stay fail-closed.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import android.view.View
import android.view.ViewGroup
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.systemui.PluginLoader
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarGuard
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.HookParam
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 状态栏胶囊 Hook（常驻安装，内部根据偏好实时启停）。
 *
 * - 四个已验证宿主：HOME / KEYGUARD / QS / QS_FAKE 的 inflate / attach / detach 生命周期；
 * - `MiuiBatteryMeterView`：onMeasure / onLayout / 原生 tint 回调，驱动胶囊尺寸与颜色；
 * - `MiuiStatusIconContainer.onLayout`：同步胶囊外侧左侧图标偏移；
 * - `CapsuleTileBridge`：捕获快捷磁贴供手势点击。
 */
class CapsuleBarHook : BaseHook() {

    override val key: String = CapsuleBarKeys.ENABLED

    override fun init() {
        val cl = target.classLoader ?: return
        val guard = StatusBarGuard(tag)
        var hits = 0

        hits += hookHostLifecycles(cl, guard)
        hits += hookBatterySession(cl, guard)
        hits += hookBatteryContainer(cl, guard)
        hits += hookStatusIconContainers(cl, guard)
        hits += hookPluginHeader(cl, guard)

        runCatching { CapsuleTileBridge.installHooks(cl) }
            .onFailure { HookHelper.log("$tag: tile bridge install failed", it) }

        runCatching {
            HookPrefs.registerListener { CapsuleBarRuntime.onPreferencesChanged() }
        }.onFailure { HookHelper.log("$tag: register preference listener failed", it) }

        runCatching { CapsuleBarRuntime.onHookInstalled() }
            .onFailure { HookHelper.log("$tag: runtime init failed", it) }

        HookHelper.log("$tag: installed hits=$hits")
    }

    // ---------------- host lifecycles ----------------

    private fun hookHostLifecycles(cl: ClassLoader, guard: StatusBarGuard): Int {
        var hits = 0
        for (name in CapsuleBarSlots.HOST_CLASSES) {
            val cls = Reflect.findClassIfExists(name, cl) ?: continue
            if (!View::class.java.isAssignableFrom(cls)) continue
            val start = hits
            for (lifecycle in listOf("onFinishInflate", "onAttachedToWindow", "onDetachedFromWindow")) {
                hits += hookDeclaredAfter(
                    cls,
                    { it.name == lifecycle && it.parameterCount == 0 },
                    guard,
                ) { p ->
                    val host = p.thisObject as? View ?: return@hookDeclaredAfter
                    if (CapsuleBarSlots.locationOfHost(host) == null) return@hookDeclaredAfter
                    if (lifecycle == "onDetachedFromWindow") {
                        CapsuleHostManager.onHostDetached(host)
                    } else {
                        CapsuleHostManager.onHostReady(host)
                    }
                }
            }
            if (hits > start) HookHelper.log("$tag: host lifecycle hooked ${cls.simpleName}")
        }
        return hits
    }

    // ---------------- native battery session ----------------

    private fun hookBatterySession(cl: ClassLoader, guard: StatusBarGuard): Int {
        val cls = Reflect.findClassIfExists(
            "com.android.systemui.statusbar.views.MiuiBatteryMeterView",
            cl,
        ) ?: return 0
        if (!View::class.java.isAssignableFrom(cls)) return 0
        var hits = 0
        for (method in cls.declaredMethods) {
            if (method.isSynthetic || Modifier.isAbstract(method.modifiers)) continue
            when {
                method.name == "onMeasure" && method.parameterCount == 2 -> {
                    if (hookMethodAfter(method, guard) { p ->
                            CapsuleHostManager.onBatteryMeasure(p.thisObject as? View)
                        }
                    ) hits++
                }
                method.name == "onLayout" && method.parameterCount == 5 -> {
                    if (hookMethodAfter(method, guard) { p ->
                            CapsuleHostManager.onBatteryLayout(p.thisObject as? View)
                        }
                    ) hits++
                }
                method.name == "updateLightDarkTint" && method.parameterCount == 6 -> {
                    if (hookMethodAfter(method, guard) { p ->
                            CapsuleHostManager.onBatteryTintChanged(p.thisObject as? View)
                        }
                    ) hits++
                }
                method.name == "onDarkChanged" && method.parameterCount == 3 -> {
                    if (hookMethodAfter(method, guard) { p ->
                            CapsuleHostManager.onBatteryTintChanged(p.thisObject as? View)
                        }
                    ) hits++
                }
                method.name == "onLightDarkTintChanged" && method.parameterCount == 3 -> {
                    if (hookMethodAfter(method, guard) { p ->
                            CapsuleHostManager.onBatteryTintChanged(p.thisObject as? View)
                        }
                    ) hits++
                }
            }
        }
        if (hits > 0) HookHelper.log("$tag: native battery session hooked hits=$hits")
        return hits
    }

    private fun hookBatteryContainer(cl: ClassLoader, guard: StatusBarGuard): Int {
        val cls = Reflect.findClassIfExists(
            "com.android.systemui.statusbar.views.MiuiStatusBatteryContainer",
            cl,
        ) ?: return 0
        if (!View::class.java.isAssignableFrom(cls)) return 0
        var hits = 0
        for (method in cls.declaredMethods) {
            if (method.isSynthetic || Modifier.isAbstract(method.modifiers)) continue
            if (method.name == "onMeasure" && method.parameterCount == 2) {
                if (hookMethodBefore(method, guard) { p ->
                        CapsuleHostManager.onBatteryContainerMeasure(p.thisObject as? View)
                    }
                ) hits++
            } else if (method.name == "setIsHideBattery" && method.parameterCount >= 1 &&
                method.parameterTypes[0] == Boolean::class.javaPrimitiveType
            ) {
                if (hookMethodBefore(method, guard) { p ->
                        val container = p.thisObject as? View ?: return@hookMethodBefore
                        if (p.args.getOrNull(0) != true) return@hookMethodBefore
                        val session = CapsuleHostManager.sessionForView(container) ?: return@hookMethodBefore
                        if (session.isTakeoverActive()) p.setArg(0, false)
                    }
                ) hits++
            }
        }
        if (hits > 0) HookHelper.log("$tag: battery container hooked hits=$hits")
        return hits
    }

    // ---------------- native icon layout coordination ----------------

    private fun hookStatusIconContainers(cl: ClassLoader, guard: StatusBarGuard): Int {
        val cls = findFirst(
            cl,
            "com.android.systemui.statusbar.views.MiuiStatusIconContainer",
            "com.android.systemui.statusbar.phone.MiuiStatusIconContainer",
        ) ?: return 0
        var hits = 0
        for (method in cls.declaredMethods) {
            if (method.isSynthetic || Modifier.isAbstract(method.modifiers)) continue
            if (method.name == "onLayout" && method.parameterCount == 5) {
                if (hookMethodAfter(method, guard) { p ->
                        val group = p.thisObject as? ViewGroup ?: return@hookMethodAfter
                        CapsuleBarCoordinator.onContainerLayout(group)
                    }
                ) hits++
            } else if (method.name == "onViewAdded" && method.parameterCount == 1) {
                if (hookMethodAfter(method, guard) { p ->
                        val group = p.thisObject as? ViewGroup ?: return@hookMethodAfter
                        CapsuleSlotIconManager.syncContainer(group, CapsuleBarRuntime.config)
                    }
                ) hits++
            }
        }
        if (hits > 0) HookHelper.log("$tag: status icon container hooked hits=$hits")
        return hits
    }

    // ---------------- control center plugin header ----------------

    private fun hookPluginHeader(cl: ClassLoader, guard: StatusBarGuard): Int {
        CapsulePluginHeaderHook.install(cl, guard)
        // 控制中心插件顶栏类位于 MIUISystemUIPlugin 独立 ClassLoader，需经 PluginLoader 捕获后再安装。
        PluginLoader.register("capsule_plugin_header", cl) { pluginCl ->
            CapsulePluginHeaderHook.install(pluginCl, guard)
        }
        return 0
    }

    // ---------------- helpers ----------------

    private fun findFirst(cl: ClassLoader, vararg names: String): Class<*>? {
        for (name in names) {
            Reflect.findClassIfExists(name, cl)?.let { return it }
        }
        return null
    }

    private fun hookDeclaredAfter(
        cls: Class<*>,
        predicate: (Method) -> Boolean,
        guard: StatusBarGuard,
        callback: (HookParam) -> Unit,
    ): Int {
        var count = 0
        for (method in cls.declaredMethods) {
            if (method.isSynthetic || Modifier.isAbstract(method.modifiers)) continue
            if (!predicate(method)) continue
            if (hookMethodAfter(method, guard, callback)) count++
        }
        return count
    }

    private fun hookMethodAfter(
        method: Method,
        guard: StatusBarGuard,
        callback: (HookParam) -> Unit,
    ): Boolean = runCatching {
        method.isAccessible = true
        HookHelper.deoptimize(method)
        HookHelper.hookAfter(method) { p -> guard.run { callback(p) } }
    }.isSuccess

    private fun hookMethodBefore(
        method: Method,
        guard: StatusBarGuard,
        callback: (HookParam) -> Unit,
    ): Boolean = runCatching {
        method.isAccessible = true
        HookHelper.deoptimize(method)
        HookHelper.hookBefore(method) { p -> guard.run { callback(p) } }
    }.isSuccess
}
