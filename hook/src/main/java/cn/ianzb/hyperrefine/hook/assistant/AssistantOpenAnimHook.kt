package cn.ianzb.hyperrefine.hook.assistant

import android.content.Intent
import android.os.Bundle
import android.os.UserHandle
import android.view.MotionEvent
import android.view.View
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * 负一屏「打开应用动画」：点按微件 / 应用图标打开应用时，从图标位置缩放展开。
 *
 * 安装三类钩子（思路参考 HyperAssistant，独立实现）：
 * 1. 记源：`View.performClick` 之前、`View.dispatchTouchEvent`（只认 MAML / 负一屏视图类）、
 *    微件网格 `AppGrid$2.onClick`、MAML 触控视图的 `dispatchTouchEvent`；
 * 2. 只在接收 Bundle 的最终框架重载补充动画参数，沿用原启动路径。
 *
 * 目标进程：`com.miui.personalassistant`。
 */
class AssistantOpenAnimHook(reportOpeningAnimation: Boolean) : BaseHook() {

    override val key: String = AssistantKeys.OPEN_ANIM
    override val keys: List<String> = if (reportOpeningAnimation) listOf(key) else emptyList()

    private val launchInstalled = AtomicBoolean(false)
    private val performClickInstalled = AtomicBoolean(false)
    private val dispatchInstalled = AtomicBoolean(false)
    private val appGridInstalled = AtomicBoolean(false)
    private val mamlHooked = ConcurrentHashMap.newKeySet<String>()
    private val logCount = AtomicInteger(0)

    override fun init() {
        val loader = target.classLoader ?: return
        AssistantHvsSupport.installWithRetry(tag) { install(loader) }
    }

    private fun install(loader: ClassLoader): Boolean {
        AssistantOpenAnim.attach(loader)
        if (!AssistantOpenAnim.ready()) return false
        installLaunchHook(loader)
        installArmHooks(loader)
        installOptionalArmHooks(loader)
        return launchInstalled.get() && performClickInstalled.get()
    }

    private fun installLaunchHook(loader: ClassLoader) {
        if (launchInstalled.get()) return
        val contextImpl = Reflect.findClassIfExists("android.app.ContextImpl", loader) ?: return
        val methods = listOfNotNull(
            Reflect.findMethodIfExists(contextImpl, "startActivity", Intent::class.java, Bundle::class.java),
            Reflect.findMethodIfExists(
                contextImpl, "startActivityAsUser", Intent::class.java, Bundle::class.java, UserHandle::class.java,
            ),
        )
        if (methods.isEmpty()) return
        for (method in methods) {
            HookHelper.intercept(method) { chain ->
                val intent = chain.args.firstOrNull() as? Intent ?: return@intercept chain.proceed()
                val original = chain.args.getOrNull(1) as? Bundle
                val source = consumeLaunchSource() ?: return@intercept chain.proceed()
                if (!HookPrefs.getBoolean(key, false) || original?.containsKey(AssistantOpenAnim.REMOTE_TRANSITION) == true) {
                    return@intercept chain.proceed()
                }
                val transitionIntent = Intent(intent)
                val animation = AssistantOpenAnim.rawOptionsBundle(source, transitionIntent)
                    ?: AssistantOpenAnim.frameworkScaleUpBundle(source) ?: return@intercept chain.proceed()
                val args = chain.args.toTypedArray()
                args[0] = transitionIntent
                args[1] = Bundle().apply {
                    if (original != null) putAll(original)
                    putAll(animation)
                }
                if (logCount.getAndIncrement() < 20) {
                    val native = animation.containsKey(AssistantOpenAnim.REMOTE_TRANSITION)
                    HookHelper.log("$tag: ${method.name} transition (remote=$native)")
                }
                try {
                    chain.proceed(args)
                } catch (error: SecurityException) {
                    HookHelper.log("$tag: launch animation rejected, using original options", error)
                    chain.proceed()
                }
            }
        }
        launchInstalled.set(true)
        HookHelper.log("$tag: activity launch hooks installed (${methods.size})")
    }

