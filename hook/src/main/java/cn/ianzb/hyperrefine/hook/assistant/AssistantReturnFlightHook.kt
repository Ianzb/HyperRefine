package cn.ianzb.hyperrefine.hook.assistant

import android.view.View
import android.view.Window
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.rule.HookSkippedException
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.util.WeakHashMap

/**
 * 监听负一屏窗口返回前台的信号。新版的桌面浮层保持挂载，用窗口焦点表示前后台切换。
 *
 * 目标进程：`com.miui.personalassistant`。
 */
class AssistantReturnFlightHook : BaseHook() {

    override val key: String = AssistantKeys.RETURN_FLIGHT

    override fun init() {
        val loader = target.classLoader
        // 此时 Application 可能尚未创建，优先使用加载回调已经提供的版本。
        val overlayLifecycle = target.applicationInfo?.let { info ->
            runCatching { Reflect.getObjectField(info, "longVersionCode") as? Long }.getOrNull()
        }?.let { it >= OVERLAY_LIFECYCLE_VERSION } == true
        if (overlayLifecycle && hookOverlayFocus(loader, usePause = true)) return
        val viewRootImpl = Reflect.findClassIfExists("android.view.ViewRootImpl", loader)
        val visibility = viewRootImpl?.let {
            Reflect.findMethodIfExists(it, "setWindowVisibility", Boolean::class.javaPrimitiveType!!)
        }
        if (visibility == null) {
            if (hookOverlayFocus(loader, usePause = false)) return
            throw HookSkippedException("Assistant overlay foreground callback unavailable")
        }
        HookHelper.hookBefore(visibility) { param ->
            val visible = param.args.firstOrNull() as? Boolean ?: return@hookBefore
            val self = param.thisObject ?: return@hookBefore
            val root = runCatching { Reflect.callMethod(self, "getView") as? View }.getOrNull()
            AssistantReturnFlight.onWindowVisibility(root, visible)
        }
    }

    private fun hookOverlayFocus(loader: ClassLoader?, usePause: Boolean): Boolean {
        val overlay = Reflect.findClassIfExists(
            "com.miui.personalassistant.core.overlay.AssistantOverlayWindow", loader,
        )?.takeIf { Window.Callback::class.java.isAssignableFrom(it) } ?: return false
        val focus = Reflect.findMethodIfExists(overlay, "onWindowFocusChanged", Boolean::class.javaPrimitiveType!!)
            ?: return false
        val window = generateSequence(overlay) { it.superclass }
            .flatMap { it.declaredFields.asSequence() }
            .singleOrNull { it.type == Window::class.java && !java.lang.reflect.Modifier.isStatic(it.modifiers) }
            ?.apply { isAccessible = true } ?: return false
        fun decor(owner: Any?): View? = (window.get(owner) as? Window)?.peekDecorView()
        if (usePause) {
            // 25.41.91 的前后台回调与窗口焦点可以任意先后到达。横滑有独立入口。
            val pause = Reflect.findMethodIfExists(overlay, "m")?.takeIf { it.returnType == Void.TYPE }
                ?: return false
            val resume = Reflect.findMethodIfExists(overlay, "n")?.takeIf { it.returnType == Void.TYPE }
                ?: return false
            val dragStart = Reflect.findMethodIfExists(overlay, "D", Boolean::class.javaPrimitiveType!!)
                ?.takeIf { it.returnType == Void.TYPE } ?: return false
            val ipcScroll = Reflect.findMethodIfExists(overlay, "O", Long::class.javaPrimitiveType!!)
                ?.takeIf { it.returnType == Void.TYPE } ?: return false
            val paused = WeakHashMap<Any, Boolean>()
            HookHelper.hookAfter(pause) { param ->
                val owner = param.thisObject ?: return@hookAfter
                paused[owner] = true
                decor(owner)?.let { AssistantReturnFlight.onWindowVisibility(it.rootView, false) }
            }
            HookHelper.hookAfter(resume) { param ->
                val owner = param.thisObject ?: return@hookAfter
                paused.remove(owner)
                val view = decor(owner) ?: return@hookAfter
                if (view.hasWindowFocus()) AssistantReturnFlight.onWindowVisibility(view.rootView, true, true)
            }
            for (drag in listOf(dragStart, ipcScroll)) {
                HookHelper.hookBefore(drag) { param ->
                    decor(param.thisObject)?.let { AssistantReturnFlight.onOverlayDragStarted(it.rootView) }
                }
            }
            HookHelper.hookAfter(focus) { param ->
                val owner = param.thisObject ?: return@hookAfter
                val view = decor(owner) ?: return@hookAfter
                when (param.args.firstOrNull()) {
                    true -> if (paused[owner] != true) {
                        AssistantReturnFlight.onWindowVisibility(view.rootView, true, true)
                    }
                    false -> AssistantReturnFlight.onOverlayFocusLost(view.rootView)
                }
            }
            HookHelper.log("$tag: overlay lifecycle and drag callbacks installed")
            return true
        }
        HookHelper.hookAfter(focus) { param ->
            val focused = param.args.firstOrNull() as? Boolean ?: return@hookAfter
            val view = decor(param.thisObject) ?: return@hookAfter
            AssistantReturnFlight.onWindowVisibility(view.rootView, focused)
        }
        HookHelper.log("$tag: overlay focus callback installed")
        return true
    }

    private companion object {
        const val OVERLAY_LIFECYCLE_VERSION = 2541910L
    }
}
