package cn.ianzb.hyperrefine.hook.sogou

import android.content.Context
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewParent
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.PopupWindow
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.rule.HookSkippedException
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import kotlin.math.roundToInt

class SogouImeGlassHook : BaseHook() {

    override val key: String = SogouImeKeys.GLASS

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var panel: Panel? = null
    private var probe: GlassSignalProbe? = null
    private var rootChildByIdx: Method? = null
    private var editHookAvailable = true
    private var platformHookAvailable = false
    private var options = GlassOptions.Disabled
    private var systemBlurEnabled = false
    private var windowBlurEnabled = false
    private var observingBlur = false

    private val upperEdge = Path()
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    override fun init() {
        options = readOptions()
        val builtProbe = GlassSignalProbe.load(target.classLoader)
        if (builtProbe == null) {
            throw HookSkippedException("Sogou glass mode/theme probes unavailable")
        }
        probe = builtProbe

        val rootClass = findClass(ROOT_CLASS)
            ?: throw HookSkippedException("Sogou glass NormalIMERootContainer unavailable")
        val childMethod = Reflect.findMethodIfExists(
            rootClass, "getChildViewByIndex", java.lang.Integer.TYPE,
        )?.takeIf { it.returnType == View::class.java }
            ?: throw HookSkippedException("Sogou glass root child accessor unavailable")
        childMethod.isAccessible = true
        rootChildByIdx = childMethod

        val toolbar = installSkinFieldHook(
            TOOLBAR_CLASS, "dispatchDraw", Canvas::class.java, "mBackgroundDrawable",
            label = "toolbar_background", allowSameWindow = true,
        )
        val toolbarFunction = installFunctionToolbarBackgroundHook()
        val candidateBackground = installCandidateBackgroundHook()
        val floatBackground = installFloatBackgroundHook()
        val keyboard = installSkinFieldHook(
            KEYBOARD_CLASS, "onDraw", Canvas::class.java, "mKeyboardBg",
            label = "keyboard_background", allowSameWindow = true,
        )
        val kbl = installRootBackgroundHook()
        val pageTop = installPageTopBarHook()
        val stroke = installRootStrokeHook()
        val style = installStyleSuppressionHook()
        val window = installWindow()
        editHookAvailable = installEditBackgroundHook()
        platformHookAvailable = installPlatformBackgroundHook()
        installBottomColorMonitor()
        installToolbarAppearanceMonitor()
        if (!toolbar || !toolbarFunction || !candidateBackground || !floatBackground || !keyboard ||
            !kbl || !pageTop || !stroke || !style || !window
        ) {
            throw HookSkippedException("Sogou keyboard window or drawing entry unavailable")
        }

        installCornerMonitor()
        installPhrasePopupMonitor()
        SogouPhrasePopupPlugin.install(target.classLoader)
        HookPrefs.registerForKeys(setOf(key, SogouImeKeys.BLUR_RADIUS, SogouImeKeys.CORNER_RADIUS)) {
            main.post {
                val updated = readOptions()
                if (options != updated) {
                    options = updated
                    panel?.requestUpdate()
                }
            }
        }
        HookHelper.log("$tag: installed generalized keyboard glass hooks")
    }

    private fun findClass(name: String): Class<*>? =
        Reflect.findClassIfExists(name, target.classLoader)

    private fun loadFrameworkClass(name: String): Class<*>? =
        findClass(name)
            ?: runCatching { Class.forName(name, false, null) }.getOrNull()
            ?: runCatching { Class.forName(name) }.getOrNull()

    private fun fieldInHierarchy(clazz: Class<*>, name: String): Field? {
        var current: Class<*>? = clazz
        while (current != null) {
            val found = runCatching { current.getDeclaredField(name) }.getOrNull()
            if (found != null) {
                found.isAccessible = true
                return found
            }
            current = current.superclass
        }
        return null
    }

    private fun methodInHierarchy(
        clazz: Class<*>,
        name: String,
        vararg parameterTypes: Class<*>,
    ): Method? {
        var current: Class<*>? = clazz
        while (current != null) {
            val found = runCatching { current.getDeclaredMethod(name, *parameterTypes) }.getOrNull()
            if (found != null) {
                found.isAccessible = true
                return found
            }
            current = current.superclass
        }
        return null
    }

    private fun restoreFieldIfCleared(field: Field, target: Any, original: Any?) {
        try {
            if (field.get(target) == null) field.set(target, original)
        } catch (_: Throwable) {
        }
    }

    private fun logSuppressionSkip(label: String, host: View?) {
        if (!activeBlur) return
        val reason = if (host == null) {
            "host_unavailable"
        } else {
            "host_outside_active_root:${host.javaClass.name}"
        }
        val now = android.os.SystemClock.uptimeMillis()
        val last = suppressionSkipTimes[label] ?: 0L
        if (now - last < SUPPRESSION_SKIP_LOG_INTERVAL_MS) return
        suppressionSkipTimes[label] = now
        HookHelper.log("$tag: $label blur suppression skipped $reason")
    }

    private fun installDrawableFieldSuppression(
        draw: Method,
        field: Field,
        label: String,
        allowSameWindow: Boolean,
        resolveHost: (Any) -> View?,
    ): Boolean {
        HookHelper.deoptimize(draw)
        HookHelper.intercept(draw) { chain ->
            val widget = chain.thisObject
            val host = resolveHost(widget)
            val active = when {
                host == null -> false
                allowSameWindow -> isBlurActiveForViewOrWindow(host)
                else -> isBlurActiveForView(host)
            }
            if (!active) {
                logSuppressionSkip(label, host)
                return@intercept chain.proceed()
            }
            val original = runCatching { field.get(widget) }.getOrNull()
                ?: return@intercept chain.proceed()
            val hidden = runCatching { field.set(widget, null) }.isSuccess
            if (!hidden) return@intercept chain.proceed()
            try {
                chain.proceed()
            } finally {
                restoreFieldIfCleared(field, widget, original)
            }
        }
        return true
    }

    private fun installSkinFieldHook(
        className: String,
        methodName: String,
        canvasType: Class<*>,
        fieldName: String,
        label: String,
        allowSameWindow: Boolean,
    ): Boolean {
        val clazz = findClass(className)?.takeIf { View::class.java.isAssignableFrom(it) } ?: return false
        val draw = Reflect.findMethodIfExists(clazz, methodName, canvasType)
            ?.takeIf { it.returnType == Void.TYPE } ?: return false
        val skin = fieldInHierarchy(clazz, fieldName)
            ?.takeIf { Drawable::class.java.isAssignableFrom(it.type) } ?: return false
        return installDrawableFieldSuppression(draw, skin, label, allowSameWindow) { it as? View }
    }

    private fun installFunctionToolbarBackgroundHook(): Boolean {
        val clazz = findClass(FUNCTION_VIEW_CLASS) ?: return false
        val draw = Reflect.findMethodIfExists(clazz, "T2", Canvas::class.java)
            ?.takeIf { it.returnType == Void.TYPE } ?: return false
        val backgroundField = fieldInHierarchy(clazz, "m1")
            ?.takeIf { Drawable::class.java.isAssignableFrom(it.type) } ?: return false
        val hostViewMethod = methodInHierarchy(clazz, "r1")
            ?.takeIf { it.parameterTypes.isEmpty() && it.returnType == View::class.java }
            ?: return false
        return installDrawableFieldSuppression(draw, backgroundField, "function_toolbar", true) { widget ->
            runCatching { hostViewMethod.invoke(widget) as? View }.getOrNull()
        }
    }

    private fun installCandidateBackgroundHook(): Boolean {
        val clazz = findClass(CANDIDATE_BACKGROUND_CLASS) ?: return true
        val draw = Reflect.findMethodIfExists(clazz, "T2", Canvas::class.java)
            ?.takeIf { it.returnType == Void.TYPE } ?: return false
        val backgroundField = fieldInHierarchy(clazz, "H0")
            ?.takeIf { Drawable::class.java.isAssignableFrom(it.type) } ?: return false
        val hostViewMethod = methodInHierarchy(clazz, "r1")
            ?.takeIf { it.parameterTypes.isEmpty() && it.returnType == View::class.java }
            ?: return false
        return installDrawableFieldSuppression(draw, backgroundField, "candidate_background", true) { widget ->
            runCatching { hostViewMethod.invoke(widget) as? View }.getOrNull()
        }
    }

    private fun installFloatBackgroundHook(): Boolean {
        val clazz = findClass(FLOAT_BG_CLASS) ?: return true
        val draw = Reflect.findMethodIfExists(clazz, "T2", Canvas::class.java)
            ?.takeIf { it.returnType == Void.TYPE } ?: return false
        val hostViewMethod = methodInHierarchy(clazz, "r1")
            ?.takeIf { it.parameterTypes.isEmpty() && it.returnType == View::class.java }
            ?: return false
        return runCatching {
            HookHelper.deoptimize(draw)
            HookHelper.intercept(draw) { chain ->
                val widget = chain.thisObject
                val host = runCatching { hostViewMethod.invoke(widget) as? View }.getOrNull()
                val active = if (host != null) isBlurActiveForViewOrWindow(host) else activeBlur
                if (active) null else chain.proceed()
            }
            true
        }.getOrElse {
            HookHelper.log("$tag: unable to hook toolbar virtual background", it)
            false
        }
    }

    private fun installBottomColorMonitor() {
        val injector = loadFrameworkClass(INJECTOR_CLASS) ?: return
        val intType = Int::class.javaPrimitiveType ?: return
        val boolType = Boolean::class.javaPrimitiveType ?: return
        val customize = Reflect.findMethodIfExists(
            injector, "customizeBottomViewColor", boolType, intType, intType, intType,
        )?.takeIf { it.returnType == Void.TYPE } ?: return
        runCatching {
            HookHelper.deoptimize(customize)
            HookHelper.hookAfter(customize) { panel?.onHostAppearanceChanged(bottomOnly = true) }
        }.onFailure { HookHelper.log("$tag: unable to monitor bottom view color", it) }
    }