    /** 记源钩子：performClick（全部视图）与 dispatchTouchEvent（只认 MAML / 负一屏视图类）。 */
    private fun installArmHooks(loader: ClassLoader) {
        val viewClass = Reflect.findClassIfExists("android.view.View", loader) ?: return
        if (!performClickInstalled.get()) {
            var count = 0
            viewClass.declaredMethods.filter { it.name == "performClick" }.forEach { method ->
                runCatching {
                    HookHelper.hookBefore(method) { param ->
                        AssistantOpenAnim.arm(param.thisObject as? View, "performClick")
                    }
                    count++
                }
            }
            if (count > 0) performClickInstalled.set(true)
        }
        if (!dispatchInstalled.get()) {
            var count = 0
            viewClass.declaredMethods.filter { it.name == "dispatchTouchEvent" }.forEach { method ->
                runCatching {
                    HookHelper.hookBefore(method) { param ->
                        val view = param.thisObject as? View ?: return@hookBefore
                        val action = (param.args.getOrNull(0) as? MotionEvent)?.actionMasked ?: return@hookBefore
                        val name = view.javaClass.name
                        if (name.startsWith("com.miui.maml.") ||
                            name.startsWith("com.miui.personalassistant.core.view.") ||
                            name.endsWith("LayerView") || name.endsWith("InnerView")
                        ) {
                            when (action) {
                                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP -> AssistantOpenAnim.arm(view, "touch")
                                MotionEvent.ACTION_CANCEL -> AssistantOpenAnim.cancelArmed(view)
                            }
                        }
                    }
                    count++
                }
            }
            if (count > 0) dispatchInstalled.set(true)
        }
    }

    /** 可选记源钩子：微件网格点击与 MAML 触控视图（类可能稍后才加载，按需补挂）。 */
    private fun installOptionalArmHooks(loader: ClassLoader) {
        if (!appGridInstalled.get()) {
            val appGrid = Reflect.findClassIfExists(APP_GRID, loader)
            if (appGrid != null) {
                var count = 0
                appGrid.declaredMethods.filter { it.name == "onClick" && it.parameterCount >= 1 }.forEach { method ->
                    runCatching {
                        HookHelper.hookBefore(method) { param ->
                            AssistantOpenAnim.arm(param.args.getOrNull(0) as? View, "AppGrid.onClick")
                        }
                        count++
                    }
                }
                if (count > 0) {
                    appGridInstalled.set(true)
                    HookHelper.log("$tag: AppGrid onClick hooks installed (${count})")
                }
            }
        }
        for (className in MAML_TOUCH_VIEWS) {
            if (mamlHooked.contains(className)) continue
            val clazz = Reflect.findClassIfExists(className, loader) ?: continue
            var count = 0
            clazz.declaredMethods.filter { it.name == "dispatchTouchEvent" }.forEach { method ->
                runCatching {
                    HookHelper.hookBefore(method) { param ->
                        val view = param.thisObject as? View ?: return@hookBefore
                        val action = (param.args.getOrNull(0) as? MotionEvent)?.actionMasked ?: return@hookBefore
                        when (action) {
                            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP -> AssistantOpenAnim.arm(view, "maml.touch")
                            MotionEvent.ACTION_CANCEL -> AssistantOpenAnim.cancelArmed(view)
                        }
                    }
                    count++
                }
            }
            if (count > 0) mamlHooked.add(className)
        }
    }

    private fun consumeLaunchSource(): View? {
        val source = AssistantOpenAnim.consumeArmed() ?: return null
        if (HookPrefs.getBoolean(AssistantKeys.RETURN_FLIGHT, false)) {
            AssistantReturnFlight.arm(source)
        }
        return source
    }

    private companion object {
        const val APP_GRID = "com.miui.miuiwidget.servicedelivery.appitem.AppGrid\$2"

        val MAML_TOUCH_VIEWS = listOf(
            "com.miui.maml.elements.LayerScreenElement\$LayerView",
            "com.miui.maml.component.MamlView\$InnerView",
            "com.miui.personalassistant.core.view.MaMlHostView",
        )
    }
}
