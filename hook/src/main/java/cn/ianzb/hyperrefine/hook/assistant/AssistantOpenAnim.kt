package cn.ianzb.hyperrefine.hook.assistant

import android.app.ActivityOptions
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * 负一屏「打开应用动画」核心。
 *
 * 点击负一屏组件时记录源视图；随后的启动调用（`Instrumentation.execStartActivity`、
 * `ContextImpl.startActivityAsUser`、`PendingIntent.sendAndReturnResult`）在主线程内
 * 按源视图（MAML 卡片取 `maml_view_location_on_screen` 整视图矩形）裁剪快照，并调用宿主自带的
 * `miuix.transition.ActivityOptionsHelper`（或回退框架同名工厂）构造系统圆角缩放动画
 * （`ActivityOptions` 102 → WindowManager Shell 202）。
 *
 * 快照与启动回调随 `ActivityOptions` 进入 system_server 的 `ActivityRecord`：打开时由 Shell 在
 * 动画开始 / 结束时隐藏 / 恢复源视图；关闭应用时系统复用同一份矩形与快照播放缩回动画。
 */
internal object AssistantOpenAnim {

    private const val TAG = "AssistantOpenAnim"

    /** 点击源有效期：覆盖广播中转、RouterActivity 等跨消息启动链。 */
    private const val ARM_WINDOW_MS = 2500L

    /** 动画回调丢失时恢复源视图透明度的安全超时。 */
    private const val RESTORE_TIMEOUT_MS = 1500L

    /** 单次快照像素上限（约 600 万像素 / 24 MB ARGB_8888），避免主线程大块分配。 */
    private const val MAX_SNAPSHOT_PIXELS = 6_000_000L

    private const val HELPER_CLASS = "miuix.transition.ActivityOptionsHelper"
    private const val FRAMEWORK_FACTORY = "makeScaleUpDown"

    internal class Armed(val view: WeakReference<View>, val by: String, val at: Long)

    private class TouchState(val view: WeakReference<View>, val downX: Float, val downY: Float, val slop: Int) {
        /** 本次手势曾超过点击阈值：直到抬手 / 取消前都不再视为点击。 */
        var cancelled: Boolean = false
    }

    class Source internal constructor(val view: View, val by: String, internal val token: Armed)

    @Volatile
    private var appLoader: ClassLoader? = null

    @Volatile
    private var helperResolved = false

    @Volatile
    private var helperMakeScaleUp: Method? = null