    private fun installToolbarAppearanceMonitor() {
        val clazz = findClass(TOOLBAR_CLASS) ?: return
        val targets = clazz.declaredMethods.filter { method ->
            method.returnType == Void.TYPE &&
                ((method.name == "setTheme" && method.parameterCount == 3) ||
                    (method.name == "setDoubleLineTheme" && method.parameterCount == 2))
        }
        for (method in targets) {
            runCatching {
                HookHelper.deoptimize(method)
                HookHelper.hookAfter(method) { panel?.onHostAppearanceChanged(bottomOnly = false) }
            }.onFailure { HookHelper.log("$tag: unable to monitor toolbar appearance", it) }
        }
    }

    private fun installPlatformBackgroundHook(): Boolean {
        val clazz = findClass(PLATFORM_ROOT_CLASS) ?: return false
        if (!View::class.java.isAssignableFrom(clazz)) return false
        val onDraw = Reflect.findMethodIfExists(clazz, "onDraw", Canvas::class.java)
            ?.takeIf { it.returnType == Void.TYPE } ?: return false
        return runCatching {
            HookHelper.deoptimize(onDraw)
            HookHelper.intercept(onDraw) { chain ->
                val view = chain.thisObject as? View
                if (view != null && isBlurActiveForView(view)) {
                    null
                } else {
                    chain.proceed()
                }
            }
            true
        }.getOrElse {
            HookHelper.log("$tag: unable to hook platform background", it)
            false
        }
    }

    private fun installRootBackgroundHook(): Boolean {
        val clazz = findClass(KBL_CLASS)?.takeIf { View::class.java.isAssignableFrom(it) } ?: return false
        val onDraw = Reflect.findMethodIfExists(clazz, "onDraw", Canvas::class.java)
            ?.takeIf { it.returnType == Void.TYPE } ?: return false
        HookHelper.deoptimize(onDraw)
        HookHelper.intercept(onDraw) { chain ->
            val view = chain.thisObject as? View
            if (view != null && isKblSuppressed(view)) {
                null
            } else {
                chain.proceed()
            }
        }
        return true
    }

    private fun installPageTopBarHook(): Boolean {
        val clazz = findClass(PAGE_CONTROLLER_CLASS) ?: return false
        val draw = Reflect.findMethodIfExists(clazz, "a", Canvas::class.java)
            ?.takeIf { it.returnType == Void.TYPE } ?: return false
        val candidateField = fieldInHierarchy(clazz, "c")
            ?.takeIf { View::class.java.isAssignableFrom(it.type) } ?: return false
        HookHelper.deoptimize(draw)
        HookHelper.intercept(draw) { chain ->
            val controller = chain.thisObject
            val candidate = runCatching { candidateField.get(controller) as? View }.getOrNull()
            if (candidate != null && isBlurActiveForView(candidate)) {
                null
            } else {
                chain.proceed()
            }
        }
        return true
    }

    private fun installRootStrokeHook(): Boolean {
        val clazz = findClass(ROOT_CONTAINER_CLASS) ?: return false
        val dispatchDraw = Reflect.findMethodIfExists(clazz, "dispatchDraw", Canvas::class.java)
            ?.takeIf { it.returnType == Void.TYPE } ?: return false
        HookHelper.deoptimize(dispatchDraw)
        HookHelper.intercept(dispatchDraw) { chain ->
            val result = chain.proceed()
            val view = chain.thisObject as? View
            val canvas = chain.args.getOrNull(0) as? Canvas
            if (view != null && canvas != null && isCornerActiveForRoot(view)) {
                runCatching { drawPanelStroke(view, canvas) }
                    .onFailure { HookHelper.log("$tag: unable to draw top edge", it) }
            }
            result
        }
        return true
    }

    private fun installStyleSuppressionHook(): Boolean {
        val clazz = findClass(STYLE_CLASS) ?: return false
        val draw = Reflect.findMethodIfExists(clazz, "draw", Canvas::class.java)
            ?.takeIf { it.returnType == Void.TYPE } ?: return false
        val cornerField = fieldInHierarchy(clazz, "mCornerStyle")
            ?.takeIf { !it.type.isPrimitive } ?: return false
        val strokeField = fieldInHierarchy(clazz, "mStrokeStyle")
            ?.takeIf { !it.type.isPrimitive } ?: return false
        HookHelper.deoptimize(draw)
        HookHelper.intercept(draw) { chain ->
            val view = chain.thisObject as? View
            if (view == null || !isCornerActiveForWindow(view)) {
                return@intercept chain.proceed()
            }
            val corner = runCatching { cornerField.get(view) }.getOrNull()
            val stroke = runCatching { strokeField.get(view) }.getOrNull()
            if (corner == null && stroke == null) return@intercept chain.proceed()
            val cornerCleared = corner != null && runCatching { cornerField.set(view, null) }.isSuccess
            val strokeCleared = stroke != null && runCatching { strokeField.set(view, null) }.isSuccess
            try {
                chain.proceed()
            } finally {
                if (cornerCleared) restoreFieldIfCleared(cornerField, view, corner)
                if (strokeCleared) restoreFieldIfCleared(strokeField, view, stroke)
            }
        }
        return true
    }

    private fun installEditBackgroundHook(): Boolean {
        val clazz = findClass(EDIT_CLASS) ?: return true
        val drawBackground = Reflect.findMethodIfExists(clazz, "drawBackground", Canvas::class.java)
            ?.takeIf { it.returnType == Void.TYPE } ?: return false
        HookHelper.deoptimize(drawBackground)
        HookHelper.intercept(drawBackground) { chain ->
            val view = chain.thisObject as? View
            if (view != null && isBlurActiveForView(view)) {
                null
            } else {
                chain.proceed()
            }
        }
        return true
    }

    private fun installCornerMonitor() {
        val clazz = findClass(CORNER_CLASS) ?: return
        val floatType = java.lang.Float.TYPE
        val methods = listOfNotNull(
            Reflect.findMethodIfExists(clazz, "setCornerRadius", floatType),
            Reflect.findMethodIfExists(clazz, "setCornerRadius", floatType, floatType, floatType, floatType),
        )
        methods.forEach { method ->
            runCatching {
                HookHelper.deoptimize(method)
                HookHelper.hookAfter(method) { panel?.requestUpdate() }
            }.onFailure { HookHelper.log("$tag: unable to monitor official corner radius", it) }
        }
    }

    // 系统常用语插件使用独立类加载器与独立弹窗，按弹窗内容定位，兼容平板布局。
    private fun installPhrasePopupMonitor() {
        runCatching {
            val showMethods = listOfNotNull(
                runCatching {
                    PopupWindow::class.java.getDeclaredMethod(
                        "showAtLocation", View::class.java, Integer.TYPE, Integer.TYPE, Integer.TYPE,
                    )
                }.getOrNull(),
                runCatching {
                    PopupWindow::class.java.getDeclaredMethod(
                        "showAtLocation", android.os.IBinder::class.java, Integer.TYPE, Integer.TYPE, Integer.TYPE,
                    )
                }.getOrNull(),
            )
            if (showMethods.isEmpty()) throw IllegalStateException("PopupWindow.showAtLocation unavailable")
            val deoptimized = showMethods.map { HookHelper.deoptimize(it) }
            showMethods.forEach { show ->
                HookHelper.hookAfter(show) { param ->
                    handlePhraseShowAfter(param.thisObject as? PopupWindow)
                }
            }
            val invokePopup = runCatching {
                PopupWindow::class.java.getDeclaredMethod(
                    "invokePopup", WindowManager.LayoutParams::class.java,
                ).apply { isAccessible = true }
            }.getOrNull()
            var invokeDeopt = false
            if (invokePopup != null) {
                invokeDeopt = HookHelper.deoptimize(invokePopup)
                HookHelper.hookAfter(invokePopup) { param ->
                    handlePhraseShowAfter(param.thisObject as? PopupWindow)
                }
            }
            HookHelper.log(
                "$tag: phrase popup monitor installed targets=" +
                    showMethods.indices.joinToString(",") { index ->
                        "${showMethods[index].parameterTypes.firstOrNull()?.simpleName}=${deoptimized[index]}"
                    } +
                    " invokePopup=$invokeDeopt",
            )
        }.onFailure { HookHelper.log("$tag: phrase popup unavailable", it) }
    }

    private fun handlePhraseShowAfter(popup: PopupWindow?) {
        if (popup == null || !popup.isShowing) return
        val content = popup.contentView ?: return
        if (!popup.javaClass.name.contains(PHRASE_POPUP_MARKER) &&
            content.context.packageName != PHRASE_PACKAGE
        ) return
        val inside = resolvePhraseInside(popup, content)
        if (inside == null) {
            if (popup.javaClass.name.contains(PHRASE_POPUP_MARKER)) {
                logPhraseDiag(
                    "unresolved:${popup.javaClass.name}",
                    "$tag: phrase popup content unresolved class=${popup.javaClass.name}",
                )
            }
            return
        }
        val current = panel
        if (current == null) {
            logPhraseDiag(
                "panel:${inside.javaClass.name}",
                "$tag: phrase popup observed without active panel",
            )
            return
        }
        current.observePhrasePopup(inside, popup.width)
    }

    private fun resolvePhraseInside(popup: PopupWindow, content: View): View? {
        fieldInHierarchy(popup.javaClass, "insideView")?.let { field ->
            runCatching { field.get(popup) as? View }.getOrNull()?.let { return it }
        }
        val packages = listOf(PHRASE_PACKAGE, content.context.packageName).distinct()
        for (pkg in packages) {
            val id = runCatching {
                content.resources.getIdentifier("inside_view", "id", pkg)
            }.getOrDefault(0)
            if (id != 0) {
                content.findViewById<View>(id)?.let { return it }
            }
        }
        return null
    }

