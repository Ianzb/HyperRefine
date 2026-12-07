package cn.ianzb.hyperrefine.hook.assistant

import android.app.ActivityOptions
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Bundle
import android.os.Build
import android.os.SystemClock
import android.view.View
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * 负一屏「打开应用动画」支持：记录点击源、解析 `miuix.transition.ActivityOptionsHelper`
 * 的动画工厂，并为 `startActivity` 构造带过渡动画的 `ActivityOptions`。
 *
 * 思路参考 HyperAssistant（未开源，独立实现）：点按负一屏上的微件 / 应用图标时记下源视图，
 * 随后的 `startActivity`（2.5 秒内）先尝试用系统自带的 `ActivityOptionsHelper` 工厂构造
 * HyperViewScale 打开动画，不可用时回退圆角缩放。调用方将动画参数交给原有启动调用。
 */
internal object AssistantOpenAnim {

    /** 记源后 2.5s 内的首次 startActivity 视为由这次点击触发。 */
    private const val ARM_WINDOW_MS = 2500L

    @Volatile
    private var appLoader: ClassLoader? = null

    @Volatile
    private var resolved = false

    @Volatile
    private var makeHyperScale: Method? = null

    @Volatile
    private var makeRounded: Method? = null

    @Volatile
    private var makeScaleUp: Method? = null

    @Volatile
    private var makeCapture: Method? = null

    private class ClickSource(val view: WeakReference<View>, val at: Long)
    private val clickSource = AtomicReference<ClickSource?>()

    private val armLog = AtomicInteger(0)
    private val failLog = AtomicInteger(0)

    fun attach(classLoader: ClassLoader) {
        appLoader = classLoader
        resolve()
    }

    /** 动画工厂是否已解析出来（`ActivityOptionsHelper` 存在即视为就绪）。 */
    fun ready(): Boolean = resolved

    /** 解析 `miuix.transition.ActivityOptionsHelper`；类尚未加载时下次再试。 */
    private fun resolve() {
        if (resolved) return
        val loader = appLoader ?: return
        val clazz = Reflect.findClassIfExists(HELPER, loader) ?: return
        for (method in clazz.declaredMethods) {
            val params = method.parameterTypes
            runCatching {
                when {
                    method.name == "makeHyperViewScaleAnimation" && params.size == 1 ->
                        makeHyperScale = method.also { it.isAccessible = true }

                    method.name == "makeScaleUpAnimationFromRoundedView" &&
                        params.size == 4 && params[1] == Rect::class.java ->
                        makeRounded = method.also { it.isAccessible = true }

                    method.name == "makeScaleUpAnim" &&
                        params.size == 5 && params[1] == Rect::class.java ->
                        makeScaleUp = method.also { it.isAccessible = true }

                    method.name == "captureSnapshot" &&
                        params.size == 1 && params[0] == View::class.java ->
                        makeCapture = method.also { it.isAccessible = true }
                }
            }
        }
        resolved = true
        HookHelper.log(
            "AssistantOpenAnim: helper resolved hyper=${makeHyperScale != null} " +
                "rounded=${makeRounded != null} scaleUp=${makeScaleUp != null} capture=${makeCapture != null}"
        )
    }

    /**
     * 抓取视图快照（主线程）：优先小米 `captureSnapshot(View)`，失败退回 `View.draw`。
     * 供「返回缩回动画」等需要部件快照的场景使用。
     */
    fun captureSnapshot(view: View): Bitmap? {
        resolve()
        val method = makeCapture
        if (method != null) {
            runCatching { method.invoke(null, view) as? Bitmap }.getOrNull()?.let { return it }
        }
        return runCatching {
            val width = view.width
            val height = view.height
            if (width <= 0 || height <= 0) return@runCatching null
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            bitmap
        }.getOrNull()
    }

