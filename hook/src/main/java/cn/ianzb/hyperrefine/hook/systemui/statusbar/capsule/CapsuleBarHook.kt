/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 126828eb62ae2d790998d7edfafb99d06b9943c6.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: only the four verified HyperOS 4 hosts are hooked; the capsule is hosted inside
 * MiuiBatteryMeterView and uses the native battery tint/measure/layout callbacks. Unknown hosts are skipped.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import android.view.View
import android.view.ViewGroup
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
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
 * - `IconManager.setBlockList` / `MiuiStatusIconContainer` ignoredSlots：接管 wifi / mobile / vpn；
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
        hits += hookIconManagers(cl, guard)
        hits += hookStatusIconControllers(cl, guard)
        hits += hookStatusIconContainers(cl, guard)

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
            if (method.name != "onMeasure" || method.parameterCount != 2) continue
            if (hookMethodBefore(method, guard) { p ->
                    CapsuleHostManager.onBatteryContainerMeasure(p.thisObject as? View)
                }
            ) hits++
        }
        if (hits > 0) HookHelper.log("$tag: battery container hooked hits=$hits")
        return hits
    }

    // ---------------- native icon coordination ----------------

    private fun hookIconManagers(cl: ClassLoader, guard: StatusBarGuard): Int {
        val cls = findFirst(
            cl,
            "com.android.systemui.statusbar.phone.ui.IconManager",
            "com.android.systemui.statusbar.phone.IconManager",
        ) ?: return 0
        var hits = 0
        for (method in cls.declaredMethods) {
            if (method.name != "setBlockList" || method.parameterCount != 1) continue
            if (!Collection::class.java.isAssignableFrom(method.parameterTypes[0])) continue
            if (hookMethodBefore(method, guard) { p ->
                    val manager = p.thisObject
                    val list = (p.args.getOrNull(0) as? List<*>)?.mapNotNull { it as? String }
                    if (manager != null && list != null) {
                        p.setArg(0, CapsuleBarCoordinator.mergeBlockList(manager, list))
                    }
                }
            ) hits++
        }
        if (hits > 0) HookHelper.log("$tag: IconManager.setBlockList hooked")
        return hits
    }

    private fun hookStatusIconControllers(cl: ClassLoader, guard: StatusBarGuard): Int {
        val cls = findFirst(
            cl,
            "com.android.systemui.statusbar.phone.ui.StatusBarIconControllerImpl",
            "com.android.systemui.statusbar.phone.StatusBarIconControllerImpl",
        ) ?: return 0
        var hits = 0
        for (method in cls.declaredMethods) {
            if (method.name != "addIconGroup" || method.parameterCount != 1) continue
            if (!method.parameterTypes[0].name.contains("IconManager")) continue
            if (hookMethodAfter(method, guard) { p ->
                    val manager = p.args.getOrNull(0) ?: return@hookMethodAfter
                    CapsuleBarCoordinator.onIconGroupRegistered(p.thisObject, manager)
                }
            ) hits++
        }
        if (hits > 0) HookHelper.log("$tag: addIconGroup hooked")
        return hits
    }

    private fun hookStatusIconContainers(cl: ClassLoader, guard: StatusBarGuard): Int {
        val cls = findFirst(
            cl,
            "com.android.systemui.statusbar.views.MiuiStatusIconContainer",
            "com.android.systemui.statusbar.phone.MiuiStatusIconContainer",
        ) ?: return 0
        var hits = 0
        for (method in cls.declaredMethods) {
            if (method.isSynthetic || Modifier.isAbstract(method.modifiers)) continue
            when {
                method.name == "setIgnoredSlots" && method.parameterCount == 1 &&
                    Collection::class.java.isAssignableFrom(method.parameterTypes[0]) -> {
                    if (hookMethodBefore(method, guard) { p ->
                            val group = p.thisObject as? ViewGroup ?: return@hookMethodBefore
                            val raw = p.args.getOrNull(0) as? List<*> ?: return@hookMethodBefore
                            val names = raw.mapNotNull { it as? String }
                            p.setArg(0, CapsuleBarCoordinator.filterIgnoredSlots(group, names))
                        }
                    ) hits++
                }
                method.name == "addIgnoredSlots" && method.parameterCount == 1 &&
                    Collection::class.java.isAssignableFrom(method.parameterTypes[0]) -> {
                    if (hookMethodAfter(method, guard) { p ->
                            val group = p.thisObject as? ViewGroup ?: return@hookMethodAfter
                            CapsuleBarCoordinator.onIgnoredSlotsAdded(group)
                        }
                    ) hits++
                }
                method.name == "onViewAdded" && method.parameterCount == 1 &&
                    View::class.java.isAssignableFrom(method.parameterTypes[0]) -> {
                    if (hookMethodAfter(method, guard) { p ->
                            val group = p.thisObject as? ViewGroup ?: return@hookMethodAfter
                            val child = p.args.getOrNull(0) as? View ?: return@hookMethodAfter
                            CapsuleBarCoordinator.onContainerViewAdded(group, child)
                        }
                    ) hits++
                }
                method.name == "onAttachedToWindow" && method.parameterCount == 0 -> {
                    if (hookMethodAfter(method, guard) { p ->
                            val group = p.thisObject as? ViewGroup ?: return@hookMethodAfter
                            CapsuleBarCoordinator.registerGroup(group)
                        }
                    ) hits++
                }
                method.name == "onLayout" && method.parameterCount == 5 -> {
                    if (hookMethodAfter(method, guard) { p ->
                            val group = p.thisObject as? ViewGroup ?: return@hookMethodAfter
                            CapsuleBarCoordinator.onContainerLayout(group)
                        }
                    ) hits++
                }
                method.name == "onViewRemoved" && method.parameterCount == 1 &&
                    View::class.java.isAssignableFrom(method.parameterTypes[0]) -> {
                    if (hookMethodAfter(method, guard) { p ->
                            val group = p.thisObject as? ViewGroup ?: return@hookMethodAfter
                            val child = p.args.getOrNull(0) as? View ?: return@hookMethodAfter
                            CapsuleBarCoordinator.onContainerViewRemoved(group, child)
                        }
                    ) hits++
                }
            }
        }
        if (hits > 0) HookHelper.log("$tag: status icon container hooked hits=$hits")
        return hits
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