    private fun installWindow(): Boolean {
        val injector = findClass("android.inputmethodservice.InputMethodServiceInjector") ?: return false
        val addBottom = Reflect.findMethodIfExists(
            injector, "addMiuiBottomView", LayoutInflater::class.java, ViewGroup::class.java,
            ViewGroup::class.java, View::class.java, ViewGroup::class.java,
            InputMethodManager::class.java, InputMethodService::class.java,
        ) ?: return false

        HookHelper.deoptimize(addBottom)
        HookHelper.hookAfter(addBottom) { param ->
            val root = param.args.getOrNull(3) as? ViewGroup ?: return@hookAfter
            val input = param.args.getOrNull(2) as? ViewGroup ?: return@hookAfter
            val bottom = param.args.getOrNull(4) as? ViewGroup
            panel?.detach()
            val created = Panel(root, input, bottom)
            panel = created
            created.attach()
        }

        runCatching {
            val serviceClass = findClass("android.inputmethodservice.InputMethodService")
            val hide = serviceClass?.let { methodInHierarchy(it, "hideWindow") }
            if (hide != null && !java.lang.reflect.Modifier.isAbstract(hide.modifiers)) {
                HookHelper.deoptimize(hide)
                HookHelper.hookBefore(hide) {
                    val action: () -> Unit = { panel?.onWindowHidden() }
                    if (Looper.myLooper() == Looper.getMainLooper()) action() else main.post(action)
                }
            }
            val shown = serviceClass?.let { methodInHierarchy(it, "onWindowShown") }
            if (shown != null && !java.lang.reflect.Modifier.isAbstract(shown.modifiers)) {
                HookHelper.deoptimize(shown)
                HookHelper.hookAfter(shown) {
                    val action: () -> Unit = { panel?.requestUpdate() }
                    if (Looper.myLooper() == Looper.getMainLooper()) action() else main.post(action)
                }
            }
        }.onFailure { HookHelper.log("$tag: unable to monitor window lifecycle", it) }
        return true
    }

    private fun observeBlurSettings(view: View) {
        if (observingBlur) return
        observingBlur = true
        val context = view.context.applicationContext ?: view.context
        val resolver = context.contentResolver
        val manager = context.getSystemService(WindowManager::class.java) ?: return
        runCatching {
            fun refreshSystemSetting() {
                systemBlurEnabled = Settings.Secure.getInt(resolver, SYSTEM_BLUR, 0) == 1
            }
            refreshSystemSetting()
            resolver.registerContentObserver(
                Settings.Secure.getUriFor(SYSTEM_BLUR),
                false,
                object : ContentObserver(main) {
                    override fun onChange(selfChange: Boolean) {
                        refreshSystemSetting()
                        panel?.requestUpdate()
                    }
                },
            )
            windowBlurEnabled = manager.isCrossWindowBlurEnabled
            manager.addCrossWindowBlurEnabledListener(context.mainExecutor) { enabled ->
                windowBlurEnabled = enabled
                panel?.requestUpdate()
            }
        }.onFailure { HookHelper.log("$tag: unable to monitor native window blur", it) }
    }

    private fun drawPanelStroke(view: View, canvas: Canvas) {
        val rect = Rect()
        synchronized(strokeLock) { rect.set(activeStrokeRect) }
        if (rect.isEmpty || activeCorner <= 0f) return
        val corner = activeCorner.coerceAtMost((rect.width() / 2f).coerceAtLeast(0f))
        if (corner <= 0f) return
        val left = rect.left.toFloat()
        val top = rect.top.toFloat()
        val right = rect.right.toFloat()
        val diameter = 2 * corner
        upperEdge.rewind()
        upperEdge.moveTo(left, top + corner)
        upperEdge.arcTo(left, top, left + diameter, top + diameter, 180f, 90f, false)
        upperEdge.lineTo(right - corner, top)
        upperEdge.arcTo(right - diameter, top, right, top + diameter, 270f, 90f, false)
        edgePaint.strokeWidth = (view.resources.displayMetrics.density * 0.5f).coerceAtLeast(1f)
        edgePaint.color = if (view.isNightMode()) 0x44FFFFFF else 0x33808080
        val save = canvas.save()
        try {
            canvas.translate(0f, edgePaint.strokeWidth / 2f)
            canvas.drawPath(upperEdge, edgePaint)
        } finally {
            canvas.restoreToCount(save)
        }
    }

    private fun readOptions(): GlassOptions {
        if (!HookPrefs.getBoolean(key, false)) return GlassOptions.Disabled
        val blur = HookPrefs.getFloat(SogouImeKeys.BLUR_RADIUS, SogouImeKeys.DEFAULT_BLUR_RADIUS)
            .takeIf(Float::isFinite)?.coerceAtLeast(0f) ?: 0f
        val corner = HookPrefs.getFloat(SogouImeKeys.CORNER_RADIUS, SogouImeKeys.DEFAULT_CORNER_RADIUS)
            .takeIf(Float::isFinite)?.coerceAtLeast(0f) ?: 0f
        return GlassOptions(true, blur, corner)
    }

    // View.setBackgroundColor 会原地改写 ColorDrawable，导致按引用判断的接管失效。
    // 每个 View 独占一个不绘制的背景，宿主重新配色时必须替换它，便于接管并恢复最新底色。
    private class TransparentBackground(source: Drawable) : Drawable() {
        // 保留原背景的测量约束。View 在最小尺寸变化时会 requestLayout，
        // 搜狗 RootComponentView 会因此清除 hasLaidOut，跳过整个虚拟按键树。
        private val minWidth = source.minimumWidth
        private val minHeight = source.minimumHeight
        override fun getMinimumWidth(): Int = minWidth
        override fun getMinimumHeight(): Int = minHeight
        override fun draw(canvas: Canvas) = Unit
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Suppress("OVERRIDE_DEPRECATION")
        override fun getOpacity(): Int = PixelFormat.TRANSPARENT
    }

    private class OwnedBackground {
        private var original: Drawable? = null
        private var applied: Drawable? = null
        private var active = false

        fun apply(view: View, drawable: Drawable) {
            if (!active || view.background !== applied) {
                original = view.background
                applied = drawable
                active = true
            }
            if (view.background !== drawable) view.background = drawable
        }

        fun release(view: View) {
            if (active && GlassOwnershipPolicy.stillOwned(view.background, applied)) {
                view.background = original
            }
            active = false
            original = null
            applied = null
        }

        fun isOwnedBy(view: View): Boolean =
            active && GlassOwnershipPolicy.stillOwned(view.background, applied)
    }

    private class Backdrop(val drawable: Drawable) : Drawable() {
        val region = Rect()

