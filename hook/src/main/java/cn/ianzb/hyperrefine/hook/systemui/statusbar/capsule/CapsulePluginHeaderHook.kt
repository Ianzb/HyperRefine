/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 7b8a0b8f779f585f10773902127f5c60f2e1ed93.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: hooks the HyperOS control center plugin header adapters and registers the
 * header container as a standalone capsule host; every probe is optional and fail-closed.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import android.view.View
import android.view.ViewGroup
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarGuard
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

/** HyperOS 控制中心插件顶栏的运行时探测与 Hook 安装。 */
internal object CapsulePluginHeaderHook {
    private const val TAG = "CapsuleBar plugin header"

    const val CLS_CONTROL_CENTER_WINDOW =
        "miui.systemui.controlcenter.windowview.ControlCenterWindowViewImpl"
    const val CLS_MAIN_PANEL_CONTROLLER =
        "miui.systemui.controlcenter.panel.main.MainPanelController"
    const val CLS_MAIN_PANEL_HEADER_CONTROLLER =
        "miui.systemui.controlcenter.panel.main.header.MainPanelHeaderController"
    const val CLS_MIUI_CONTROL_CENTER =
        "miui.systemui.controlcenter.MiuiControlCenter"

    private const val FIELD_CONTROL_CENTER_HEADER = "controlCenterHeader"
    private const val FIELD_HEADER_CONTROLLER_2 = "headerController2"

    private val HEADER_CONTAINER_IDS = arrayOf(
        "fake_status_bar_icons",
        "header_status_bar_icons",
        "fake_status_bar",
        "main_panel_header",
    )