    private var frameworkResolved = false
    private var frameworkMakeScaleUpDown: Method? = null

    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }

    private val armed = AtomicReference<Armed?>(null)
    private val touchState = AtomicReference<TouchState?>(null)

    private val armLog = AtomicInteger(0)
    private val buildLog = AtomicInteger(0)
    private val failLog = AtomicInteger(0)

    fun attach(classLoader: ClassLoader) {
        appLoader = classLoader
        resolveHelper()
    }

    // ---------------- 点击源记录 ----------------

    /** 真实点击（`View.performClick`）时记录源视图。 */
    fun arm(view: View?, by: String) {
        if (view == null) return
        if (!onMainThread()) return
        if (!view.isAttachedToWindow || !view.isShown || view.width <= 0 || view.height <= 0) return
        val now = SystemClock.uptimeMillis()
        armed.set(Armed(WeakReference(view), by, now))
        touchState.set(null)
        if (armLog.getAndIncrement() < 24) {
            HookHelper.log("$TAG: armed by $by (${view.javaClass.simpleName} ${view.width}x${view.height})")
        }
    }

    /** 自定义触摸视图（MAML / 搜索栏）的按下、移动、抬起跟踪：滑动取消，静止抬手生效。 */
    fun onTouch(view: View?, event: MotionEvent?, by: String) {
        if (view == null || event == null) return
        if (!onMainThread()) return
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                arm(view, "$by.down")
                val slop = runCatching { ViewConfiguration.get(view.context).scaledTouchSlop }.getOrDefault(24)
                touchState.set(TouchState(WeakReference(view), event.x, event.y, slop))
            }

            MotionEvent.ACTION_MOVE -> {
                val state = touchState.get() ?: return
                if (state.view.get() !== view) return
                if (!state.cancelled &&
                    !AssistantAnimPolicy.isWithinTouchSlop(event.x - state.downX, event.y - state.downY, state.slop)
                ) {
                    state.cancelled = true
                    cancel(view)
                }
            }

            MotionEvent.ACTION_UP -> {
                val state = touchState.getAndSet(null)
                val stillClick = state != null &&
                    state.view.get() === view &&
                    !state.cancelled &&
                    AssistantAnimPolicy.isWithinTouchSlop(event.x - state.downX, event.y - state.downY, state.slop)
                if (stillClick) {
                    arm(view, "$by.up")
                } else {
                    cancel(view)
                }
            }

            MotionEvent.ACTION_CANCEL -> {
                touchState.set(null)
                cancel(view)
            }
        }
    }

    fun cancel(view: View?) {
        if (view == null) return
        val current = armed.get() ?: return
        if (current.view.get() === view) armed.compareAndSet(current, null)
    }

    /** 查看当前有效的点击源（不消费）。非主线程或已失效时返回 null。 */
    fun peekArmed(): Source? {
        if (!onMainThread()) return null
        val current = armed.get() ?: return null
        val age = SystemClock.uptimeMillis() - current.at
        if (!AssistantAnimPolicy.isArmedFresh(age, ARM_WINDOW_MS)) {
            armed.compareAndSet(current, null)
            return null
        }
        val view = current.view.get()
        // 中转 Activity（如 RouterActivity）启动时负一屏悬浮窗可能暂时不可见，只要视图仍挂载且尺寸有效即可。
        if (view == null || !view.isAttachedToWindow || view.width <= 0 || view.height <= 0) {
            logFail("armed source dropped: attached=${view?.isAttachedToWindow} size=${view?.width}x${view?.height}")
            armed.compareAndSet(current, null)
            return null
        }
        return Source(view, current.by, current)
    }

    /** 单次消费点击源；并发 / 重复启动时只有一个调用方能够成功。 */
    fun consume(source: Source): Boolean = armed.compareAndSet(source.token, null)

    // ---------------- 动画 Options 构建 ----------------

    /**
     * 按点击源与目标 Intent 构造动画 options bundle（主线程）。
     * 失败时返回 null，调用方保持原始启动。
     */
    fun buildOptions(source: Source, intent: Intent?): Bundle? {
        if (!onMainThread()) return null
        val view = source.view
        if (!view.isAttachedToWindow || view.width <= 0 || view.height <= 0) return null
        val geometry = resolveGeometry(view, intent) ?: return null
        val cropView = if (geometry.crop == AssistantAnimPolicy.Crop.ROOT_REGION) view.rootView else view
        if (cropView == null || cropView.width <= 0 || cropView.height <= 0) return null
        val bitmap = capture(cropView, geometry) ?: return null
        try {
            val outlineRadius = if (geometry.crop == AssistantAnimPolicy.Crop.ROOT_REGION) {
                -1f
            } else {
                outlineRadiusOf(view)
            }
            val density = view.resources.displayMetrics.density
            val radius = AssistantAnimPolicy.cornerRadius(
                geometry.width,
                geometry.height,
                outlineRadius,
                density,
            )
            val hider = SourceHider(view)
            val hide = Runnable { hider.hide() }
            val show = Runnable { hider.show() }

            val helperOptions = invokeHelper(view, bitmap, geometry, radius, hide, show)
            val path: String
            val options: ActivityOptions?
            if (helperOptions != null) {
                path = "helper"
                options = helperOptions
            } else {
                val direct = invokeFrameworkScaleUpDown(view, bitmap, geometry, radius, hide, show)
                if (direct != null) {
                    path = "makeScaleUpDown"
                    options = direct
                } else {
                    path = "legacy"
                    options = legacyScaleUp(view, geometry)
                }
            }
            options ?: run {
                logFail("no usable options (helper/direct/legacy all unavailable)")
                return null
            }
            val bundle = runCatching { options.toBundle() }.getOrElse {
                logFail("toBundle failed: ${it.javaClass.simpleName}")
                return null
            }
            val hasThumb = bundle.containsKey(KEY_ANIM_THUMBNAIL)
            if (buildLog.getAndIncrement() < 24) {
                HookHelper.log(
                    "$TAG: options path=$path by=${source.by} crop=${geometry.crop} " +
                        "rect=(${geometry.screenLeft},${geometry.screenTop},${geometry.screenRight},${geometry.screenBottom}) " +
                        "size=${bitmap.width}x${bitmap.height} radius=$radius thumb=$hasThumb"
                )
            }
            return bundle
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private fun resolveGeometry(view: View, intent: Intent?): AssistantAnimPolicy.Geometry? {
        val viewLocation = IntArray(2)
        view.getLocationOnScreen(viewLocation)
        val viewLeft = viewLocation[0]
        val viewTop = viewLocation[1]
        val root = view.rootView
        var rootLeft = 0
        var rootTop = 0
        var rootRight = 0
        var rootBottom = 0
        if (root != null && root !== view) {
            val rootLocation = IntArray(2)
            root.getLocationOnScreen(rootLocation)
            rootLeft = rootLocation[0]
            rootTop = rootLocation[1]
            rootRight = rootLeft + root.width
            rootBottom = rootTop + root.height
        }
        val metrics = view.resources.displayMetrics
        val maml = if (intent != null) {
            runCatching { intent.getParcelableExtra(AssistantAnimPolicy.MAML_RECT_EXTRA, Rect::class.java) }.getOrNull()
        } else {
            null
        }
        return AssistantAnimPolicy.resolveGeometry(
            viewLeft = viewLeft,
            viewTop = viewTop,
            viewRight = viewLeft + view.width,
            viewBottom = viewTop + view.height,
            rootLeft = rootLeft,
            rootTop = rootTop,
            rootRight = rootRight,
            rootBottom = rootBottom,
            screenWidth = metrics.widthPixels,
            screenHeight = metrics.heightPixels,
            mamlLeft = maml?.left ?: 0,
            mamlTop = maml?.top ?: 0,
            mamlRight = maml?.right ?: 0,
            mamlBottom = maml?.bottom ?: 0,
            hasMamlRect = maml != null,
        )
    }

    private fun capture(view: View, geometry: AssistantAnimPolicy.Geometry): Bitmap? {
        val width = geometry.width
        val height = geometry.height
        if (width <= 0 || height <= 0) return null
        if (width.toLong() * height > MAX_SNAPSHOT_PIXELS) {
            logFail("snapshot too large: ${width}x$height")
            return null
        }
        var bitmap: Bitmap? = null
        return try {
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.setDensity(view.resources.displayMetrics.densityDpi)
            val canvas = Canvas(bitmap)
            canvas.translate(-geometry.cropLeft.toFloat(), -geometry.cropTop.toFloat())
            view.draw(canvas)
            canvas.setBitmap(null)
            bitmap
        } catch (t: Throwable) {
            try {
                bitmap?.recycle()
            } catch (_: Throwable) {
            }
            logFail("capture failed: ${t.javaClass.simpleName}")
            null
        }
    }

    private fun outlineRadiusOf(view: View): Float {
        val outline = Outline()
        val ok = runCatching {
            val provider = view.outlineProvider ?: return@runCatching false
            provider.getOutline(view, outline)
            outline.radius > 0f && outline.radius.isFinite()
        }.getOrDefault(false)
        return if (ok) outline.radius else -1f
    }

    private fun resolveHelper() {
        if (helperResolved) return
        val loader = appLoader ?: return
        val clazz = runCatching { Class.forName(HELPER_CLASS, false, loader) }.getOrNull()
        if (clazz != null) {
            helperMakeScaleUp = clazz.declaredMethods.firstOrNull { method ->
                method.name == "makeScaleUpAnim" &&
                    method.parameterTypes.size == 13 &&
                    method.parameterTypes[0] == View::class.java &&
                    method.parameterTypes[1] == Bitmap::class.java &&
                    method.parameterTypes[7] == Handler::class.java &&
                    method.parameterTypes[12] == Int::class.javaPrimitiveType
            }?.also { method ->
                try {
                    method.isAccessible = true
                } catch (_: Throwable) {
                }
            }
            helperResolved = helperMakeScaleUp != null || clazz.declaredMethods.none { it.name == "makeScaleUpAnim" }
            if (helperMakeScaleUp != null) {
                HookHelper.log("$TAG: helper resolved ($HELPER_CLASS)")
            } else {
                HookHelper.log("$TAG: helper present but makeScaleUpAnim(13) not found")
            }
        }
    }

    private fun invokeHelper(
        view: View,
        bitmap: Bitmap,
        geometry: AssistantAnimPolicy.Geometry,
        radius: Int,
        hide: Runnable,
        show: Runnable,
    ): ActivityOptions? {
        resolveHelper()
        val method = helperMakeScaleUp ?: return null
        return runCatching {
            method.invoke(
                null,
                view,
                bitmap,
                geometry.screenLeft,
                geometry.screenTop,
                radius,
                0,
                1f,
                mainHandler,
                hide,
                show,
                null,
                null,
                AssistantAnimPolicy.ANIM_TYPE_ROUNDED,
            ) as? ActivityOptions
        }.onFailure { logFailure("helper.makeScaleUpAnim", it) }.getOrNull()
    }

    /** 框架同名工厂兜底：宿主 helper 被隐藏 API 拦截或缺失时直接调用框架实现。 */
    private fun invokeFrameworkScaleUpDown(
        view: View,
        bitmap: Bitmap,
        geometry: AssistantAnimPolicy.Geometry,
        radius: Int,
        hide: Runnable,
        show: Runnable,
    ): ActivityOptions? {
        if (!frameworkResolved) {
            frameworkResolved = true
            frameworkMakeScaleUpDown = runCatching {
                ActivityOptions::class.java.declaredMethods.firstOrNull { method ->
                    method.name == FRAMEWORK_FACTORY &&
                        method.parameterTypes.size == 13 &&
                        method.parameterTypes[0] == View::class.java &&
                        method.parameterTypes[1] == Bitmap::class.java &&
                        method.parameterTypes[12] == Int::class.javaPrimitiveType
                }?.also { it.isAccessible = true }
            }.onFailure {
                logFail("framework $FRAMEWORK_FACTORY lookup failed: ${it.javaClass.simpleName}")
            }.getOrNull()
            if (frameworkMakeScaleUpDown == null) {
                HookHelper.log("$TAG: framework $FRAMEWORK_FACTORY unavailable, fallback to legacy scale-up")
            }
        }
        val method = frameworkMakeScaleUpDown ?: return null
        return runCatching {
            method.invoke(
                null,
                view,
                bitmap,
                geometry.screenLeft,
                geometry.screenTop,
                radius,
                0,
                1f,
                mainHandler,
                hide,
                show,
                null,
                null,
                AssistantAnimPolicy.ANIM_TYPE_ROUNDED,
            ) as? ActivityOptions
        }.onFailure { logFailure("framework $FRAMEWORK_FACTORY", it) }.getOrNull()
    }

    /** 框架公开 API 的最小缩放动画（最终兜底，无圆角 / 回调）。 */
    private fun legacyScaleUp(
        view: View,
        geometry: AssistantAnimPolicy.Geometry,
    ): ActivityOptions? = runCatching {
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        ActivityOptions.makeScaleUpAnimation(
            view,
            geometry.screenLeft - location[0],
            geometry.screenTop - location[1],
            geometry.screenRight - geometry.screenLeft,
            geometry.screenBottom - geometry.screenTop,
        )
    }.onFailure { logFail("legacy makeScaleUpAnimation failed: ${it.javaClass.simpleName}") }.getOrNull()

    private fun onMainThread(): Boolean = Looper.myLooper() == Looper.getMainLooper()

    private fun logFail(message: String) {
        if (failLog.getAndIncrement() < 16) HookHelper.log("$TAG: $message")
    }

    private fun logFailure(stage: String, error: Throwable) {
        val cause = (error as? java.lang.reflect.InvocationTargetException)?.targetException ?: error
        logFail("$stage failed: ${cause.javaClass.simpleName}: ${cause.message?.take(120)}")
    }

    /**
     * Shell 动画开始时隐藏源视图、结束时恢复。回调可能随打开 / 关闭动画重复触发，
     * 因此始终恢复到建立时的原始透明度，并用代次抵消过期的安全恢复定时。
     */
    private class SourceHider(view: View) {
        private val ref = WeakReference(view)
        private val originalAlpha = view.alpha
        private var hidden = false
        private var generation = 0

        fun hide() {
            runOnMain {
                val v = ref.get() ?: return@runOnMain
                if (!v.isAttachedToWindow) return@runOnMain
                if (!hidden) {
                    hidden = true
                    if (v.alpha != 0f) v.alpha = 0f
                }
                val token = ++generation
                mainHandler.postDelayed({
                    if (generation == token) restore()
                }, RESTORE_TIMEOUT_MS)
            }
        }

        fun show() {
            runOnMain {
                generation++
                restore()
            }
        }

        private fun restore() {
            if (!hidden) return
            hidden = false
            val v = ref.get() ?: return
            if (v.alpha != originalAlpha) v.alpha = originalAlpha
        }

        private fun runOnMain(block: () -> Unit) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                block()
            } else {
                mainHandler.post { block() }
            }
        }
    }

    const val KEY_ANIM_THUMBNAIL = "android:activity.animThumbnail"
    const val REMOTE_TRANSITION = "android:activity.remoteTransition"
}
