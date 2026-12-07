package cn.ianzb.hyperrefine.hook.assistant

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 负一屏「返回缩回动画」（返场）：从负一屏打开应用后关闭回到负一屏时，
 * 用部件快照播放「从全屏缩回部件位置」的收回动画，**接近末尾（最后约 25%）透明度从 0 到 100（渐隐）**。
 *
 * 思路参考 HyperAssistant（未开源，独立实现）：素材在点击部件、即将打开应用时抓取
 * （部件位置矩形 + 快照位图）；负一屏窗口重新可见时，快照缩回部件矩形并在末段渐隐。
 * 素材只在「先点击、后隐藏」的顺序下有效，且单次点击只用一次，避免误播。
 */
internal object AssistantReturnFlight {
    private const val TAG = "AssistantReturnFlight"

    /** 隐藏时长阈值：太短（切个应用马上回来）不播。 */
    private const val MIN_HIDDEN_MS = 2500L
    private const val MIN_OVERLAY_HIDDEN_MS = 1200L

    /** 素材有效期：点击后太久才回到负一屏就不播了。 */
    private const val MATERIAL_TTL_MS = 10 * 60 * 1000L

    /** 渐隐起点：动画进度最后 25% 用于透明度过渡。 */
    private const val FADE_START = 0.75f

    private class Material(
        val anchor: WeakReference<View>,
        val bitmap: Bitmap,
        val capturedAt: Long,
    )

    @Volatile
    private var material: Material? = null

    @Volatile
    private var hiddenAt = 0L

    private var activeRoot: ViewGroup? = null
    private var activeAnchor: WeakReference<View>? = null
    private var cancelPlayback: (() -> Unit)? = null

    private val logCount = AtomicInteger(0)

    /** 点击部件、即将打开应用时抓取素材（主线程）。 */
    fun arm(view: View) {
        runCatching {
            cancelPlayback?.invoke()
            material = null
            hiddenAt = 0L
            if (!view.isAttachedToWindow || view.width <= 0 || view.height <= 0) {
                log("arm skipped: view not ready")
                return
            }
            val bitmap = AssistantOpenAnim.captureSnapshot(view) ?: run {
                log("arm skipped: snapshot unavailable")
                return
            }
            material = Material(
                WeakReference(view),
                bitmap,
                SystemClock.uptimeMillis(),
            )
            log("captured source bitmap=${bitmap.width}x${bitmap.height}")
        }.onFailure { HookHelper.log("$TAG: arm failed", it) }
    }

    fun onNativeReverse(source: View) {
        if (material?.anchor?.get() === source) {
            material = null
            hiddenAt = 0L
        }
        if (activeAnchor?.get() === source) cancelPlayback?.invoke()
    }

    fun onOverlayFocusLost(root: View) {
        if (activeRoot === root) cancelPlayback?.invoke()
    }

    fun onOverlayDragStarted(root: View) {
        onOverlayFocusLost(root)
        if (material?.anchor?.get()?.rootView === root) {
            material = null
            hiddenAt = 0L
            log("discarded return snapshot for horizontal drag")
        }
    }

    /** 前后台信号（主线程）：只认素材所在窗口，明确的浮层暂停可直接配对返回。 */
    fun onWindowVisibility(rootView: View?, visible: Boolean, fromOverlayLifecycle: Boolean = false) {
        if (!visible && rootView != null && activeRoot === rootView) cancelPlayback?.invoke()
        val current = material ?: return
        val anchor = current.anchor.get() ?: run {
            material = null
            hiddenAt = 0L
            return
        }
        val root = runCatching { anchor.rootView }.getOrNull() ?: return
        if (rootView !== root) return
        val now = SystemClock.uptimeMillis()
        if (visible) {
            if (hiddenAt == 0L) return
            val hiddenMs = now - hiddenAt
            val minHiddenMs = if (fromOverlayLifecycle) MIN_OVERLAY_HIDDEN_MS else MIN_HIDDEN_MS
            if (hiddenMs < minHiddenMs) {
                // 快速上滑由系统处理，前台恢复之后补播只会产生一帧独立图标。
                hiddenAt = 0L
                material = null
                log("visible ignored: hidden only ${hiddenMs}ms")
                return
            }
            // 素材必须先于隐藏建立（点击 → 应用盖住 → 返回），且不能太旧。
            if (current.capturedAt > hiddenAt || hiddenAt - current.capturedAt > MATERIAL_TTL_MS) {
                material = null
                hiddenAt = 0L
                log("visible ignored: material mismatch")
                return
            }
            hiddenAt = 0L
            material = null
            play(current)
        } else {
            if (hiddenAt == 0L) hiddenAt = now
            log("window hidden, waiting for return")
        }
    }

