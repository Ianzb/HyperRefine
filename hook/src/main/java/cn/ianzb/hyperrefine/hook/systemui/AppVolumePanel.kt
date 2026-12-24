package cn.ianzb.hyperrefine.hook.systemui

import android.app.BroadcastOptions
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import cn.ianzb.hyperrefine.hook.misound.AppVolumeKeys
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.systemui.glass.CcGlassKeys
import cn.ianzb.hyperrefine.hook.systemui.glass.OfficialExpandedMaterial
import cn.ianzb.hyperrefine.hook.systemui.radius.CcRadiusKeys
import cn.ianzb.hyperrefine.hook.volume.AppVolumeTarget
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Proxy

/**
 * 「系统界面模式」的多应用音量面板 —— 原生竖向列样式。
 *
 * 面板在侧边音量条窗口内展开：点击入口按钮后，按钮平滑放大为面板，同时隐藏侧边音量条其它内容
 * （`dialog.alpha = 0`），并接管窗口可触摸区域（内部 insets 覆盖），使音量条可正常拖动。
 * 点击空白关闭并还原侧边音量条。
 *
 * 背景复用官方展开态材质（`OfficialExpandedMaterial`）；音量列反射官方 `VolumeColumn`；
 * 应用图标叠在竖条底部；百分比样式与位置与「侧边音量条百分比」完全统一（`PercentText`）。
 */
object AppVolumePanel {

    private const val TAG = "AppVolumePanel"

    private const val PROVIDER_URI = "content://com.miui.misound.AppVolumeProvider/assistant"

    private const val MARGIN_DP = 16
    private const val SLOT_SIZE_DP = 32
    private const val OVERLAY_INSET_DP = 10

    private const val SIDE_SLIDER_ID = "volume_column_slider"

    private const val PERCENT_PREF = "side_volume"
    private const val PERCENT_MASTER_KEY = "side_volume_percent"
    private const val PERCENT_HIGHLIGHT = 0xFF3482FF.toInt()

    /** 应用音量直接生效的执行器：相关调用会跨进程访问音频服务，统一放在后台线程执行。 */
    private val applyExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { task ->
        Thread(task, "HyperRefine-AppVolumeApply").apply { isDaemon = true }
    }

    private const val OPEN_DURATION_MS = 260L
    private const val CLOSE_DURATION_MS = 250L

    private var host: View? = null
    private var card: View? = null
    private var dialogRef: View? = null
    /** 正在淡出：暂停逐帧跟随（避免位置瞬移），改为整体平移 + 淡出。 */
    private var closing = false
    private var insetsProxy: Any? = null
    private var preDrawContainer: View? = null
    private var preDrawListener: ViewTreeObserver.OnPreDrawListener? = null
    private var dialogAttachListener: View.OnAttachStateChangeListener? = null
    private var dialogMonitor: Runnable? = null
    private var windowAttrsOriginal: Pair<Float, Int>? = null
    private val officialColumns = mutableListOf<OfficialVolumeColumnFactory.Column>()
    private var cachedDialogSlider: View? = null
    private var cachedDialogSliderOwner: View? = null
    private var cachedDialogSliderColumn: View? = null

    /** 面板是否正在显示。 */
    fun isShowing(): Boolean = host != null

    private fun isDescendant(v: View, ancestor: View): Boolean {
        var c: View? = v
        while (c != null) {
            if (c === ancestor) return true
            c = c.parent as? View
        }
        return false
    }

    /** 音量列根（两侧均为 `VolumeBlurFrameLayout`）。 */
    private fun columnRoot(view: View): View? {
        var c: View? = view
        while (c != null) {
            if (c.javaClass.name.contains("VolumeBlurFrameLayout")) return c
            c = c.parent as? View
        }
        return null
    }

    /** 打开 / 关闭切换。 */
    fun toggle(root: ViewGroup, dialog: View, context: Context, pluginClassLoader: ClassLoader?, anchor: View) {
        if (isShowing()) hide() else show(root, dialog, context, pluginClassLoader, anchor)
    }

    /** 普通关闭（点击入口 / 空白）：原地淡出。 */
    fun hide() = close(dodge = false)

    /**
     * 侧边音量二级面板展开时的「避让」消失：整体平移 + 淡出（参照入口按钮的时长）。
     * 与 [hide] 区分开，普通关闭不做平移。
     */
    fun hideByExpand() = close(dodge = true)