        override fun draw(canvas: Canvas) {
            drawable.bounds = region
            drawable.draw(canvas)
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Suppress("OVERRIDE_DEPRECATION")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private data class ResolvedTarget(
        val imeRoot: View,
        val kbl: View,
        val frameRoot: View,
        val topBar: View?,
        val contentRoots: List<View>,
        val rect: Rect,
        val docked: Boolean,
        val footer: View?,
    )

    private inner class Panel(
        private val root: ViewGroup,
        private val input: ViewGroup,
        private val bottom: ViewGroup?,
    ) : ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        private val panelRect = Rect()
        private var phraseView: View? = null
        private val phraseBackground = OwnedBackground()
        private val phraseHiddenAlphas = ArrayList<Pair<View, Float>>()
        private var phraseObserved: View? = null
        private var phrasePreDrawVto: ViewTreeObserver? = null
        private var pendingPhrase: View? = null
        private var pendingPhraseWidth = 0
        private val phraseListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                if (phraseObserved !== v) return
                registerPhrasePreDraw(v)
                runPhraseUpdate()
            }
            override fun onViewDetachedFromWindow(v: View) {
                if (phraseView === v) {
                    releasePhrasePopup()
                } else if (pendingPhrase === v) {
                    pendingPhrase = null
                    pendingPhraseWidth = 0
                    if (phraseObserved === v) unwatchPhrase()
                }
            }
        }
        private val phrasePreDraw = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                runPhraseUpdate()
                return true
            }
        }

        fun observePhrasePopup(inside: View, width: Int) {
            if (phraseObserved !== inside) {
                if (phraseView != null) releasePhrasePopup()
                pendingPhrase = inside
                pendingPhraseWidth = width
                watchPhrase(inside)
            } else {
                pendingPhraseWidth = width
                if (phraseView == null && pendingPhrase == null) pendingPhrase = inside
            }
            runPhraseUpdate()
        }

        private fun runPhraseUpdate() {
            try {
                tryApplyPhrasePopup()
            } catch (t: Throwable) {
                releasePhrasePopup()
                logDiagnostic("phrase_update_error", "phrase popup update failed: ${t.javaClass.name}")
            }
        }

        private fun registerPhrasePreDraw(view: View) {
            val vto = view.viewTreeObserver
            phrasePreDrawVto?.let { old ->
                if (old === vto) return
                try {
                    old.removeOnPreDrawListener(phrasePreDraw)
                } catch (_: Throwable) {
                }
            }
            phrasePreDrawVto = vto
            try {
                vto.addOnPreDrawListener(phrasePreDraw)
            } catch (_: Throwable) {
            }
        }

        private fun unregisterPhrasePreDraw() {
            phrasePreDrawVto?.let { vto ->
                try {
                    vto.removeOnPreDrawListener(phrasePreDraw)
                } catch (_: Throwable) {
                }
            }
            phrasePreDrawVto = null
        }

        private fun watchPhrase(view: View) {
            if (phraseObserved === view) return
            unwatchPhrase()
            phraseObserved = view
            try {
                view.addOnAttachStateChangeListener(phraseListener)
            } catch (_: Throwable) {
            }
            if (view.isAttachedToWindow) registerPhrasePreDraw(view)
        }

        private fun unwatchPhrase() {
            val view = phraseObserved ?: return
            phraseObserved = null
            try {
                view.removeOnAttachStateChangeListener(phraseListener)
            } catch (_: Throwable) {
            }
            unregisterPhrasePreDraw()
        }

        private fun tryApplyPhrasePopup() {
            val active = phraseView
            if (active != null) {
                if (!blurActive || !root.isAttachedToWindow || !active.isAttachedToWindow) {
                    releasePhrasePopup()
                    return
                }
                reassertPhrasePopup(active)
                return
            }
            val view = pendingPhrase ?: return
            if (!isFullWidthPhrasePopup(pendingPhraseWidth, view)) {
                logDiagnostic(
                    "phrase_width:${pendingPhraseWidth}:${view.width}:${panelRect.width()}",
                    "phrase popup skipped width=${pendingPhraseWidth} insideWidth=${view.width} panel=${panelRect.width()}",
                )
                return
            }
            if (!blurActive || !root.isAttachedToWindow) {
                logDiagnostic(
                    "phrase_waiting:${pendingPhraseWidth}",
                    "phrase popup waiting blur=$blurActive rootAttached=${root.isAttachedToWindow} " +
                        "attached=${view.isAttachedToWindow} width=$pendingPhraseWidth",
                )
                return
            }
            if (!view.isAttachedToWindow) return
            val background = view.background
            if (background == null || !shouldNeutralize(background)) {
                logDiagnostic(
                    "phrase_background:${background?.javaClass?.name}",
                    "phrase popup skipped background=${background?.javaClass?.name}",
                )
                return
            }
            phraseView = view
            pendingPhrase = null
            pendingPhraseWidth = 0
            try {
                phraseBackground.apply(view, TransparentBackground(background))
                ensurePhraseContentHidden()
                logDiagnostic(
                    "phrase_glass_applied", "phrase popup glass applied width=${view.width} panel=${panelRect.width()} " +
                        "hidden=${phraseHiddenAlphas.size} insideClass=${view.javaClass.name}",
                )
            } catch (error: Throwable) {
                releasePhrasePopup()
                HookHelper.log("$tag: phrase popup skipped", error)
            }
        }

        private fun reassertPhrasePopup(view: View) {
            if (!phraseBackground.isOwnedBy(view)) {
                val background = view.background
                if (background != null && shouldNeutralize(background)) {
                    phraseBackground.apply(view, TransparentBackground(background))
                    logDiagnostic("phrase_background_reapplied", "phrase popup background reapplied after host reset")
                }
            }
            ensurePhraseContentHidden()
        }

        private fun isFullWidthPhrasePopup(width: Int, view: View): Boolean {
            if (width == ViewGroup.LayoutParams.MATCH_PARENT) return true
            val panelWidth = panelRect.width()
            if (panelWidth <= 0) return false
            val tolerance = (root.resources.displayMetrics.density * 2f).roundToInt().coerceAtLeast(2)
            val minFullWidth = (panelWidth * 0.9f).toInt().coerceAtLeast(1)
            fun matches(measured: Int): Boolean =
                measured == ViewGroup.LayoutParams.MATCH_PARENT ||
                    (measured > 0 && (kotlin.math.abs(measured - panelWidth) <= tolerance || measured >= minFullWidth))
            return matches(width) || matches(view.width)
        }

        private fun collectPhraseHideTargets(): List<View> {
            val targets = LinkedHashSet<View>()
            fun addIfSafe(view: View?) {
                if (view == null || view === root) return
                // 不能隐藏承载模糊背景的 root 或其祖先。
                if (isAncestorOrSelf(view, root)) return
                if (view.alpha != 0f) targets.add(view)
            }
            val inputSafe = input !== root && !isAncestorOrSelf(input, root)
            if (inputSafe) {
                addIfSafe(input)
                lastTarget?.imeRoot?.let { ime ->
                    if (!isAncestorOrSelf(input, ime) && !isAncestorOrSelf(ime, input)) addIfSafe(ime)
                }
                bottom?.let { area ->
                    if (!isAncestorOrSelf(input, area) && !isAncestorOrSelf(area, input)) addIfSafe(area)
                }
            } else {
                for (index in 0 until root.childCount) {
                    root.getChildAt(index)?.let(::addIfSafe)
                }
                if (targets.isEmpty()) {
                    lastTarget?.imeRoot?.let(::addIfSafe)
                    addIfSafe(bottom)
                }
            }
            return targets.toList()
        }

        private fun ensurePhraseContentHidden() {
            if (phraseHiddenAlphas.isNotEmpty()) {
                for (index in phraseHiddenAlphas.indices) {
                    val view = phraseHiddenAlphas[index].first
                    if (view.alpha != 0f) view.alpha = 0f
                }
                return
            }
            for (target in collectPhraseHideTargets()) {
                val previous = target.alpha
                if (previous == 0f) continue
                target.alpha = 0f
                phraseHiddenAlphas.add(target to previous)
            }
        }

        private fun restorePhraseContent() {
            for ((view, previous) in phraseHiddenAlphas) {
                if (view.alpha == 0f) view.alpha = previous
            }
            phraseHiddenAlphas.clear()
        }

        private fun releasePhrasePopup() {
            val view = phraseView
            phraseView = null
            pendingPhrase = null
            pendingPhraseWidth = 0
            restorePhraseContent()
            if (view != null) phraseBackground.release(view)
            unwatchPhrase()
        }

        private var imeRoot: View? = null
        private var kbl: View? = null
        private var frameRoot: View? = null
        private var topBar: View? = null
        private var contentRoots: List<View> = emptyList()
        private var footer: View? = null
        private var backdrop: Backdrop? = null
        private var lastTarget: ResolvedTarget? = null
        private var blurActive = false
        private var cornerActive = false
        private var tint = 0
        private var appliedRadius = -1
        private var appliedCorner = -1f
        private var appliedTint: Int? = null
        private var nativeBlurFailed = false
        private var outlineApplied = false
        private var outlinedView: View? = null
        private var originalOutline: ViewOutlineProvider? = null
        private var originalClip = false
        private val outlineRect = Rect()
        private var outlineCorner = 0f
        private var lastStateLog = ""
        private var probeRetries = 0
        private val probeRetryRunnable = Runnable {
            if (root.isAttachedToWindow && panel === this) invalidate()
        }
        private val rootAt = IntArray(2)
        private val viewAt = IntArray(2)
        private val rootBackground = OwnedBackground()
        private val pageBackgrounds = LinkedHashMap<View, OwnedBackground>()
        private val bottomBackgrounds = LinkedHashMap<View, OwnedBackground>()
        private val loggedDiagnostics = HashSet<String>()
        private val outlineProvider = PanelOutlineProvider()

        private inner class PanelOutlineProvider : ViewOutlineProvider() {
            private val lock = Any()
            private val localRect = Rect()
            private var localCorner = 0f

            fun update(rect: Rect, radius: Float) {
                synchronized(lock) {
                    localRect.set(rect)
                    localCorner = radius
                }
            }

            override fun getOutline(view: View, outline: Outline) {
                val snapshot = synchronized(lock) {
                    if (localRect.isEmpty || localCorner <= 0f) {
                        null
                    } else {
                        floatArrayOf(
                            localRect.left.toFloat(),
                            localRect.top.toFloat(),
                            localRect.right.toFloat(),
                            localRect.bottom.toFloat(),
                            localCorner,
                        )
                    }
                } ?: return
                val left = snapshot[0]
                val top = snapshot[1]
                val right = snapshot[2]
                val bottom = snapshot[3]
                val corner = snapshot[4]
                val cutout = Path()
                cutout.addRoundRect(
                    left, top, right, bottom,
                    floatArrayOf(corner, corner, corner, corner, 0f, 0f, 0f, 0f),
                    Path.Direction.CW,
                )
                val panelPath = Path()
                panelPath.addRect(left, top - 1f, right, bottom, Path.Direction.CW)
                cutout.op(panelPath, cutout, Path.Op.DIFFERENCE)
                val path = Path()
                path.addRect(0f, 0f, view.width.toFloat(), view.height.toFloat(), Path.Direction.CW)
                path.op(path, cutout, Path.Op.DIFFERENCE)
                outline.setPath(path)
            }
        }

        fun attach() {
            root.addOnAttachStateChangeListener(this)
            if (root.isAttachedToWindow) onViewAttachedToWindow(root)
        }

        fun detach() {
            root.removeOnAttachStateChangeListener(this)
            onViewDetachedFromWindow(root)
        }

        fun requestUpdate() {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                invalidate()
            } else {
                main.post { invalidate() }
            }
        }

        fun invalidate() {
            if (!root.isAttachedToWindow) return
            root.invalidate()
            imeRoot?.invalidate()
            topBar?.invalidate()
            kbl?.invalidate()
        }

        fun onWindowHidden() {
            main.removeCallbacks(probeRetryRunnable)
            probeRetries = 0
            deactivate("window_hidden")
            logState("inactive reason=window_hidden")
        }

        fun onHostAppearanceChanged(bottomOnly: Boolean) {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                main.post { onHostAppearanceChanged(bottomOnly) }
                return
            }
            if (panel !== this || !blurActive || !root.isAttachedToWindow) return
            val target = lastTarget ?: return
            try {
                if (bottomOnly) reconcileBottomBackgrounds(target) else reconcilePageBackgrounds(target)
            } catch (t: Throwable) {
                HookHelper.log("$tag: unable to reconcile host background", t)
            }
        }

        override fun onViewAttachedToWindow(view: View) {
            val observer = view.viewTreeObserver
            observer.removeOnPreDrawListener(this)
            observer.addOnPreDrawListener(this)
            view.invalidate()
        }

        override fun onViewDetachedFromWindow(view: View) {
            view.viewTreeObserver.removeOnPreDrawListener(this)
            main.removeCallbacks(probeRetryRunnable)
            probeRetries = 0
            deactivate("detach")
            logState("inactive reason=detach")
            nativeBlurFailed = false
            backdrop = null
            appliedRadius = -1
            appliedCorner = -1f
            appliedTint = null
            imeRoot = null
            kbl = null
            frameRoot = null
            topBar = null
            contentRoots = emptyList()
            footer = null
            lastTarget = null
            panelRect.setEmpty()
            rootBackground.release(root)
            loggedDiagnostics.clear()
            lastStateLog = ""
        }

        override fun onPreDraw(): Boolean {
            val wasBlurActive = blurActive
            try {
                updatePanel()
            } catch (t: Throwable) {
                HookHelper.log("$tag: panel update failed", t)
                deactivate("update_error")
            }
            return wasBlurActive || !blurActive
        }

        private fun updatePanel() {
            val opts = options
            val probeInstance = probe
            if (!root.isAttachedToWindow || !root.isShown || !input.isShown) {
                deactivate("panel_unavailable")
                logState("inactive reason=panel_unavailable")
                return
            }
            val target = resolveTarget()
            if (target == null) {
                deactivate("panel_unavailable")
                logState("inactive reason=panel_unavailable")
                return
            }
            if (opts.enabled && opts.blurDp > 0f) observeBlurSettings(root)
            val outlined = outlinedView
            if (outlineApplied && (outlined == null || outlined.outlineProvider !== outlineProvider)) {
                // 官方接管了轮廓（常见于悬浮态切换），立即还原其它修改。
                releaseOutline(ownedOnly = false)
                deactivate("outline_reclaimed")
                logState("inactive reason=outline_reclaimed")
                return
            }
            val signals = probeInstance?.read(
                context = root.context,
                imeRoot = target.imeRoot,
                kbl = target.kbl,
                systemBlurEnabled = systemBlurEnabled,
                windowBlurEnabled = windowBlurEnabled,
                panelReady = true,
                dockedBottom = target.docked,
                editHookAvailable = editHookAvailable,
                platformHookAvailable = platformHookAvailable,
            ) ?: GlassSignals(
                floatMode = false, flxFloat = false, floatSplit = false, gameMode = false,
                inputViewType = null, officialCornerRadius = 0f,
                systemBlurEnabled = systemBlurEnabled, windowBlurEnabled = windowBlurEnabled,
                themeSafe = false, panelReady = true, dockedBottom = target.docked,
                fullscreenHandwriting = false, probeFailed = true,
            )
            val decision = SogouGlassPolicy.decide(opts, signals)
            if (!decision.allowed) {
                if (decision.reason == "probe_failed") {
                    if (probeRetries < PROBE_RETRY_LIMIT) {
                        probeRetries++
                        main.removeCallbacks(probeRetryRunnable)
                        main.postDelayed(probeRetryRunnable, PROBE_RETRY_DELAY_MS)
                    }
                } else {
                    probeRetries = 0
                }
                deactivate(decision.reason)
                logState(
                    "inactive reason=${decision.reason} type=${signals.inputViewType} " +
                        "float=${signals.floatMode || signals.flxFloat || signals.floatSplit} " +
                        "officialCorner=${signals.officialCornerRadius}",
                )
                return
            }
            probeRetries = 0
            main.removeCallbacks(probeRetryRunnable)

            commitTarget(target)
            val density = root.resources.displayMetrics.density
            val newCorner = if (decision.cornerActive) {
                SogouGlassPolicy.cornerRadiusPx(opts.cornerDp, density, target.rect.width(), target.rect.height())
            } else {
                0f
            }
            if (newCorner > 0f) {
                applyOutline(newCorner, target)
            } else {
                releaseOutline(ownedOnly = true)
            }

            var activeBlur = false
            var blurFailure = false
            if (decision.blurActive && !nativeBlurFailed) {
                val radius = SogouGlassPolicy.blurRadiusPx(opts.blurDp, density)
                if (radius > 0) {
                    val wrapper = prepareBackdrop(radius, if (newCorner > 0f) newCorner else 0f)
                    if (wrapper != null) {
                        activeBlur = true
                        rootBackground.apply(root, wrapper)
                    } else {
                        blurFailure = true
                    }
                }
            }
            if (!activeBlur) {
                releaseBlurVisuals()
                if (blurFailure) {
                    // 原生模糊创建失败时保留圆角，背景恢复官方绘制。
                    rootBackground.release(root)
                }
            } else {
                reconcilePageBackgrounds(target)
                reconcileBottomBackgrounds(target)
            }
            blurActive = activeBlur
            cornerActive = newCorner > 0f
            if (activeBlur) {
                runPhraseUpdate()
            }
            updateRuntime(target, activeBlur, newCorner)
            logState(
                "active blur=$activeBlur corner=${newCorner > 0f} type=${signals.inputViewType} " +
                    "rect=${target.rect} docked=${target.docked} footer=${target.footer != null} " +
                    "reason=${decision.reason}" +
                    if (blurFailure) " blur_failed" else "",
            )
        }

        private fun commitTarget(target: ResolvedTarget) {
            lastTarget = target
            panelRect.set(target.rect)
            imeRoot = target.imeRoot
            kbl = target.kbl
            frameRoot = target.frameRoot
            topBar = target.topBar
            contentRoots = target.contentRoots
            footer = target.footer
        }

        private fun resolveTarget(): ResolvedTarget? {
            if (root.width <= 0 || root.height <= 0 || root.windowToken == null) return null
            root.getLocationInWindow(rootAt)
            val ime = findVisible(root) { it.javaClass.name == ROOT_CLASS } ?: return null
            if (!ime.isShown || ime.width <= 0 || ime.height <= 0) return null
            if (ime.windowToken !== root.windowToken) return null
            val background = findVisible(root) { it.javaClass.name == KBL_CLASS }
                ?: findVisible(root.rootView) { it.javaClass.name == KBL_CLASS && it.isShown }
                ?: return null
            if (!background.isShown || background.windowToken !== root.windowToken) return null
            val childAccessor = rootChildByIdx ?: return null
            val density = root.resources.displayMetrics.density
            val touchTolerance = (2f * density).roundToInt().coerceAtLeast(1)
            val minWidth = (ime.width * 0.5f).toInt().coerceAtLeast(1)
            val found = ArrayList<View>(CONTENT_INDICES.size)
            var left = Int.MAX_VALUE
            var top = Int.MAX_VALUE
            var right = Int.MIN_VALUE
            var bottomEdge = Int.MIN_VALUE
            var topCandidate: View? = null
            var topCandidateY = Int.MAX_VALUE

            for (index in CONTENT_INDICES) {
                val child = runCatching { childAccessor.invoke(ime, index) as? View }.getOrNull() ?: continue
                if (child.visibility != View.VISIBLE || !child.isShown) continue
                if (child.width <= 0 || child.height <= 0 || child.width < minWidth) continue
                if (child.windowToken !== root.windowToken) continue
                if (isBlockedContentClass(child.javaClass.name)) continue
                child.getLocationInWindow(viewAt)
                val l = viewAt[0] - rootAt[0]
                val t = viewAt[1] - rootAt[1]
                val r = l + child.width
                val b = t + child.height
                if (l < -touchTolerance || t < -touchTolerance ||
                    r > root.width + touchTolerance || b > root.height + touchTolerance
                ) {
                    continue
                }
                val cl = l.coerceAtLeast(0)
                val ct = t.coerceAtLeast(0)
                val cr = r.coerceAtMost(root.width)
                val cb = b.coerceAtMost(root.height)
                if (cr <= cl || cb <= ct) continue
                found.add(child)
                if (cl < left) left = cl
                if (ct < top) top = ct
                if (cr > right) right = cr
                if (cb > bottomEdge) bottomEdge = cb
                if (ct < topCandidateY) {
                    topCandidateY = ct
                    topCandidate = child
                }
            }
            if (found.isEmpty() || left >= right || top >= bottomEdge) return null

            val panelWidth = right - left
            val footerNow = findFooter()
            val footerForPanel = footerNow?.takeIf { candidate ->
                candidate.isAttachedToWindow && candidate.isShown &&
                    candidate.width > 0 && candidate.height > 0 &&
                    candidate.windowToken === root.windowToken &&
                    kotlin.math.abs(candidate.width - panelWidth) <= touchTolerance
            }
            if (footerNow == null) {
                if (bottom != null) {
                    logDiagnostic(
                        "footer_missing",
                        "footer not found in bottom=${bottom.javaClass.name}",
                    )
                }
            } else if (footerForPanel == null) {
                logDiagnostic(
                    "footer_rejected:${footerNow.javaClass.name}",
                    "footer rejected class=${footerNow.javaClass.name} size=${footerNow.width}x${footerNow.height} " +
                        "panelWidth=$panelWidth shown=${footerNow.isShown} " +
                        "attached=${footerNow.isAttachedToWindow} sameWindow=${footerNow.windowToken === root.windowToken}",
                )
            }
            if (footerForPanel != null) {
                footerForPanel.getLocationInWindow(viewAt)
                val l = viewAt[0] - rootAt[0]
                val t = viewAt[1] - rootAt[1]
                val r = l + footerForPanel.width
                val b = t + footerForPanel.height
                if (l >= -touchTolerance && t >= -touchTolerance &&
                    r <= root.width + touchTolerance && b <= root.height + touchTolerance
                ) {
                    left = minOf(left, l.coerceAtLeast(0))
                    right = maxOf(right, r.coerceAtMost(root.width))
                    top = minOf(top, t.coerceAtLeast(0))
                    bottomEdge = maxOf(bottomEdge, b.coerceAtMost(root.height))
                } else {
                    logDiagnostic(
                        "footer_bounds:${footerForPanel.javaClass.name}",
                        "footer outside panel bounds footer=Rect($l, $t - $r, $b) root=${root.width}x${root.height}",
                    )
                }
            }
            if (left >= right || top >= bottomEdge) return null

            val visibleFrame = Rect()
            root.getWindowVisibleDisplayFrame(visibleFrame)
            val panelBottomScreen = rootAt[1] + bottomEdge
            val windowBottomScreen = maxOf(rootAt[1] + root.height, visibleFrame.bottom)
            val dockTolerance = (64f * density).roundToInt().coerceAtLeast(1)
            val docked = panelBottomScreen >= windowBottomScreen - dockTolerance

            val frame = findFrameRoot(root, ime)
            val rect = Rect(left, top, right, bottomEdge)
            return ResolvedTarget(
                imeRoot = ime,
                kbl = background,
                frameRoot = frame,
                topBar = topCandidate,
                contentRoots = found.toList(),
                rect = rect,
                docked = docked,
                footer = footerForPanel,
            )
        }

        private fun findFrameRoot(root: ViewGroup, ime: View): View {
            var current: ViewParent? = ime.parent
            while (current is View) {
                if (current.javaClass.name == STYLE_CLASS) return current
                if (current === root) break
                current = current.parent
            }
            return findVisible(root) { it.javaClass.name == STYLE_CLASS } ?: ime
        }

        private fun isBlockedContentClass(name: String): Boolean =
            name.contains("GameBlank") ||
                name.contains(".floatmode.") ||
                name.contains("FloatMode") ||
                name.contains("ResizeView") ||
                name.contains("Stylus") ||
                name.contains("Loading") ||
                name.contains("PlatformComplete") ||
                name.contains("Fanlingxi")

        private fun resolveClipView(target: ResolvedTarget): View? {
            if (target.imeRoot === input) return null
            var current: View? = target.imeRoot
            while (current != null) {
                val parent = current.parent
                if (parent === input) return current
                if (parent !is View || parent === root) break
                current = parent
            }
            // 预览浮层直接挂在 input 上；只有确保裁剪目标不含 input 自身时才启用轮廓裁剪。
            if (isAncestorOrSelf(target.imeRoot, input)) return null
            return target.imeRoot
        }

        private fun isAncestorOrSelf(ancestor: View, view: View): Boolean {
            var current: View? = view
            while (current != null) {
                if (current === ancestor) return true
                current = current.parent as? View
            }
            return false
        }

        private fun applyOutline(radius: Float, target: ResolvedTarget) {
            val clip = resolveClipView(target)
            if (clip == null) {
                releaseOutline(ownedOnly = true)
                return
            }
            root.getLocationInWindow(rootAt)
            clip.getLocationInWindow(viewAt)
            val local = Rect(target.rect)
            local.offset(rootAt[0] - viewAt[0], rootAt[1] - viewAt[1])
            if (outlineApplied && outlinedView !== clip) {
                releaseOutline(ownedOnly = true)
            }
            if (!outlineApplied) {
                originalOutline = clip.outlineProvider
                originalClip = clip.clipToOutline
                outlinedView = clip
                outlineRect.set(local)
                outlineCorner = radius
                outlineProvider.update(local, radius)
                clip.outlineProvider = outlineProvider
                clip.clipToOutline = true
                outlineApplied = true
                clip.invalidateOutline()
            } else if (outlinedView === clip && (outlineRect != local || outlineCorner != radius)) {
                outlineRect.set(local)
                outlineCorner = radius
                outlineProvider.update(local, radius)
                clip.invalidateOutline()
            }
        }

        private fun releaseOutline(ownedOnly: Boolean) {
            val view = outlinedView
            if (outlineApplied && view != null && view.outlineProvider === outlineProvider) {
                view.outlineProvider = originalOutline
                view.clipToOutline = originalClip
                view.invalidateOutline()
            } else if (outlineApplied && !ownedOnly) {
                // 官方已接管轮廓，不再回写旧快照。
            }
            outlineApplied = false
            outlinedView = null
            originalOutline = null
            originalClip = false
            outlineRect.setEmpty()
            outlineCorner = 0f
        }

        private fun prepareBackdrop(radius: Int, cornerRadius: Float): Backdrop? = runCatching {
            val wrapper = backdrop ?: createBackdrop()?.let(::Backdrop)?.also { backdrop = it }
                ?: return null
            val drawable = wrapper.drawable
            wrapper.region.set(panelRect)
            if (appliedRadius != radius) {
                Reflect.callMethod(drawable, "setBlurRadius", radius)
                appliedRadius = radius
            }
            if (appliedCorner != cornerRadius) {
                Reflect.callMethod(drawable, "setCornerRadius", cornerRadius, cornerRadius, 0f, 0f)
                appliedCorner = cornerRadius
            }
            tint = if (root.isNightMode()) 0x99232529.toInt() else 0x99E5E6E7.toInt()
            if (appliedTint != tint) {
                Reflect.callMethod(drawable, "setColor", tint)
                appliedTint = tint
            }
            drawable.setVisible(true, false)
            wrapper
        }.getOrElse {
            nativeBlurFailed = true
            HookHelper.log("$tag: unable to apply window backdrop", it)
            null
        }

        private fun createBackdrop(): Drawable? {
            val viewRoot = Reflect.callMethod(root, "getViewRootImpl") ?: return null
            val drawable = Reflect.callMethod(viewRoot, "createBackgroundBlurDrawable") as? Drawable ?: return null
            HookHelper.log("$tag: created shared native backdrop $panelRect in ${root.width}x${root.height}")
            return drawable
        }

        private fun releaseBlurVisuals() {
            releasePhrasePopup()
            backdrop?.drawable?.let { drawable ->
                try {
                    drawable.setVisible(false, false)
                } catch (_: Throwable) {
                }
            }
            rootBackground.release(root)
            releaseAllOwnedBackgrounds(pageBackgrounds)
            releaseAllOwnedBackgrounds(bottomBackgrounds)
            blurActive = false
        }

        private fun releaseAllOwnedBackgrounds(records: LinkedHashMap<View, OwnedBackground>) {
            val iterator = records.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                entry.value.release(entry.key)
                iterator.remove()
            }
        }

        private fun reconcileOwnedBackgrounds(
            scope: String,
            desired: Set<View>,
            records: LinkedHashMap<View, OwnedBackground>,
        ) {
            val iterator = records.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                val view = entry.key
                val record = entry.value
                val owned = record.isOwnedBy(view)
                if (!owned) {
                    logDiagnostic(
                        "reclaimed:$scope:${view.javaClass.name}",
                        "$scope background reclaimed by ${view.javaClass.name}",
                    )
                }
                if (!owned || !desired.contains(view)) {
                    if (owned) record.release(view)
                    iterator.remove()
                }
            }
            for (view in desired) {
                if (records.containsKey(view)) continue
                val background = view.background ?: continue
                if (!shouldNeutralize(background)) continue
                val record = OwnedBackground()
                record.apply(view, TransparentBackground(background))
                records[view] = record
                if (view.javaClass.name == SWITCH_VIEW_CLASS && view.isLayoutRequested) {
                    view.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                        override fun onLayoutChange(
                            v: View, l: Int, t: Int, r: Int, b: Int,
                            oldL: Int, oldT: Int, oldR: Int, oldB: Int,
                        ) {
                            v.removeOnLayoutChangeListener(this)
                            v.invalidate()
                        }
                    })
                }
            }
        }

        private fun reconcilePageBackgrounds(target: ResolvedTarget) {
            reconcileOwnedBackgrounds("page", collectBackgroundCandidates(target), pageBackgrounds)
        }

        private fun reconcileBottomBackgrounds(target: ResolvedTarget) {
            reconcileOwnedBackgrounds("bottom", collectBottomBackgrounds(target), bottomBackgrounds)
        }

        private fun collectBottomBackgrounds(target: ResolvedTarget): Set<View> {
            val wanted = LinkedHashSet<View>()
            val visited = HashSet<View>()
            val density = root.resources.displayMetrics.density
            val minSize = (12f * density).roundToInt().coerceAtLeast(1)
            val wideWidth = (target.rect.width() * 0.5f).toInt().coerceAtLeast(1)

            fun consider(view: View) {
                if (!visited.add(view)) return
                if (view === root || view === input) return
                if (view.visibility != View.VISIBLE || !view.isShown) return
                if (view.width < wideWidth || view.height < minSize) return
                val owned = bottomBackgrounds[view]?.isOwnedBy(view) == true
                val background = view.background
                val neutralizable = background != null && shouldNeutralize(background)
                if (GlassOwnershipPolicy.backgroundDesired(owned, neutralizable)) wanted.add(view)
            }

            fun walk(view: View) {
                consider(view)
                if (view is ViewGroup) {
                    for (index in 0 until view.childCount) walk(view.getChildAt(index))
                }
            }

            target.footer?.let { footer ->
                walk(footer)
                var current: ViewParent? = footer.parent
                while (current is View && current !== root && current !== input) {
                    consider(current)
                    if (current === bottom) break
                    current = current.parent
                }
            }
            bottom?.let { area ->
                if (!isAncestorOrSelf(area, target.imeRoot)) walk(area) else consider(area)
                var current: ViewParent? = area.parent
                while (current is View && current !== root && current !== input) {
                    consider(current)
                    current = current.parent
                }
            }
            return wanted
        }

        private fun collectBackgroundCandidates(target: ResolvedTarget): Set<View> {
            val wanted = LinkedHashSet<View>()
            val visited = HashSet<View>()
            val density = root.resources.displayMetrics.density
            val minHeight = (12f * density).roundToInt().coerceAtLeast(1)
            val minWidth = (target.rect.width() * 0.5f).toInt().coerceAtLeast(1)

            fun consider(view: View) {
                if (!visited.add(view)) return
                if (view !== root && (view.visibility != View.VISIBLE || !view.isShown)) return
                if (view !== root &&
                    view.javaClass.name != KBL_CLASS &&
                    view.width >= minWidth && view.height >= minHeight
                ) {
                    val owned = pageBackgrounds[view]?.isOwnedBy(view) == true
                    val background = view.background
                    val neutralizable = background != null && shouldNeutralize(background)
                    if (GlassOwnershipPolicy.backgroundDesired(owned, neutralizable)) wanted.add(view)
                }
                if (view !is ViewGroup) return
                if (view === root) {
                    for (i in 0 until view.childCount) consider(view.getChildAt(i))
                    return
                }
                if (view === target.imeRoot) {
                    // 只进入可见面板内容层，避免把首候选预览、切换动画与智能浮层透明化。
                    for (content in target.contentRoots) consider(content)
                    return
                }
                if (view.javaClass.name == KEYBOARD_CLASS) return
                for (i in 0 until view.childCount) consider(view.getChildAt(i))
            }
            consider(target.frameRoot)
            if (target.frameRoot !== target.imeRoot) consider(target.imeRoot)
            findVisible(root) { it.javaClass.name == TOOLBAR_CLASS }?.let { consider(it) }
            return wanted
        }

        private fun logDiagnostic(key: String, message: String) {
            if (loggedDiagnostics.add(key)) HookHelper.log("$tag: $message")
        }

        private fun shouldNeutralize(drawable: Drawable): Boolean {
            if (drawable is TransparentBackground) return false
            if (drawable is ColorDrawable) return Color.alpha(drawable.color) > 0
            // 搜狗主题皮肤 Drawable 的 opacity 固定报告为 TRANSPARENT，但实际会绘制不透明底色。
            return true
        }

        private fun updateRuntime(target: ResolvedTarget, blur: Boolean, radius: Float) {
            val loc = IntArray(2)
            target.imeRoot.getLocationInWindow(viewAt)
            root.getLocationInWindow(loc)
            val offsetX = viewAt[0] - loc[0]
            val offsetY = viewAt[1] - loc[1]
            synchronized(strokeLock) {
                activeRootRef = WeakReference(root)
                activeImeRootRef = WeakReference(target.imeRoot)
                activeKblRef = WeakReference(target.kbl)
                activeBlur = blur
                activeCorner = if (radius > 0f) radius else 0f
                activeStrokeRect.set(
                    target.rect.left - offsetX,
                    target.rect.top - offsetY,
                    target.rect.right - offsetX,
                    target.rect.bottom - offsetY,
                )
            }
        }

        private fun deactivate(reason: String) {
            releaseBlurVisuals()
            releaseOutline(ownedOnly = true)
            clearRuntime()
            blurActive = false
            cornerActive = false
        }

        private fun clearRuntime() {
            synchronized(strokeLock) {
                activeBlur = false
                activeCorner = 0f
                activeRootRef = null
                activeImeRootRef = null
                activeKblRef = null
                activeStrokeRect.setEmpty()
            }
        }

        private fun logState(state: String) {
            if (state == lastStateLog) return
            lastStateLog = state
            HookHelper.log("$tag: $state")
        }

        private fun findVisible(view: View, predicate: (View) -> Boolean): View? {
            if (view.visibility != View.VISIBLE) return null
            if (predicate(view)) return view
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) {
                    findVisible(view.getChildAt(index), predicate)?.let { return it }
                }
            }
            return null
        }

        private fun findFooter(): View? {
            val cached = footer
            if (cached != null && cached.isAttachedToWindow && cached.parent != null) return cached
            val base = bottom ?: return null
            val anchor = base.getChildAt(0) ?: base
            val id = anchor.resources.getIdentifier("input_bottom_view", "id", "com.miui.phrase")
            if (id == 0) return null
            base.findViewById<View>(id)?.takeIf { it !== base }?.let { return it }
            root.findViewById<View>(id)?.takeIf { it !== root }?.let { return it }
            return null
        }
    }

    private companion object {
        const val SYSTEM_BLUR = "background_blur_enable"
        const val TOOLBAR_CLASS = "com.sohu.inputmethod.main.view.IMEInputCandidateViewContainer"
        const val SWITCH_VIEW_CLASS = "com.sohu.inputmethod.ui.KeyboardSwitchView"
        const val PHRASE_PACKAGE = "com.miui.phrase"
        const val PHRASE_POPUP_MARKER = "ClipboardPhrase"
        const val FUNCTION_VIEW_CLASS = "com.sohu.inputmethod.sogou.NewIMEFunctionCandidateView"
        const val CANDIDATE_BACKGROUND_CLASS = "com.sohu.inputmethod.sogou.o2"
        const val FLOAT_BG_CLASS = "com.sohu.inputmethod.sogou.floatmode.a"
        const val KEYBOARD_CLASS = "com.sohu.inputmethod.sogou.keyboard.KeyboardRootComponentView"
        const val KBL_CLASS = "com.sogou.core.ui.view.KeyboardBackgroundLayout"
        const val ROOT_CLASS = "com.sohu.inputmethod.ui.frame.NormalIMERootContainer"
        const val ROOT_CONTAINER_CLASS = "com.sohu.inputmethod.ui.frame.RootContainer"
        const val STYLE_CLASS = "com.sogou.core.ui.window.StyleConstraintLayout"
        const val PAGE_CONTROLLER_CLASS = "com.sohu.inputmethod.main.view.y"
        const val EDIT_CLASS = "com.sohu.inputmethod.ui.EditView"
        const val PLATFORM_ROOT_CLASS = "com.sohu.inputmethod.platform.widget.PlatformRootView"
        const val CORNER_CLASS = "com.sohu.inputmethod.ui.CornerRelativeLayout"
        const val INJECTOR_CLASS = "android.inputmethodservice.InputMethodServiceInjector"
        const val PROBE_RETRY_LIMIT = 5
        const val PROBE_RETRY_DELAY_MS = 150L
        const val SUPPRESSION_SKIP_LOG_INTERVAL_MS = 3000L
        val CONTENT_INDICES = intArrayOf(2, 3, 6, 7, 8, 15, 16)
        private val suppressionSkipTimes = java.util.concurrent.ConcurrentHashMap<String, Long>()
        private val phraseDiagKeys = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

        private fun logPhraseDiag(key: String, message: String) {
            if (phraseDiagKeys.add(key)) HookHelper.log(message)
        }

        @Volatile private var activeBlur = false
        @Volatile private var activeCorner = 0f
        private val strokeLock = Any()
        private val activeStrokeRect = Rect()
        @Volatile private var activeRootRef: WeakReference<View>? = null
        @Volatile private var activeImeRootRef: WeakReference<View>? = null
        @Volatile private var activeKblRef: WeakReference<View>? = null

        private fun isBlurActiveForView(view: View): Boolean {
            if (!activeBlur) return false
            val ime = activeImeRootRef?.get() ?: return false
            if (view === ime || isDescendantOf(view, ime)) return true
            return view === activeKblRef?.get()
        }

        private fun isBlurActiveForViewOrWindow(view: View): Boolean {
            if (isBlurActiveForView(view)) return true
            if (!activeBlur) return false
            val root = activeRootRef?.get() ?: return false
            val token = view.windowToken ?: return false
            return token === root.windowToken
        }

        private fun isKblSuppressed(view: View): Boolean {
            if (!activeBlur) return false
            if (view === activeKblRef?.get()) return true
            val root = activeRootRef?.get() ?: return false
            val token = view.windowToken
            return token != null && token === root.windowToken
        }

        private fun isCornerActiveForRoot(view: View): Boolean {
            if (activeCorner <= 0f) return false
            if (activeImeRootRef?.get() !== view) return false
            synchronized(strokeLock) { return !activeStrokeRect.isEmpty }
        }

        private fun isCornerActiveForWindow(view: View): Boolean {
            if (activeCorner <= 0f) return false
            val token = view.windowToken ?: return false
            val root = activeRootRef?.get() ?: return false
            return token === root.windowToken
        }

        private fun isDescendantOf(view: View, ancestor: View): Boolean {
            var current: View? = view
            while (current != null) {
                if (current === ancestor) return true
                current = current.parent as? View
            }
            return false
        }
    }
}

