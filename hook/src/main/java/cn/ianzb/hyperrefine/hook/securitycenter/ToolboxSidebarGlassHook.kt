package cn.ianzb.hyperrefine.hook.securitycenter

import cn.ianzb.hyperrefine.hook.glass.HyperLightGlass

import android.content.Context
import android.view.ViewGroup
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.device.DeviceContext
import cn.ianzb.hyperrefine.hook.device.DeviceType
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Modifier

class ToolboxSidebarGlassHook : BaseHook() {
    override val key: String = KEY

    override fun init() {
        val loader = target.classLoader ?: return
        val gamePanel = loader.loadClass("com.miui.gamebooster.windowmanager.newbox.z1")
        val videoPanel = loader.loadClass("com.miui.gamebooster.windowmanager.newbox.TurboLayout")
            .getMethod("getVideoBoxViewAdapter").returnType
        val videoBackground = videoPanel.getDeclaredField("b").apply { isAccessible = true }
        val gameRefresh = gamePanel.getDeclaredMethod("o")
        val videoRefresh = videoPanel.getDeclaredMethod("t")
        val toolboxBlur = loader.loadClass("com.miui.common.utils.n")
            .getDeclaredMethod("l", ViewGroup::class.java, Int::class.javaPrimitiveType, Context::class.java)
        val sidebar = loader.loadClass("com.miui.dock.allapps.f0")
        val applySidebarMaterial = sidebar.getMethod("c", ViewGroup::class.java, Context::class.java)
        val sidebarRenderer = sidebar.getField("a").get(null) ?: return
        // Match the physical device and the adapter in the loaded APK. Phone and
        // tablet packages can share a version number while using different classes.
        val deviceType = DeviceContext.detected.type
        val isTablet = deviceType == DeviceType.PAD
        val capabilityClass = when {
            isTablet && videoPanel.name == "gb.p" -> "rq.g"
            !isTablet && videoPanel.name == "fb.p" -> "qq.g"
            !isTablet && videoPanel.name == "gb.p" -> "vq.g"
            else -> error("Unsupported toolbox layout: device=$deviceType, videoAdapter=${videoPanel.name}")
        }
        val capabilities = loader.loadClass(capabilityClass)
        val supportsGlass = capabilities.getMethod("u", Context::class.java)
        val supportsBlur = capabilities.getMethod("s", Context::class.java)
        check(listOf(supportsGlass, supportsBlur).all {
            Modifier.isStatic(it.modifiers) && it.returnType == Boolean::class.javaPrimitiveType
        })
        check(ViewGroup::class.java.isAssignableFrom(gamePanel))
        check(ViewGroup::class.java.isAssignableFrom(videoBackground.type))
        check(listOf(gameRefresh, videoRefresh, toolboxBlur, applySidebarMaterial).all {
            it.returnType == Void.TYPE
        } && Modifier.isStatic(toolboxBlur.modifiers))

        // The stock refresh methods also set panel-specific rounding after applying the blur.
        val refreshingPanel = ThreadLocal<ViewGroup>()
        HookHelper.intercept(toolboxBlur) { chain ->
            val panel = refreshingPanel.get() ?: return@intercept chain.proceed()
            if (chain.args[0] !== panel) return@intercept chain.proceed()
            val context = chain.args[2] as? Context ?: return@intercept chain.proceed()

            val applied = runCatching {
                val glass = supportsGlass.invoke(null, context) == true
                if (glass || supportsBlur.invoke(null, context) == true) {
                    // This feature explicitly uses the normal sidebar material in each toolbox.
                    if (glass) HyperLightGlass.manage(panel, HyperLightGlass.Scene.SIDEBAR)
                    else HyperLightGlass.release(panel)
                    applySidebarMaterial.invoke(sidebarRenderer, panel, context)
                    true
                } else {
                    false
                }
            }.onFailure { HookHelper.log("$tag: applying sidebar material failed", it) }.getOrDefault(false)
            if (applied) null else chain.proceed()
        }

        val panels = mutableMapOf<java.lang.reflect.Method, (Any) -> ViewGroup?>(
            gameRefresh to { it as? ViewGroup },
            videoRefresh to { videoBackground.get(it) as? ViewGroup },
        )
        run {
            runCatching {
                val callPanel = loader.loadClass("r8.i")
                val refresh = callPanel.getDeclaredMethod("E")
                val background = callPanel.getDeclaredField("d").apply { isAccessible = true }
                check(refresh.returnType == Void.TYPE && ViewGroup::class.java.isAssignableFrom(background.type))
                panels[refresh] = { background.get(it) as? ViewGroup }
            }.onFailure { HookHelper.log("$tag: conversation toolbox unavailable", it) }
        }
        panels.forEach { (refresh, resolvePanel) ->
            HookHelper.deoptimize(refresh)
            HookHelper.intercept(refresh) { chain ->
                val receiver = chain.thisObject ?: return@intercept chain.proceed()
                val panel = resolvePanel(receiver) ?: return@intercept chain.proceed()
                if (!HookPrefs.getBoolean(key, false)) {
                    HyperLightGlass.release(panel)
                    return@intercept chain.proceed()
                }

                val previous = refreshingPanel.get()
                refreshingPanel.set(panel)
                try {
                    chain.proceed()
                } finally {
                    if (previous == null) refreshingPanel.remove() else refreshingPanel.set(previous)
                }
            }
        }
    }

    companion object {
        const val KEY = "security_center_toolbox_sidebar_glass"
    }
}