    private fun close(dodge: Boolean) {
        val currentHost = host ?: return
        if (closing) return
        val currentCard = card
        if (currentCard != null && currentCard.isAttachedToWindow) {
            closing = true
            val anim = currentCard.animate()
                .alpha(0f)
                .setDuration(CLOSE_DURATION_MS)
            if (dodge) {
                anim.translationX(currentCard.translationX + slideOutOffset(currentCard, dialogRef))
            }
            anim.withEndAction {
                cleanup(currentHost)
            }.start()
        } else {
            cleanup(currentHost)
        }
    }

    /** 关闭时整体平移的方向与幅度：朝远离侧边音量条的一侧滑出。 */
    private fun slideOutOffset(panel: View, dialog: View?): Float {
        val panelLoc = IntArray(2)
        panel.getLocationOnScreen(panelLoc)
        val panelCenter = panelLoc[0] + panel.width / 2f
        val toLeft = if (dialog == null) {
            true
        } else {
            val dialogLoc = IntArray(2)
            dialog.getLocationOnScreen(dialogLoc)
            panelCenter <= dialogLoc[0] + dialog.width / 2f
        }
        return (if (toLeft) -1f else 1f) * panel.width * 0.25f
    }

    /**
     * 收尾面板。
     *
     * [fromDetach] 表示当前回调正处在 View.dispatchDetachedFromWindow 的调用栈里：
     * 此时绝不能再对 parent 做 removeView（会改动正在遍历的子 View 数组，
     * 原生侧会因此拿到 null child 并崩溃），也不再恢复窗口 inset/dim。
     */
    private fun cleanup(currentHost: View, fromDetach: Boolean = false) {
        if (host !== currentHost) return
        host = null
        card?.animate()?.cancel()
        card = null
        closing = false
        preDrawListener?.let { listener ->
            runCatching {
                preDrawContainer?.viewTreeObserver?.takeIf { it.isAlive }?.removeOnPreDrawListener(listener)
            }
        }
        preDrawListener = null
        preDrawContainer = null
        dialogAttachListener?.let { listener ->
            runCatching { dialogRef?.removeOnAttachStateChangeListener(listener) }
        }
        dialogAttachListener = null
        dialogMonitor?.let { runnable -> runCatching { dialogRef?.removeCallbacks(runnable) } }
        dialogMonitor = null
        val dialog = dialogRef
        val dialogGone = dialog?.isAttachedToWindow != true
        val parent = currentHost.parent as? ViewGroup
        if (parent != null) {
            if (fromDetach) {
                currentHost.alpha = 0f
                Handler(Looper.getMainLooper()).post {
                    if (currentHost.parent === parent) parent.removeView(currentHost)
                }
            } else {
                parent.removeView(currentHost)
            }
        }
        officialColumns.forEach { runCatching { it.release() } }
        officialColumns.clear()
        cachedDialogSlider = null
        cachedDialogSliderOwner = null
        cachedDialogSliderColumn = null
        if (dialogGone) {
            // 窗口正在销毁：只释放列引用，别碰已经分离的 ViewTreeObserver / WindowManager。
            dialogRef = null
            windowAttrsOriginal = null
            insetsProxy = null
        } else {
            restoreDialog()
        }
        HookHelper.log("$TAG: cleanup fromDetach=$fromDetach dialogGone=$dialogGone")
    }

    private fun restoreDialog() {
        dialogRef?.let { dialog ->
            restoreWindowDim(dialog)
            restoreInsets(dialog)
        }
        dialogRef = null
    }