    fun arm(view: View?, by: String) {
        if (view?.isAttachedToWindow != true || !view.isShown) return
        clickSource.set(ClickSource(WeakReference(view), SystemClock.uptimeMillis()))
        if (armLog.getAndIncrement() < 20) {
            HookHelper.log("AssistantOpenAnim: armed by $by (${view.javaClass.simpleName} ${view.width}x${view.height})")
        }
    }

    fun consumeArmed(): View? {
        val source = clickSource.getAndSet(null) ?: return null
        if (SystemClock.uptimeMillis() - source.at >= ARM_WINDOW_MS) return null
        return source.view.get()?.takeIf { it.isAttachedToWindow && it.isShown }
    }

    fun cancelArmed(view: View) {
        val source = clickSource.get() ?: return
        if (source.view.get() === view) clickSource.compareAndSet(source, null)
    }

    /** 构造动画 options bundle；工厂不可用时返回 null（调用方放行原始启动）。 */
    fun rawOptionsBundle(view: View, intent: Intent): Bundle? {
        resolve()
        val taskLaunch = (intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0
        if (Build.VERSION.SDK_INT >= 37 && taskLaunch) {
            // 整任务动画由 Shell 控制。传原生 SCALE_UP 及来源坐标，让系统决定是否使用。
            return taskLaunchOptions(view, intent)
        }
        invokeOptions(makeHyperScale, view)?.toBundle()?.let { options ->
            if (Build.VERSION.SDK_INT < 37) return options
            val manager = AssistantHvsSupport.implInstance(appLoader)
            val prepared = runCatching {
                manager?.let {
                    Reflect.callMethod(it, "startActivity", null, view.context, options, intent) as? Bundle
                }
            }.getOrNull()
            if (prepared?.containsKey(REMOTE_TRANSITION) == true) return prepared
        }
        val width = view.width
        val height = view.height
        if (width <= 0 || height <= 0) return null
        // 两个工厂会从视图快照内裁切，因此这里传视图局部坐标。
        val rect = Rect(0, 0, width, height)
        val radius = minOf(width, height) / 5
        invokeOptions(makeRounded, view, rect, radius, 0)?.let { return it.toBundle() }
        invokeOptions(makeScaleUp, view, rect, radius, 0, 102)?.let { return it.toBundle() }
        logFail("no factory produced a usable ActivityOptions")
        return null
    }

    private fun taskLaunchOptions(view: View, intent: Intent): Bundle? {
        val width = view.width
        val height = view.height
        if (width <= 0 || height <= 0) return null
        val options = frameworkScaleUpBundle(view) ?: return null
        if (intent.sourceBounds == null) {
            val location = IntArray(2)
            view.getLocationOnScreen(location)
            intent.sourceBounds = Rect(location[0], location[1], location[0] + width, location[1] + height)
        }
        return options
    }

    /** 框架自带的最小缩放动画（最终兜底；与本模块效果无关，只保证有过渡）。 */
    fun frameworkScaleUpBundle(view: View): Bundle? = runCatching {
        var width = view.width
        var height = view.height
        if (width <= 0 || height <= 0) {
            width = 200
            height = 200
        }
        ActivityOptions.makeScaleUpAnimation(view, 0, 0, width, height).toBundle()
    }.getOrElse {
        logFail("framework scaleUp failed: ${it.javaClass.simpleName}")
        null
    }

    private fun invokeOptions(method: Method?, vararg args: Any?): ActivityOptions? {
        method ?: return null
        return runCatching {
            val result = method.invoke(null, *args)
            if (result is ActivityOptions) {
                if (method === makeHyperScale) {
                    HookHelper.log("AssistantOpenAnim: makeHyperViewScaleAnimation ok")
                }
                result
            } else {
                null
            }
        }.getOrElse {
            logFail("${method.name} failed: ${it.javaClass.simpleName}")
            null
        }
    }

    private fun logFail(message: String) {
        if (failLog.getAndIncrement() < 10) HookHelper.log("AssistantOpenAnim: $message")
    }

    private const val HELPER = "miuix.transition.ActivityOptionsHelper"
    const val REMOTE_TRANSITION = "android:activity.remoteTransition"
}