    private val hookedLoaders: MutableSet<ClassLoader> =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))

    fun install(cl: ClassLoader?, guard: StatusBarGuard) {
        if (cl == null) return
        if (!supports(cl)) return
        if (!hookedLoaders.add(cl)) return
        var hits = 0
        try {
            val windowCls = Reflect.findClassIfExists(CLS_CONTROL_CENTER_WINDOW, cl)
            if (windowCls != null && View::class.java.isAssignableFrom(windowCls)) {
                hits += hookDeclared(windowCls, listOf("onFinishInflate", "onAttachedToWindow"), guard) { p ->
                    (p.thisObject as? ViewGroup)?.let { root ->
                        root.post { tryAttach(root) }
                        root.postDelayed({ tryAttach(root) }, 450L)
                    }
                }
                hits += hookDeclared(windowCls, listOf("onDetachedFromWindow"), guard) { p ->
                    (p.thisObject as? View)?.let { root ->
                        CapsuleHostManager.onPluginHeaderDetachedUnder(root)
                    }
                }
            }

            val headerCtrlCls = Reflect.findClassIfExists(CLS_MAIN_PANEL_HEADER_CONTROLLER, cl)
            if (headerCtrlCls != null) {
                hits += hookDeclared(
                    headerCtrlCls,
                    listOf("onCreate", "onMainPanelVisibleChanged", "onModeChanged"),
                    guard,
                ) { p ->
                    val self = p.thisObject ?: return@hookDeclared
                    val header = Reflect.getObjectField(self, FIELD_CONTROL_CENTER_HEADER) as? ViewGroup
                        ?: return@hookDeclared
                    header.post { tryAttach(header) }
                    header.postDelayed({ tryAttach(header) }, 350L)
                }
            }

            val mainPanelCtrlCls = Reflect.findClassIfExists(CLS_MAIN_PANEL_CONTROLLER, cl)
            if (mainPanelCtrlCls != null) {
                hits += hookDeclared(mainPanelCtrlCls, listOf("onCreate", "onChildrenCreated"), guard) { p ->
                    val self = p.thisObject ?: return@hookDeclared
                    val hc = Reflect.getObjectField(self, FIELD_HEADER_CONTROLLER_2) ?: return@hookDeclared
                    val header = Reflect.getObjectField(hc, FIELD_CONTROL_CENTER_HEADER) as? ViewGroup
                        ?: return@hookDeclared
                    header.post { tryAttach(header) }
                }
            }

            val entryCls = Reflect.findClassIfExists(CLS_MIUI_CONTROL_CENTER, cl)
            if (entryCls != null) {
                hits += hookDeclared(entryCls, listOf("onCreated"), guard) { p ->
                    val pluginCl = p.thisObject?.javaClass?.classLoader
                    if (pluginCl != null && pluginCl !== cl) install(pluginCl, guard)
                }
            }
        } catch (t: Throwable) {
            HookHelper.log("$TAG install failed", t)
        }
        HookHelper.log("$TAG installed hits=$hits loader=${cl.javaClass.simpleName}")
    }

    private fun supports(cl: ClassLoader): Boolean {
        val windowCls = Reflect.findClassIfExists(CLS_CONTROL_CENTER_WINDOW, cl)
        val headerCtrlCls = Reflect.findClassIfExists(CLS_MAIN_PANEL_HEADER_CONTROLLER, cl)
        val mainPanelCtrlCls = Reflect.findClassIfExists(CLS_MAIN_PANEL_CONTROLLER, cl)
        val entryCls = Reflect.findClassIfExists(CLS_MIUI_CONTROL_CENTER, cl)
        if (windowCls == null && headerCtrlCls == null && mainPanelCtrlCls == null && entryCls == null) {
            return false
        }
        return hasAnyDeclaredMethod(windowCls, "onFinishInflate", "onAttachedToWindow") ||
            hasAnyDeclaredMethod(headerCtrlCls, "onCreate", "onMainPanelVisibleChanged", "onModeChanged") ||
            hasAnyDeclaredMethod(mainPanelCtrlCls, "onCreate", "onChildrenCreated") ||
            hasDeclaredField(headerCtrlCls, FIELD_CONTROL_CENTER_HEADER) ||
            hasDeclaredField(mainPanelCtrlCls, FIELD_HEADER_CONTROLLER_2) ||
            entryCls != null
    }

    private fun hasAnyDeclaredMethod(cls: Class<*>?, vararg names: String): Boolean {
        if (cls == null) return false
        val declared = cls.declaredMethods
        for (name in names) {
            if (declared.any { it.name == name }) return true
        }
        return false
    }

    private fun hasDeclaredField(cls: Class<*>?, name: String): Boolean {
        if (cls == null) return false
        var current: Class<*>? = cls
        var depth = 0
        while (current != null && current != Any::class.java && depth < 6) {
            if (current.declaredFields.any { it.name == name }) return true
            current = current.superclass
            depth++
        }
        return false
    }

    private fun hookDeclared(
        cls: Class<*>,
        names: List<String>,
        guard: StatusBarGuard,
        callback: (cn.ianzb.hyperrefine.hook.xposed.HookParam) -> Unit,
    ): Int {
        var hits = 0
        for (method in cls.declaredMethods) {
            if (method.isSynthetic || Modifier.isAbstract(method.modifiers)) continue
            if (method.name !in names) continue
            if (hookAfter(method, guard, callback)) hits++
        }
        return hits
    }

    private fun hookAfter(
        method: Method,
        guard: StatusBarGuard,
        callback: (cn.ianzb.hyperrefine.hook.xposed.HookParam) -> Unit,
    ): Boolean = runCatching {
        method.isAccessible = true
        HookHelper.deoptimize(method)
        HookHelper.hookAfter(method) { p -> guard.run { callback(p) } }
    }.isSuccess

    private fun tryAttach(root: ViewGroup) {
        runCatching {
            if (root.context == null) return
            val target = resolveContainer(root) ?: return
            val existing = CapsuleSlotIconManager.findExistingCapsule(root)
            if (existing != null && !CapsuleBarSlots.isPluginHeaderCapsule(existing)) {
                HookHelper.log("$TAG skip: existing capsule tag=${existing.tag}")
                return
            }
            if (!target.isAttachedToWindow) {
                target.post { CapsuleHostManager.onPluginHeaderReady(target) }
                return
            }
            CapsuleHostManager.onPluginHeaderReady(target)
        }.onFailure { HookHelper.log("$TAG attach failed", it) }
    }

    private fun resolveContainer(root: ViewGroup): ViewGroup? {
        val res = root.resources
        val pkg = root.context.packageName
        for (name in HEADER_CONTAINER_IDS) {
            var id = res.getIdentifier(name, "id", pkg)
            if (id == 0 && pkg != "com.android.systemui") {
                id = res.getIdentifier(name, "id", "com.android.systemui")
            }
            if (id == 0) id = res.getIdentifier(name, "id", "miui.systemui.plugin")
            if (id == 0) continue
            val view = root.findViewById<View>(id)
            if (view is ViewGroup) return view
        }
        return null
    }
}