    fun show(
        root: ViewGroup,
        dialog: View,
        context: Context,
        pluginClassLoader: ClassLoader?,
        anchor: View,
        attempt: Int = 0,
    ) {
        // 关闭动画期间 host 仍非空。此时再 show 会覆盖 host，旧容器的收尾
        // 因 identity guard 不再 removeView，留下两层 overlay 和未恢复的 insets。
        // 已挂载则视为仍在展示；已 detach 则先同步收尾再重建。
        val existing = host
        if (existing != null) {
            if (existing.isAttachedToWindow) return
            cleanup(existing, fromDetach = true)
        }
        closing = false
        // 侧边音量条已经隐藏时不要再创建窗口；否则会生成一个没有锚点的面板。
        if (!dialog.isAttachedToWindow || !dialog.isShown || anchor.rootView !== root || dialog.rootView !== root) return
        val density = context.resources.displayMetrics.density
        // 正在播放的应用：与系统官方（音质音效 `playervolume.f.a`）逐条对齐的判定（共享 UID 感知），
        // 读后台探测快照；快照里没有应用时先请一次后台探测（主线程不等待音频 IPC，
        // 通话等场景该 IPC 会阻塞数秒）。
        val apps = AppVolumePlayback.snapshot().targets
        if (apps.isEmpty()) {
            if (attempt == 0) {
                AppVolumePlayback.refresh(context, force = true) {
                    if (!isShowing()) show(root, dialog, context, pluginClassLoader, anchor, attempt = 1)
                }
            } else {
                HookHelper.log("$TAG: no active app, skip panel")
            }
            return
        }
        if (!OfficialVolumeColumnFactory.isAvailable(pluginClassLoader)) {
            HookHelper.log("$TAG: official VolumeColumn unavailable")
            return
        }

        // 全窗口透明容器（不消费触摸），面板放在侧边音量条左侧，二者同时可见。
        val container = FrameLayout(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            clipChildren = false
            clipToPadding = false
            isClickable = false
        }

        val panel = FrameLayout(context).apply {
            background = null
            clipChildren = false
            clipToPadding = false
            isClickable = true
            // 初始透明：避免在展开动画播放前先闪一帧最终形态。
            alpha = 0f
            // 面板背景内边距：「多应用面板背景调节」开启后按上下 / 左右分别设置，否则维持现状 16dp。
            val bgCustom = HookPrefs.getBoolean(VolumeBarKeys.PANEL_BG, false)
            val padV = (if (bgCustom) {
                HookPrefs.getFloat(VolumeBarKeys.PANEL_PAD_VERTICAL, VolumeBarKeys.DEFAULT_PAD)
            } else {
                VolumeBarKeys.DEFAULT_PAD
            }).coerceIn(0f, 120f)
            val padH = (if (bgCustom) {
                HookPrefs.getFloat(VolumeBarKeys.PANEL_PAD_HORIZONTAL, VolumeBarKeys.DEFAULT_PAD)
            } else {
                VolumeBarKeys.DEFAULT_PAD
            }).coerceIn(0f, 120f)
            setPadding(
                (padH * density).toInt(),
                (padV * density).toInt(),
                (padH * density).toInt(),
                (padV * density).toInt(),
            )
        }
        val maxWidth = (context.resources.displayMetrics.widthPixels * 0.92f).toInt()
        fun panelLp() = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL
            topMargin = (MARGIN_DP * density).toInt()
            bottomMargin = (MARGIN_DP * density).toInt()
        }
        // 面板背景单独成层，作为音量条面板的**兄弟视图**放在其后面（与官方二级面板一致），
        // 使音量条玻璃取色时不会把面板背景纳入，从而与官方取色一致。
        val bg = FrameLayout(context).apply {
            background = null
            clipChildren = false
            clipToPadding = false
            isClickable = false
            alpha = 0f
        }
        container.addView(bg, panelLp())
        panel.background = null
        container.addView(panel, panelLp())