private fun View.isNightMode(): Boolean =
    resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

/**
 * 读取搜狗官方模式 / 主题 / 页面状态，全部通过反射验证成员；任何探针异常按失败关闭处理。
 */
private class GlassSignalProbe private constructor(
    private val getInstance: Method,
    private val inputViewTypeField: Field,
    private val isFullScreenHw: Method,
    private val isGameKeyboardMode: Method,
    private val windowDGet: Method,
    private val windowDF: Method,
    private val windowDV: Method,
    private val flxFloat: Method,
    private val windowFGet: Method,
    private val windowFC: Method,
    private val kblDrawerField: Field,
    private val drawerO: Method,
    private val drawerHField: Field,
    private val themeOpPlaying: Method,
    private val videoS: Method,
    private val videoV: Method,
    private val gyroStateField: Field,
    private val cornerRadiusField: Field,
    private val cornerArrayField: Field,
    private val gameStaticField: Field?,
) {

    fun read(
        context: Context,
        imeRoot: View,
        kbl: View,
        systemBlurEnabled: Boolean,
        windowBlurEnabled: Boolean,
        panelReady: Boolean,
        dockedBottom: Boolean,
        editHookAvailable: Boolean,
        platformHookAvailable: Boolean,
    ): GlassSignals {
        return try {
            val service = getInstance.invoke(null) ?: return failed(systemBlurEnabled, windowBlurEnabled, panelReady, dockedBottom)
            val inputViewType = (inputViewTypeField.get(service) as? Enum<*>)?.name
            val fullscreenHw = isFullScreenHw.invoke(service) as? Boolean ?: false
            val gameByService = isGameKeyboardMode.invoke(service) as? Boolean ?: false
            val windowD = windowDGet.invoke(null, context) ?: return failed(systemBlurEnabled, windowBlurEnabled, panelReady, dockedBottom)
            val floatMode = windowDF.invoke(windowD) as? Boolean ?: return failed(systemBlurEnabled, windowBlurEnabled, panelReady, dockedBottom)
            val gameByD = windowDV.invoke(windowD) as? Boolean ?: false
            val flx = try {
                flxFloat.invoke(null) as? Boolean
                    ?: return failed(systemBlurEnabled, windowBlurEnabled, panelReady, dockedBottom)
            } catch (e: java.lang.reflect.InvocationTargetException) {
                if (e.cause is NullPointerException) {
                    // 悬浮桥尚未注入管理器时视为未启用。
                    false
                } else {
                    throw e
                }
            }
            val windowF = windowFGet.invoke(null) ?: return failed(systemBlurEnabled, windowBlurEnabled, panelReady, dockedBottom)
            val floatSplit = windowFC.invoke(windowF) as? Boolean ?: return failed(systemBlurEnabled, windowBlurEnabled, panelReady, dockedBottom)
            val gameStatic = gameStaticField?.let { runCatching { it.getBoolean(null) }.getOrDefault(false) } ?: false
            val officialCorner = readOfficialCorner(imeRoot)
            val drawer = kblDrawerField.get(kbl) ?: return failed(systemBlurEnabled, windowBlurEnabled, panelReady, dockedBottom)
            val gifActive = drawerO.invoke(drawer) as? Boolean ?: return failed(systemBlurEnabled, windowBlurEnabled, panelReady, dockedBottom)
            val video = videoS.invoke(null)?.let { videoV.invoke(it) as? Boolean ?: false } ?: false
            val gyroState = runCatching { gyroStateField.getInt(null) }.getOrDefault(-1)
            val gyroActive = gyroState in GYRO_ACTIVE_STATES
            val themeOp = drawerHField.get(drawer)
            val animating = if (themeOp != null) {
                themeOpPlaying.invoke(themeOp) as? Boolean ?: false
            } else {
                false
            }
            val themeSafe = !gifActive && !video && !gyroActive && !animating
            logThemeSignals(gifActive, video, gyroState, animating, themeSafe)
            GlassSignals(
                floatMode = floatMode,
                flxFloat = flx,
                floatSplit = floatSplit,
                gameMode = gameByService || gameByD || gameStatic,
                inputViewType = inputViewType,
                officialCornerRadius = officialCorner,
                systemBlurEnabled = systemBlurEnabled,
                windowBlurEnabled = windowBlurEnabled,
                themeSafe = themeSafe,
                panelReady = panelReady,
                dockedBottom = dockedBottom,
                fullscreenHandwriting = fullscreenHw,
                probeFailed = false,
                pageHookMissing = when (inputViewType) {
                    "EDIT_VIEW" -> !editHookAvailable
                    "PLATFORM_COMPLETE_VIEW" -> !platformHookAvailable
                    else -> false
                },
            )
        } catch (_: Throwable) {
            failed(systemBlurEnabled, windowBlurEnabled, panelReady, dockedBottom)
        }
    }

    private fun failed(
        systemBlurEnabled: Boolean,
        windowBlurEnabled: Boolean,
        panelReady: Boolean,
        dockedBottom: Boolean,
    ): GlassSignals = GlassSignals(
        floatMode = false, flxFloat = false, floatSplit = false, gameMode = false,
        inputViewType = null, officialCornerRadius = 0f,
        systemBlurEnabled = systemBlurEnabled, windowBlurEnabled = windowBlurEnabled,
        themeSafe = false, panelReady = panelReady, dockedBottom = dockedBottom,
        fullscreenHandwriting = false, probeFailed = true, pageHookMissing = false,
    )

    private fun readOfficialCorner(imeRoot: View): Float {
        var radius = 0f
        if (cornerRadiusField.declaringClass.isInstance(imeRoot)) {
            val value = cornerRadiusField.getFloat(imeRoot)
            if (value.isFinite() && value > radius) radius = value
        }
        if (cornerArrayField.declaringClass.isInstance(imeRoot)) {
            val values = cornerArrayField.get(imeRoot) as? FloatArray
            if (values != null) {
                for (value in values) {
                    if (value.isFinite() && value > radius) radius = value
                }
            }
        }
        return radius
    }

    private fun logThemeSignals(
        gifActive: Boolean,
        video: Boolean,
        gyroState: Int,
        animating: Boolean,
        themeSafe: Boolean,
    ) {
        val state = "gif=$gifActive video=$video gyro=$gyroState anim=$animating safe=$themeSafe"
        if (state == lastThemeSignalLog) return
        lastThemeSignalLog = state
        HookHelper.log("$TAG: theme $state")
    }

    companion object {
        private const val TAG = "SogouImeGlassHook"
        private val GYRO_ACTIVE_STATES = 3..6
        @Volatile private var lastThemeSignalLog = ""

        fun load(loader: ClassLoader?): GlassSignalProbe? {
            fun cls(name: String): Class<*>? = runCatching {
                Reflect.findClassIfExists(name, loader)
            }.getOrNull()
            fun virtual(clazz: Class<*>, name: String, vararg params: Class<*>): Method? {
                var current: Class<*>? = clazz
                while (current != null) {
                    val found = runCatching { current.getDeclaredMethod(name, *params) }.getOrNull()
                    if (found != null) {
                        found.isAccessible = true
                        return found
                    }
                    current = current.superclass
                }
                return null
            }
            fun field(clazz: Class<*>, name: String): Field? {
                var current: Class<*>? = clazz
                while (current != null) {
                    val found = runCatching { current.getDeclaredField(name) }.getOrNull()
                    if (found != null) {
                        found.isAccessible = true
                        return found
                    }
                    current = current.superclass
                }
                return null
            }
            fun staticMethod(clazz: Class<*>, name: String, vararg params: Class<*>): Method? =
                runCatching {
                    val m = clazz.getDeclaredMethod(name, *params)
                    m.isAccessible = true
                    if (!java.lang.reflect.Modifier.isStatic(m.modifiers)) return@runCatching null
                    m
                }.getOrNull()

            val serviceClass = cls("com.sohu.inputmethod.sogou.MainImeServiceDel") ?: return null
            val getInstance = staticMethod(serviceClass, "getInstance") ?: return null
            val inputViewTypeField = field(serviceClass, "mInputViewType") ?: return null
            val isFullScreenHw = virtual(serviceClass, "isFullScreenHW") ?: return null
            val isGameKeyboardMode = virtual(serviceClass, "isGameKeyboardMode") ?: return null

            val windowDClass = cls("com.sohu.inputmethod.sogou.window.d") ?: return null
            val windowDGet = staticMethod(windowDClass, "t", Context::class.java) ?: return null
            val windowDF = virtual(windowDClass, "F") ?: return null
            val windowDV = virtual(windowDClass, "V") ?: return null

            val flxClass = cls("com.sohu.inputmethod.flx.FlxImeServiceBridge") ?: return null
            val flxFloat = staticMethod(flxClass, "isFloatModeApply") ?: return null

            val windowFClass = cls("com.sohu.inputmethod.sogou.window.f") ?: return null
            val windowFGet = staticMethod(windowFClass, "b") ?: return null
            val windowFC = virtual(windowFClass, "c") ?: return null

            val kblClass = cls("com.sogou.core.ui.view.KeyboardBackgroundLayout") ?: return null
            val kblDrawerField = field(kblClass, "mBgDrawer") ?: return null
            val drawerClass = cls("com.sohu.inputmethod.ui.frame.c") ?: return null
            val drawerO = virtual(drawerClass, "o") ?: return null
            val drawerHField = field(drawerClass, "h") ?: return null

            val themeOpClass = cls("com.sogou.theme.operation.IThemeOpProvider") ?: return null
            val themeOpPlaying = virtual(themeOpClass, "isChangeAnimIsPlaying") ?: return null

            val videoClass = cls("com.sohu.inputmethod.wallpaper.videotheme.VideoThemePlayer") ?: return null
            val videoS = staticMethod(videoClass, "s") ?: return null
            val videoV = virtual(videoClass, "v") ?: return null

            val gyroClass = cls("com.sohu.inputmethod.wallpaper.gyroscopetheme.a") ?: return null
            val gyroStateField = field(gyroClass, "k")?.takeIf { it.type == java.lang.Integer.TYPE } ?: return null

            val cornerClass = cls("com.sohu.inputmethod.ui.CornerRelativeLayout") ?: return null
            val cornerRadiusField = field(cornerClass, "mCornerRadius") ?: return null
            val cornerArrayField = field(cornerClass, "mCornerRadiusArray") ?: return null
            if (cornerRadiusField.type != java.lang.Float.TYPE) return null
            if (cornerArrayField.type != FloatArray::class.java) return null

            val gameStaticField = cls("com.sogou.bu.basic.h")?.let { game ->
                field(game, "a")?.takeIf { it.type == java.lang.Boolean.TYPE }
            }

            val methods = listOf(
                getInstance, isFullScreenHw, isGameKeyboardMode,
                windowDGet, windowDF, windowDV, flxFloat, windowFGet, windowFC,
                drawerO, themeOpPlaying, videoS, videoV,
            )
            if (methods.any { !isBooleanOrFactory(it) }) return null
            return GlassSignalProbe(
                getInstance, inputViewTypeField, isFullScreenHw, isGameKeyboardMode,
                windowDGet, windowDF, windowDV, flxFloat, windowFGet, windowFC,
                kblDrawerField, drawerO, drawerHField, themeOpPlaying,
                videoS, videoV, gyroStateField, cornerRadiusField, cornerArrayField, gameStaticField,
            )
        }

        private fun isBooleanOrFactory(method: Method): Boolean = !method.returnType.isPrimitive ||
            method.returnType == java.lang.Boolean.TYPE
    }
}