    private fun play(current: Material) {
        val anchor = current.anchor.get() ?: return
        val root = runCatching { anchor.rootView as? ViewGroup }.getOrNull() ?: return
        if (!anchor.isAttachedToWindow || !anchor.isShown || anchor.width <= 0 || anchor.height <= 0 ||
            root.width <= 0 || root.height <= 0
        ) {
            log("play skipped: root not ready")
            return
        }
        runCatching {
            val image = ImageView(root.context).apply {
                setImageBitmap(current.bitmap)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                scaleType = ImageView.ScaleType.FIT_XY
                drawable?.setFilterBitmap(true)
                pivotX = anchor.width / 2f
                pivotY = anchor.height / 2f
            }
            val rootLocation = IntArray(2)
            root.getLocationOnScreen(rootLocation)
            val location = IntArray(2)
            anchor.getLocationOnScreen(location)
            val left = location[0] - rootLocation[0]
            val top = location[1] - rootLocation[1]
            val rect = Rect(left, top, left + anchor.width, top + anchor.height)
            image.measure(
                View.MeasureSpec.makeMeasureSpec(rect.width(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(rect.height(), View.MeasureSpec.EXACTLY),
            )
            image.layout(rect.left, rect.top, rect.right, rect.bottom)
            root.overlay.add(image)

            val rootWidth = root.width.toFloat()
            val rootHeight = root.height.toFloat()
            val viewportScale = max(
                rootHeight / max(1, rect.height()),
                rootWidth / max(1, rect.width()),
            )
            // 负一屏恢复焦点时应用窗口已经退出，避免把小图标拉到全屏造成闪现。
            val startScale = viewportScale.coerceIn(1f, 3f)
            val dx = (rootWidth / 2f - rect.exactCenterX()) * 0.2f
            val dy = (rootHeight / 2f - rect.exactCenterY()) * 0.2f
            image.scaleX = startScale
            image.scaleY = startScale
            image.translationX = dx
            image.translationY = dy
            image.alpha = 1f
            log("play: rect=$rect scale=$startScale duration=${XiaomiCloseSpring.FIRST_CROSS_MS}ms")

            val spring = XiaomiCloseSpring()
            val animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = XiaomiCloseSpring.FIRST_CROSS_MS.toLong()
            }
            val cleanup = {
                root.overlay.remove(image)
                activeRoot = null
                activeAnchor = null
                cancelPlayback = null
            }
            activeRoot = root
            activeAnchor = current.anchor
            cancelPlayback = { if (animator.isStarted) animator.cancel() else cleanup() }
            animator.addUpdateListener { valueAnimator ->
                val progress = spring.getInterpolation(valueAnimator.animatedFraction)
                val scale = startScale + (1f - startScale) * progress
                image.scaleX = scale
                image.scaleY = scale
                val remaining = 1f - progress
                image.translationX = dx * remaining
                image.translationY = dy * remaining
                // 末段让快照渐隐，露出原小组件。
                image.alpha = if (progress >= FADE_START) {
                    (remaining / (1f - FADE_START)).coerceIn(0f, 1f)
                } else {
                    1f
                }
            }
            animator.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    cleanup()
                    log("finished")
                }
            })
            root.postOnAnimation {
                if (activeAnchor !== current.anchor) return@postOnAnimation
                if (root.isAttachedToWindow && root.hasWindowFocus()) {
                    animator.start()
                } else {
                    cleanup()
                }
            }
        }.onFailure {
            cancelPlayback?.invoke()
            HookHelper.log("$TAG: play failed", it)
        }
    }

    private fun log(message: String) {
        if (logCount.getAndIncrement() < 30) HookHelper.log("$TAG: $message")
    }

    /**
     * 官方关闭曲线（CLOSE_POS_EASE ζ=0.29 / 周期 0.95s）的解析解，
     * 播放到「首次到达目标」的时刻（约 320ms）。
     */
    private class XiaomiCloseSpring : TimeInterpolator {

        override fun getInterpolation(input: Float): Float {
            if (input >= 0.999f) return 1f
            return raw(input * FIRST_CROSS_MS / 1000f).coerceIn(0f, 1.05f)
        }

        companion object {
            val FIRST_CROSS_MS: Int = run {
                for (i in 60..3000) {
                    if (abs(1f - raw(i / 1000f)) < 0.004f) return@run i + 30
                }
                320
            }

            private fun raw(t: Float): Float {
                val x = t.toDouble()
                val wd = sqrt(0.9158999919891357) * 6.613879203796387
                return (
                    1.0 - (exp(-1.9180249 * x) *
                        (cos(wd * x) + (0.28999999165534973 / sqrt(0.9158999919891357)) * sin(wd * x)))
                    ).toFloat()
            }
        }
    }
}