        val bars = buildBars(context, density, apps, pluginClassLoader!!, maxWidth)
        panel.addView(
            bars,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        // 竖直位置：「高度自动」时与侧边音量条竖直对齐；否则用「高度」百分比（0% 最低、100% 最高、50% 居中）。
        val heightAuto = HookPrefs.getBoolean(AppVolumeKeys.HEIGHT_AUTO, true)
        val heightPercent = HookPrefs.getFloat(AppVolumeKeys.HEIGHT_PERCENT, 50f).coerceIn(0f, 100f)
        bg.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = applyPanelBackground(v, context, pluginClassLoader)
            override fun onViewDetachedFromWindow(v: View) {}
        })
        // 背景层尺寸跟随面板。
        panel.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val lp = bg.layoutParams
            if (lp != null && (lp.width != v.width || lp.height != v.height)) {
                lp.width = v.width
                lp.height = v.height
                bg.layoutParams = lp
            }
        }
        // 音量条窗口隐藏（侧边音量条收回 / 超时消失）时一并移除面板，避免下次打开残留在最右。
        container.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) {
                if (host === v) cleanup(v, fromDetach = true)
            }
        })

        // 创建视图期间 dialog 可能已被移除；不要在正在销毁的窗口上 addView。
        if (!root.isAttachedToWindow || !dialog.isAttachedToWindow || !dialog.isShown) return
        host = container
        card = panel
        dialogRef = dialog
        // 侧边音量条窗口可能只是隐藏而不是 detach；监听 dialog detach 作为兜底。
        val detachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) {
                if (host === container) cleanup(container, fromDetach = true)
            }
        }
        dialogAttachListener = detachListener
        dialog.addOnAttachStateChangeListener(detachListener)
        // 音量条窗口可能只做 visibility 隐藏而不 detach；逐帧兜底检查，隐藏后立即清理。
        val monitor = object : Runnable {
            override fun run() {
                if (host !== container) return
                if (!dialog.isAttachedToWindow || !dialog.isShown) {
                    cleanup(container, fromDetach = !dialog.isAttachedToWindow)
                    return
                }
                if (!closing && !AppVolumePlayback.snapshot().hasActive) hide()
                dialog.postOnAnimation(this)
            }
        }
        dialogMonitor = monitor
        dialog.postOnAnimation(monitor)
        root.addView(container)

        // addView 之后仍可能刚好进入 dismiss；此时不要再改 insets / 窗口属性。
        if (!dialog.isAttachedToWindow || !dialog.isShown) {
            cleanup(container, fromDetach = !dialog.isAttachedToWindow)
            return
        }
        // 侧边音量条保持显示；仅接管窗口触摸区域，使位于其左侧的面板可正常拖动。
        pauseInsets(dialog)
        clearWindowDim(dialog)

        // 每帧跟踪侧边音量条位置（避免收起后重开时位置跳变 / 遮挡主音量条）；
        // 首帧完成布局后再启动展开动画（面板初始 alpha=0，不会先闪最终形态）。
        var started = false
        val listener = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                // 侧边音量条已被隐藏 / detach 时立即清理，避免 dialog 坐标为 0 后面板被
                // positionLeftOfDialog 推到屏幕最左侧并残留。
                if (!dialog.isAttachedToWindow || !dialog.isShown) {
                    if (host === container) {
                        cleanup(container, fromDetach = !dialog.isAttachedToWindow)
                    }
                    return true
                }
                // 淡出期间暂停跟随（否则侧边条一变就瞬移），交给整体平移 + 淡出。
                val positioned = if (!closing) {
                    if (heightAuto) {
                        alignToDialogBar(panel, dialog)
                    } else {
                        val available = container.height - panel.height
                        if (available > 0) panel.translationY = (0.5f - heightPercent / 100f) * available
                    }
                    positionLeftOfDialog(container, panel, dialog, bars, density)
                } else false
                // 背景层跟随面板的位置 / 透明度（兄弟层，不参与音量条取色）。
                bg.translationY = panel.translationY
                bg.translationX = panel.translationX
                bg.alpha = panel.alpha
                // 官方可能在展开 / 材质变化后重新应用窗口压暗，这里每帧兜底清除。
                clearWindowDim(dialog)
                if (!started && positioned && bg.width == panel.width && bg.height == panel.height) {
                    started = true
                    startShowAnimation(panel)
                }
                return true
            }
        }
        container.viewTreeObserver.addOnPreDrawListener(listener)
        preDrawContainer = container
        preDrawListener = listener
    }

    /** Align using the visible column, rather than the dialog's potentially full-width bounds. */
    private fun positionLeftOfDialog(
        container: View, panel: View, dialog: View, bars: View, density: Float,
    ): Boolean {
        if (container.width <= 0 || panel.width <= 0 || panel.height <= 0) return false
        val slider = dialogSlider(dialog) ?: return false
        val column = dialogSliderColumn(dialog, slider)
        val columnLocation = IntArray(2)
        val containerLocation = IntArray(2)
        column.getLocationInWindow(columnLocation)
        container.getLocationInWindow(containerLocation)
        val gap = (12 * density).toInt()
        val rightEdge = (columnLocation[0] - containerLocation[0] - gap).coerceAtMost(container.width - gap)
        val maxBarsWidth = rightEdge - gap - panel.paddingLeft - panel.paddingRight
        if (maxBarsWidth <= 0) return false
        if (panel.width > rightEdge - gap) {
            if (bars.layoutParams.width != maxBarsWidth) {
                bars.layoutParams = bars.layoutParams.apply { width = maxBarsWidth }
            }
            return false
        }
        panel.translationX = (rightEdge - panel.width - panel.left).toFloat()
        val maxTop = (container.height - panel.height).coerceAtLeast(0) - panel.top
        panel.translationY = panel.translationY.coerceIn(-panel.top.toFloat(), maxTop.toFloat())
        return true
    }

    /**
     * 「高度自动」：把面板内音量条竖直中心对齐到侧边音量条音量条的中心。
     *
     * 使用**布局坐标**（`getTop()` 逐级累加，不含 `translationY`/`scale`）计算，因此不会跟随
     * 侧边音量条拉到端点时的边界弹性动画（整列上下平移 / 缩放），只跟随面板整体的真实位移
     * （如入口按钮出现时整条侧边音量条的上移）。
     */
    private fun alignToDialogBar(panel: View, dialog: View) {
        runCatching {
            val panelSlider = officialColumns.firstOrNull()?.slider ?: return
            val dialogSlider = dialogSlider(dialog) ?: return
            if (panelSlider.height <= 0 || dialogSlider.height <= 0) return
            val root = panel.rootView
            val panelTop = layoutTopTo(panelSlider, root) ?: return
            val dialogTop = layoutTopTo(dialogSlider, root) ?: return
            val panelCenter = panelTop + panelSlider.height / 2f
            // 侧边音量条整体平移作用在对话框的父容器（`mVolumePanelView`）上；用它的 translationY 保留整体位移，
            // 同时仍以布局坐标计算，避免跟随音量条拉到端点时的边界弹性动画（列自身的平移 / 缩放）。
            val dialogShift = (dialog.parent as? View)?.translationY ?: 0f
            val dialogCenter = dialogTop + dialogSlider.height / 2f + dialogShift
            val ty = dialogCenter - panelCenter
            if (kotlin.math.abs(panel.translationY - ty) > 0.5f) panel.translationY = ty
        }
    }

    /** 计算 [view] 相对 [ancestor] 的布局 Y（逐级累加 `getTop()`，不含平移 / 缩放）。 */
    private fun layoutTopTo(view: View, ancestor: View): Int? {
        var current: View? = view
        var top = 0
        while (current != null && current !== ancestor) {
            top += current.top
            current = current.parent as? View
        }
        return if (current === ancestor) top else null
    }

    /** 在侧边音量条视图里找到它的音量列滑条（id `volume_column_slider`）。 */
    private fun findSideVolumeSlider(root: View): View? {
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findSideVolumeSlider(root.getChildAt(i))?.let { return it }
            }
        }
        val name = runCatching { root.resources.getResourceEntryName(root.id) }.getOrNull()
        return if (name == SIDE_SLIDER_ID && root.isShown && root.width > 0) root else null
    }

    private fun dialogSlider(dialog: View): View? {
        val cached = cachedDialogSlider
        if (cached != null && cachedDialogSliderOwner === dialog &&
            cached.isShown && cached.width > 0 && isDescendant(cached, dialog)
        ) {
            return cached
        }
        val found = findSideVolumeSlider(dialog) ?: return null
        cachedDialogSlider = found
        cachedDialogSliderOwner = dialog
        cachedDialogSliderColumn = null
        return found
    }

    private fun dialogSliderColumn(dialog: View, slider: View): View {
        val cached = cachedDialogSliderColumn
        if (cached != null && cachedDialogSliderOwner === dialog && isDescendant(cached, dialog)) {
            return cached
        }
        val column = columnRoot(slider)?.takeIf { isDescendant(it, dialog) } ?: slider
        cachedDialogSliderColumn = column
        return column
    }

    /** 面板原地透明度淡入（跟随侧边音量条出现 / 隐藏，不缩放、不位移）。 */
    private fun startShowAnimation(panel: View) {
        runCatching {
            panel.animate()
                .alpha(1f)
                .setDuration(OPEN_DURATION_MS)
                .setInterpolator(DecelerateInterpolator(1.6f))
                .start()
        }
    }

    /**
     * 关闭音量条窗口的全屏变暗 / 模糊（参考对「侧边二级」的处理）。
     * 仅在本模块面板显示期间生效，关闭时还原。
     */
    private fun clearWindowDim(dialog: View) {
        runCatching {
            val viewRoot = Reflect.callMethod(dialog, "getViewRootImpl") ?: return@runCatching
            val attrs = Reflect.getObjectField(viewRoot, "mWindowAttributes") as? WindowManager.LayoutParams
                ?: return@runCatching
            if (windowAttrsOriginal == null) windowAttrsOriginal = attrs.dimAmount to attrs.flags
            val hasDim = attrs.dimAmount != 0f ||
                (attrs.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND) != 0
            // 仅在确实有压暗时才改，避免每帧重复触发窗口重排。
            if (!hasDim) return@runCatching
            attrs.dimAmount = 0f
            attrs.flags = attrs.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND.inv()
            runCatching {
                attrs.javaClass.getMethod("setBlurBehindRadius", Int::class.javaPrimitiveType).invoke(attrs, 0)
            }
            setViewRootLayoutParams(viewRoot, attrs)
        }.onFailure { HookHelper.log("$TAG: clearWindowDim failed", it) }
    }

    private fun restoreWindowDim(dialog: View) {
        val original = windowAttrsOriginal ?: return
        windowAttrsOriginal = null
        runCatching {
            val viewRoot = Reflect.callMethod(dialog, "getViewRootImpl") ?: return@runCatching
            val attrs = Reflect.getObjectField(viewRoot, "mWindowAttributes") as? WindowManager.LayoutParams
                ?: return@runCatching
            attrs.dimAmount = original.first
            attrs.flags = original.second
            setViewRootLayoutParams(viewRoot, attrs)
        }
    }

    /** 新版 `ViewRootImpl.setLayoutParams` 为 `(LayoutParams, boolean)`，旧版为单参。 */
    private fun setViewRootLayoutParams(viewRoot: Any, attrs: WindowManager.LayoutParams) {
        val methods = viewRoot.javaClass.declaredMethods.filter {
            it.name == "setLayoutParams" && it.parameterTypes.firstOrNull()?.isInstance(attrs) == true
        }
        val method = methods.firstOrNull {
            it.parameterCount == 2 && it.parameterTypes[1].let { type ->
                type == Boolean::class.javaPrimitiveType || type == Boolean::class.javaObjectType
            }
        } ?: methods.firstOrNull { it.parameterCount == 1 } ?: return
        method.isAccessible = true
        if (method.parameterCount == 2) method.invoke(viewRoot, attrs, false) else method.invoke(viewRoot, attrs)
    }

    // ---------------- 窗口触摸区域 ----------------

    private fun pauseInsets(dialog: View) {
        runCatching {
            val listenerType = Class.forName("android.view.ViewTreeObserver\$OnComputeInternalInsetsListener")
            if (!listenerType.isInstance(dialog)) return@runCatching
            val observer = dialog.viewTreeObserver
            val proxy = Proxy.newProxyInstance(listenerType.classLoader, arrayOf(listenerType)) { p, method, args ->
                when (method.name) {
                    "onComputeInternalInsets" -> {
                        val info = args?.singleOrNull()
                        info?.javaClass?.getMethod("setTouchableInsets", Int::class.javaPrimitiveType)
                            ?.invoke(info, TOUCHABLE_INSETS_FRAME)
                        null
                    }
                    "toString" -> "HyperRefineVolumeInsets"
                    "hashCode" -> System.identityHashCode(p)
                    "equals" -> false
                    else -> null
                }
            }
            val remove = ViewTreeObserver::class.java.getMethod("removeOnComputeInternalInsetsListener", listenerType)
            val add = ViewTreeObserver::class.java.getMethod("addOnComputeInternalInsetsListener", listenerType)
            remove.invoke(observer, dialog)
            add.invoke(observer, proxy)
            insetsProxy = proxy
            dialog.requestLayout()
            (dialog.rootView)?.requestLayout()
            (dialog.rootView)?.invalidate()
        }.onFailure { HookHelper.log("$TAG: pauseInsets failed", it) }
    }

    private fun restoreInsets(dialog: View) {
        val proxy = insetsProxy ?: return
        insetsProxy = null
        runCatching {
            val listenerType = Class.forName("android.view.ViewTreeObserver\$OnComputeInternalInsetsListener")
            val observer = dialog.viewTreeObserver
            val remove = ViewTreeObserver::class.java.getMethod("removeOnComputeInternalInsetsListener", listenerType)
            val add = ViewTreeObserver::class.java.getMethod("addOnComputeInternalInsetsListener", listenerType)
            remove.invoke(observer, proxy)
            if (listenerType.isInstance(dialog)) add.invoke(observer, dialog)
            dialog.requestLayout()
            (dialog.rootView)?.requestLayout()
        }.onFailure { HookHelper.log("$TAG: restoreInsets failed", it) }
    }

    // ---------------- 背景 ----------------

    private fun applyPanelBackground(view: View, context: Context, pluginClassLoader: ClassLoader?) {
        // 「隐藏面板背景」：不套玻璃 / 背景，只保留音量条。
        if (HookPrefs.getBoolean(AppVolumeKeys.HIDE_PANEL_BG, false)) {
            view.background = null
            view.clipToOutline = false
            view.outlineProvider = null
            view.invalidateOutline()
            return
        }
        val density = context.resources.displayMetrics.density
        val radiusPx = radiusDp(CcRadiusKeys.APP_VOLUME_PANEL) * density
        if (pluginClassLoader != null) {
            runCatching { OfficialExpandedMaterial(pluginClassLoader, context).apply(view) }
                .onFailure { HookHelper.log("$TAG: official material failed", it) }
        } else {
            view.background = GradientDrawable().apply {
                setColor(Color.parseColor("#F21E1E22"))
                cornerRadius = radiusPx
            }
        }
        applyRadius(view, radiusPx)
    }

    private fun applyRadius(view: View, radiusPx: Float) {
        view.clipToOutline = true
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                outline.setRoundRect(0, 0, v.width, v.height, radiusPx)
            }
        }
        view.invalidateOutline()
    }

    // ---------------- 音量条 ----------------

    private fun buildBars(
        context: Context,
        density: Float,
        apps: List<AppVolumeTarget>,
        pluginClassLoader: ClassLoader,
        maxWidth: Int,
    ): View {
        val streams = OfficialVolumeColumnFactory.allocateFakeStreams(apps.map { it.uid.toString() })
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        // 音量条间距：「多应用音量条间距调节」开启后按配置值，否则维持现状 6dp。
        val spacingDp = if (HookPrefs.getBoolean(VolumeBarKeys.SPACING, false)) {
            HookPrefs.getFloat(VolumeBarKeys.COLUMN_SPACING, VolumeBarKeys.DEFAULT_SPACING)
        } else {
            VolumeBarKeys.DEFAULT_SPACING
        }
        val margin = (spacingDp.coerceIn(0f, 200f) * density).toInt()
        apps.forEachIndexed { index, app ->
            val percent = (currentVolume(context, app) * 100f).toInt().coerceIn(0, 100)
            val column = buildOfficialColumn(context, density, app, percent, streams.getValue(app.uid.toString()), pluginClassLoader)
                ?: return@forEachIndexed
            row.addView(
                column,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    // 首/末列不设外侧边距，使左右边距与面板上下内边距一致。
                    marginStart = if (index == 0) 0 else margin
                    marginEnd = if (index == apps.lastIndex) 0 else margin
                },
            )
        }
        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(
                row,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            post {
                if (width > maxWidth) layoutParams = layoutParams.apply { width = maxWidth }
            }
        }
    }

    /** 官方 VolumeColumn 竖向列：竖条 + 底部应用图标 + 与侧边音量条统一的百分比。 */
    private fun buildOfficialColumn(
        context: Context,
        density: Float,
        app: AppVolumeTarget,
        percent: Int,
        fakeStream: Int,
        pluginClassLoader: ClassLoader,
    ): View? {
        val pm = context.packageManager
        val showPercent = HookPrefs.getBoolean(PERCENT_MASTER_KEY, false)
        val percentText = TextView(context).apply {
            gravity = Gravity.CENTER
            // 单行不换行，避免「100%」的百分号被折到下一行。
            isSingleLine = true
            visibility = if (showPercent) View.VISIBLE else View.GONE
        }
        PercentText.show(percentText, percent, 100, PERCENT_PREF, null, null, PERCENT_HIGHLIGHT)

        val official = OfficialVolumeColumnFactory.create(
            context = context,
            pluginClassLoader = pluginClassLoader,
            fakeStream = fakeStream,
            initialPercent = percent,
            barRadiusPx = (radiusDp(CcRadiusKeys.APP_VOLUME_BAR) * density).toInt(),
            glass = CcGlassKeys.isEnabled(CcGlassKeys.SIDE_VOLUME),
            onPercent = { value -> PercentText.show(percentText, value, 100, PERCENT_PREF, null, null, PERCENT_HIGHLIGHT) },
            onCommit = { value -> forward(context, app, value / 100f) },
        ) ?: return null
        officialColumns.add(official)

        val slot = (SLOT_SIZE_DP * density).toInt()
        val inset = (OVERLAY_INSET_DP * density).toInt()
        val iconSize = (SLOT_SIZE_DP * density).toInt()
        val appIcon = ImageView(context).apply {
            val icon = runCatching { pm.getApplicationIcon(app.packageName) }
                .onFailure { HookHelper.log("$TAG: icon unavailable for ${app.packageName}", it) }
                .getOrElse { pm.defaultActivityIcon }
            setImageDrawable(icon)
            imageTintList = null
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            isEnabled = false
            isClickable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        val root = official.view
        if (root is FrameLayout) {
            root.clipChildren = false
            root.addView(appIcon, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.LEFT or Gravity.TOP))
            var positioned = false
            root.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                override fun onLayoutChange(
                    v: View,
                    left: Int,
                    top: Int,
                    right: Int,
                    bottom: Int,
                    oldLeft: Int,
                    oldTop: Int,
                    oldRight: Int,
                    oldBottom: Int,
                ) {
                    val slider = official.slider
                    if (positioned || slider.height <= 0 || v.height <= 0) return
                    val sliderLoc = IntArray(2)
                    val rootLoc = IntArray(2)
                    slider.getLocationOnScreen(sliderLoc)
                    v.getLocationOnScreen(rootLoc)
                    val sliderTop = sliderLoc[1] - rootLoc[1]
                    val sliderBottom = sliderTop + slider.height
                    if (sliderBottom <= sliderTop) return
                    appIcon.layoutParams = FrameLayout.LayoutParams(iconSize, iconSize, Gravity.LEFT or Gravity.TOP)
                        .apply {
                            leftMargin = (v.width - iconSize) / 2
                            topMargin = sliderBottom - iconSize - inset
                        }
                    if (showPercent) {
                        // 百分比容器与竖条同高同位置，位置计算与侧边音量条完全统一。
                        val percentHeight = slider.height
                        val percentHost = FrameLayout(context).apply {
                            addView(
                                percentText,
                                FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                    Gravity.TOP or Gravity.CENTER_HORIZONTAL,
                                ),
                            )
                        }
                        (v as? ViewGroup)?.addView(
                            percentHost,
                            FrameLayout.LayoutParams(v.width, percentHeight, Gravity.LEFT or Gravity.TOP)
                                .apply {
                                    leftMargin = 0
                                    topMargin = sliderTop
                                },
                        )
                        percentHost.post { PercentText.applyVerticalPosition(percentText, PERCENT_PREF) }
                    }
                    positioned = true
                    appIcon.requestLayout()
                }
            })
        }

        return FrameLayout(context).apply {
            background = null
            clipChildren = false
            clipToPadding = false
            addView(
                root,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER,
                ),
            )
        }
    }

    // ---------------- 配置 ----------------

    private fun radiusDp(item: String): Float {
        val defaultValue = CcRadiusKeys.itemValueDefault(item)
        if (HookPrefs.getBoolean(CcRadiusKeys.customKey(item), CcRadiusKeys.itemCustomDefault(item))) {
            return HookPrefs.getFloat(CcRadiusKeys.valueKey(item), defaultValue)
        }
        if (!HookPrefs.getBoolean(CcRadiusKeys.MASTER, false)) {
            return CcRadiusKeys.itemUncustomizedDefault(item)
        }
        val background = CcRadiusKeys.isBackground(item)
        val key = if (background) CcRadiusKeys.BACKGROUND else CcRadiusKeys.COMPONENT
        val unifiedDefault =
            if (background) CcRadiusKeys.DEFAULT_BACKGROUND else CcRadiusKeys.DEFAULT_COMPONENT
        return HookPrefs.getFloat(key, unifiedDefault)
    }

    // ---------------- 数据 ----------------

    private fun currentVolume(context: Context, app: AppVolumeTarget): Float {
        // 图标用真实包名；官方共享 UID 音量记录可能仍按 UID 名称存储，兼容两种键。
        val keys = listOf(app.packageName, app.volumeKey).distinct()
        runCatching {
            context.contentResolver.query(Uri.parse(PROVIDER_URI), null, null, null, null)?.use { c ->
                val pkgIdx = c.getColumnIndex("_package_name")
                val volIdx = c.getColumnIndex("_volume")
                if (pkgIdx < 0 || volIdx < 0) return@use
                val volumes = mutableMapOf<String, Float>()
                while (c.moveToNext()) {
                    val key = c.getString(pkgIdx)
                    if (key in keys) {
                        val volume = c.getFloat(volIdx) / 100f
                        if (volume.isFinite()) volumes.putIfAbsent(key, volume.coerceIn(0f, 1f))
                    }
                }
                keys.firstNotNullOfOrNull { volumes[it] }?.let { return it }
            }
        }
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        return runCatching {
            val get = AudioManager::class.java.getMethod("getPlayerVolume", String::class.java)
            val volume = (get.invoke(am, app.volumeKey) as? Float) ?: 1f
            if (volume.isFinite()) volume.coerceIn(0f, 1f) else 1f
        }.getOrDefault(1f)
    }

    private fun forward(context: Context, app: AppVolumeTarget, volume: Float) {
        if (!volume.isFinite()) return
        val v = volume.coerceIn(0f, 1f)
        runCatching {
            val options = BroadcastOptions.makeBasic().apply {
                setShareIdentityEnabled(true)
            }
            context.sendBroadcast(
                Intent(AppVolumeKeys.ACTION_SET_VOLUME)
                    .setPackage(AppVolumeKeys.TARGET_PACKAGE)
                    .putExtra(AppVolumeKeys.EXTRA_PACKAGE, app.packageName)
                    .putExtra(AppVolumeKeys.EXTRA_UID, app.uid)
                    .putExtra(AppVolumeKeys.EXTRA_VOLUME, v)
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
                null,
                options.toBundle(),
            )
        }.onFailure { HookHelper.log("$TAG: forward failed", it) }

        // 直接生效（`AudioManager.setPlayerVolume`）需要重新查找播放配置并跨进程调用音频服务，
        // 通话等场景可能阻塞数秒，放到后台线程执行，避免卡住系统界面主线程。
        val appContext = context.applicationContext ?: context
        runCatching { applyExecutor.execute { AppVolumePlayback.applyVolume(appContext, app, v) } }
            .onFailure { HookHelper.log("$TAG: forward enqueue failed", it) }
    }

    private const val TOUCHABLE_INSETS_FRAME = 0
}
