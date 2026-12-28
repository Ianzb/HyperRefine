/*
 * Adapted from HyperChanger (https://github.com/ColdP/HyperChanger)
 * Copyright (C) 2026 btm_m
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 */
package cn.ianzb.hyperrefine.hook.systemui.power

import android.annotation.SuppressLint
import android.app.BroadcastOptions
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.Window
import android.widget.FrameLayout
import android.widget.TextView
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.systemui.PluginLoader
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.requireMethod
import io.github.libxposed.api.XposedInterface.ExceptionMode
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * 电源菜单多滑条功能。
 *
 * 目标为 MIUISystemUIPlugin 内的 `MiuiGlobalActionsDialog` / `SliderView`：
 * - 左滑条：上滑进入 Recovery，下滑进入 Fastboot（bootloader）；
 * - 右滑条：上滑进入 Fastbootd，下滑进入 EDL；
 * - 任一动作都先弹出程序化确认浮层，确认后先尝试 `PowerManager.reboot(String)`；
 *   系统界面没有 `REBOOT` 权限时，经定向有序广播交由已授权 Root 的 HyperRefine App
 *   进程执行白名单内的底层重启命令；
 * - 反射解析不完整时整体放弃安装，保持原生电源菜单。
 */
class PowerMenuSlidersHook : BaseHook() {

    override val key: String = PowerMenuKeys.MULTI_FUNCTION

    /** 按插件 ClassLoader 幂等，避免 PluginLoader 多次分发重复挂载。 */
    private val installedClassLoaders = Collections.synchronizedMap(WeakHashMap<ClassLoader, Boolean>())

    /** 中心滑条 → 额外滑条组；以 View 为弱引用键，关闭对话框时清理。 */
    private val groupsByCenter = Collections.synchronizedMap(WeakHashMap<View, SliderGroup>())

    /** 额外滑条（左 / 右）集合，用于跳过对自身的递归处理与模糊动画。 */
    private val auxiliarySliders = Collections.synchronizedMap(WeakHashMap<View, Boolean>())

    private val warnings = ConcurrentHashMap.newKeySet<String>()

    override fun init() {
        val systemClassLoader = target.classLoader ?: return
        PluginLoader.register(key, systemClassLoader) { pluginClassLoader ->
            install(pluginClassLoader)
        }
    }

    private fun install(classLoader: ClassLoader) {
        synchronized(installedClassLoaders) {
            if (installedClassLoaders[classLoader] == true) return
            installedClassLoaders[classLoader] = true
        }
        val binding = resolve(classLoader) ?: return
        runCatching {
            installSliderHooks(binding)
            installDialogHooks(binding)
            HookHelper.log("$tag: installed power menu extra slider hooks")
        }.onFailure {
            HookHelper.log("$tag: install failed, native power menu kept", it)
        }
    }

    // ---------------- 反射解析（全部必需成员先校验，失败即放弃安装） ----------------

    private fun resolve(pluginClassLoader: ClassLoader): Binding? =
        runCatching {
            val dialogClass = Reflect.findClass(DIALOG_CLASS, pluginClassLoader)
            val sliderClass = Reflect.findClass(SLIDER_CLASS, pluginClassLoader)
            val callbackClass = Reflect.findClass(SLIDER_CALLBACK_CLASS, pluginClassLoader)
            val baseElementClass = Reflect.findClass(SLIDER_BASE_ELEMENT_CLASS, pluginClassLoader)

            val sliderConstructor = sliderClass
                .getDeclaredConstructor(Context::class.java, callbackClass, FrameLayout::class.java)
                .apply { isAccessible = true }

            val contextField = requireField(dialogClass, "mContext")
            val centerSliderField = requireField(dialogClass, "mSliderView")
            val talkbackLayoutField = requireField(dialogClass, "mTalkbackLayout")
            val rootField = requireField(dialogClass, "mRoot")
            require(Context::class.java.isAssignableFrom(contextField.type)) {
                "mContext is not Context: ${contextField.type.name}"
            }
            require(View::class.java.isAssignableFrom(centerSliderField.type)) {
                "mSliderView is not View: ${centerSliderField.type.name}"
            }
            require(FrameLayout::class.java.isAssignableFrom(talkbackLayoutField.type)) {
                "mTalkbackLayout is not FrameLayout: ${talkbackLayoutField.type.name}"
            }
            require(FrameLayout::class.java.isAssignableFrom(rootField.type)) {
                "mRoot is not FrameLayout: ${rootField.type.name}"
            }

            val shutdownTextField = requireField(sliderClass, "mShutdownTextElement")
            val rebootTextField = requireField(sliderClass, "mRebootTextElement")
            require(baseElementClass.isAssignableFrom(shutdownTextField.type)) {
                "mShutdownTextElement type mismatch: ${shutdownTextField.type.name}"
            }
            require(baseElementClass.isAssignableFrom(rebootTextField.type)) {
                "mRebootTextElement type mismatch: ${rebootTextField.type.name}"
            }

            val elementViewField = requireField(baseElementClass, "mView")
            require(View::class.java.isAssignableFrom(elementViewField.type)) {
                "BaseElement.mView is not View: ${elementViewField.type.name}"
            }
            val elementWidthField = requireField(baseElementClass, "mWidth")
            require(elementWidthField.type == Int::class.javaPrimitiveType) {
                "BaseElement.mWidth is not int: ${elementWidthField.type.name}"
            }
            val elementLeftField = requireField(baseElementClass, "mLeft")
            require(elementLeftField.type == Int::class.javaPrimitiveType) {
                "BaseElement.mLeft is not int: ${elementLeftField.type.name}"
            }

            val initViewsMethod = dialogClass.requireMethod("initViews")
            val sliderViewDismissMethod = dialogClass.requireMethod("sliderViewDismiss")
            val showMethod = sliderClass.requireMethod("show", Window::class.java)
            val dismissMethod = sliderClass.requireMethod("dismiss")
            val dismissWithoutAnimationMethod = sliderClass.requireMethod("dismissWithoutAnimation")
            val startBlurMethod = sliderClass.requireMethod(
                "startBlurAnim",
                Float::class.javaPrimitiveType!!,
                Float::class.javaPrimitiveType!!,
                Int::class.javaPrimitiveType!!,
            )

            Binding(
                callbackClass = callbackClass,
                sliderConstructor = sliderConstructor,
                contextField = contextField,
                centerSliderField = centerSliderField,
                talkbackLayoutField = talkbackLayoutField,
                rootField = rootField,
                useMaterialField = dialogClass.fieldOrNull("mUseBionicsMaterialBackground")
                    ?.takeIf { it.type == Boolean::class.javaPrimitiveType },
                darkField = sliderClass.fieldOrNull("mDark")
                    ?.takeIf { FrameLayout::class.java.isAssignableFrom(it.type) },
                rootAlphaField = sliderClass.fieldOrNull("mRootAlpha")
                    ?.takeIf { it.type == Float::class.javaPrimitiveType },
                sliderWidthField = sliderClass.fieldOrNull("mSliderWidth")
                    ?.takeIf { it.type == Int::class.javaPrimitiveType },
                shutdownTextField = shutdownTextField,
                rebootTextField = rebootTextField,
                elementViewField = elementViewField,
                elementWidthField = elementWidthField,
                elementLeftField = elementLeftField,
                showMethod = showMethod,
                dismissMethod = dismissMethod,
                dismissWithoutAnimationMethod = dismissWithoutAnimationMethod,
                startBlurMethod = startBlurMethod,
                initViewsMethod = initViewsMethod,
                sliderViewDismissMethod = sliderViewDismissMethod,
                dismissDialogMethod = dialogClass.methodOrNull("dismiss", Int::class.javaPrimitiveType!!),
                setUseMaterialMethod = sliderClass.methodOrNull(
                    "setUseMaterialBackground",
                    Boolean::class.javaPrimitiveType!!,
                ),
                setBorderDrawableMethod = sliderClass.methodsNamed("setBorderDrawable")
                    .firstOrNull { it.parameterCount == 1 },
            )
        }.getOrElse { error ->
            HookHelper.log("$tag: power menu signatures unresolved, abort install", error)
            null
        }

    // ---------------- SliderView hook ----------------

    private fun installSliderHooks(binding: Binding) {
        HookHelper.deoptimize(binding.showMethod)
        HookHelper.intercept(binding.showMethod, mode = ExceptionMode.PROTECTIVE) { chain ->
            val result = chain.proceed()
            try {
                val center = chain.thisObject as? View
                if (center == null || auxiliarySliders.containsKey(center)) return@intercept result
                if (!isEnabled()) return@intercept result
                val window = chain.getArg(0) as? Window ?: return@intercept result
                val group = groupsByCenter[center] ?: return@intercept result
                group.window = window
                group.all().forEach { it.alpha = 1f }
                runCatching { binding.showMethod.invoke(group.left, window) }
                    .onFailure { warnOnce("show-left", "$tag: show left slider failed", it) }
                runCatching { binding.showMethod.invoke(group.right, window) }
                    .onFailure { warnOnce("show-right", "$tag: show right slider failed", it) }
            } catch (t: Throwable) {
                warnOnce("show", "$tag: slider show hook failed", t)
            }
            result
        }

        HookHelper.deoptimize(binding.dismissMethod)
        HookHelper.intercept(binding.dismissMethod, mode = ExceptionMode.PROTECTIVE) { chain ->
            val result = chain.proceed()
            try {
                val center = chain.thisObject as? View
                if (center == null || auxiliarySliders.containsKey(center)) return@intercept result
                val group = groupsByCenter[center] ?: return@intercept result
                runCatching { binding.dismissMethod.invoke(group.left) }
                    .onFailure { warnOnce("dismiss-left", "$tag: dismiss left slider failed", it) }
                runCatching { binding.dismissMethod.invoke(group.right) }
                    .onFailure { warnOnce("dismiss-right", "$tag: dismiss right slider failed", it) }
            } catch (t: Throwable) {
                warnOnce("dismiss", "$tag: slider dismiss hook failed", t)
            }
            result
        }

        HookHelper.deoptimize(binding.dismissWithoutAnimationMethod)
        HookHelper.intercept(binding.dismissWithoutAnimationMethod, mode = ExceptionMode.PROTECTIVE) { chain ->
            val result = chain.proceed()
            try {
                val center = chain.thisObject as? View
                if (center == null || auxiliarySliders.containsKey(center)) return@intercept result
                val group = groupsByCenter[center] ?: return@intercept result
                runCatching { binding.dismissWithoutAnimationMethod.invoke(group.left) }
                    .onFailure { warnOnce("dismiss-no-anim-left", "$tag: dismiss left slider failed", it) }
                runCatching { binding.dismissWithoutAnimationMethod.invoke(group.right) }
                    .onFailure { warnOnce("dismiss-no-anim-right", "$tag: dismiss right slider failed", it) }
            } catch (t: Throwable) {
                warnOnce("dismiss-no-anim", "$tag: slider dismissWithoutAnimation hook failed", t)
            }
            result
        }

        HookHelper.deoptimize(binding.startBlurMethod)
        HookHelper.intercept(binding.startBlurMethod, mode = ExceptionMode.PROTECTIVE) { chain ->
            val view = chain.thisObject as? View
            if (view != null && auxiliarySliders.containsKey(view)) {
                return@intercept null
            }
            chain.proceed()
        }
    }

    // ---------------- MiuiGlobalActionsDialog hook ----------------

    private fun installDialogHooks(binding: Binding) {
        // 先挂清理钩子，保证只要额外滑条有机会被创建，关闭时一定有对应清理。
        HookHelper.deoptimize(binding.sliderViewDismissMethod)
        HookHelper.intercept(binding.sliderViewDismissMethod, mode = ExceptionMode.PROTECTIVE) { chain ->
            runCatching { cleanupDialog(chain.thisObject, binding) }
                .onFailure { warnOnce("cleanup", "$tag: dialog cleanup failed", it) }
            chain.proceed()
        }

        HookHelper.deoptimize(binding.initViewsMethod)
        HookHelper.intercept(binding.initViewsMethod, mode = ExceptionMode.PROTECTIVE) { chain ->
            val result = chain.proceed()
            if (isEnabled()) {
                runCatching { attachExtraSliders(chain.thisObject, binding) }
                    .onFailure { warnOnce("attach", "$tag: attach extra sliders failed", it) }
            }
            result
        }
    }

    private fun attachExtraSliders(dialog: Any?, binding: Binding) {
        if (dialog == null) return
        val context = binding.contextField.get(dialog) as? Context ?: return
        val talkbackLayout = binding.talkbackLayoutField.get(dialog) as? FrameLayout ?: return
        val centerSlider = binding.centerSliderField.get(dialog) as? View ?: return
        if (groupsByCenter.containsKey(centerSlider)) return
        val centerLp = centerSlider.layoutParams as? FrameLayout.LayoutParams ?: return

        val leftTopLabel = PowerMenuPolicy.labelFor(PowerMenuSlider.LEFT, 0) ?: return
        val leftBottomLabel = PowerMenuPolicy.labelFor(PowerMenuSlider.LEFT, 1) ?: return
        val rightTopLabel = PowerMenuPolicy.labelFor(PowerMenuSlider.RIGHT, 0) ?: return
        val rightBottomLabel = PowerMenuPolicy.labelFor(PowerMenuSlider.RIGHT, 1) ?: return

        val useMaterial = runCatching { binding.useMaterialField?.getBoolean(dialog) ?: false }
            .getOrDefault(false)
        val realDark = runCatching { binding.darkField?.get(centerSlider) as? FrameLayout }
            .getOrNull()
            ?: FrameLayout(context)
        val sliderWidth = runCatching { binding.sliderWidthField?.getInt(centerSlider) }
            .getOrNull()
            ?.takeIf { it > 0 }
            ?: centerLp.width.takeIf { it > 0 }
            ?: (DEFAULT_SLIDER_WIDTH_DP * context.resources.displayMetrics.density).roundToInt()

        val overlaySlot = OverlaySlot()
        val callbackLoader = binding.callbackClass.classLoader
            ?: binding.sliderConstructor.declaringClass.classLoader
            ?: ClassLoader.getSystemClassLoader()
        val leftCallback = createSliderCallback(callbackLoader, binding.callbackClass) { mode ->
            handleSliderAction(
                slider = PowerMenuSlider.LEFT,
                mode = mode,
                dialog = dialog,
                context = context,
                centerSlider = centerSlider,
                binding = binding,
                slot = overlaySlot,
            )
        }
        val rightCallback = createSliderCallback(callbackLoader, binding.callbackClass) { mode ->
            handleSliderAction(
                slider = PowerMenuSlider.RIGHT,
                mode = mode,
                dialog = dialog,
                context = context,
                centerSlider = centerSlider,
                binding = binding,
                slot = overlaySlot,
            )
        }

        val leftSlider = binding.sliderConstructor.newInstance(context, leftCallback, realDark) as? FrameLayout
            ?: return
        val rightSlider = binding.sliderConstructor.newInstance(context, rightCallback, realDark) as? FrameLayout
            ?: return

        configureExtraSlider(
            context = context,
            slider = leftSlider,
            centerSlider = centerSlider,
            sliderWidth = sliderWidth,
            useMaterial = useMaterial,
            binding = binding,
            topLabel = leftTopLabel,
            bottomLabel = leftBottomLabel,
        )
        configureExtraSlider(
            context = context,
            slider = rightSlider,
            centerSlider = centerSlider,
            sliderWidth = sliderWidth,
            useMaterial = useMaterial,
            binding = binding,
            topLabel = rightTopLabel,
            bottomLabel = rightBottomLabel,
        )

        val rootAlphaField = binding.rootAlphaField
        val preDrawListener = ViewTreeObserver.OnPreDrawListener {
            try {
                val darkAlpha = realDark.alpha
                if (darkAlpha <= 0.01f) {
                    if (centerSlider.alpha != 1f) centerSlider.alpha = 1f
                    if (leftSlider.alpha != 1f) leftSlider.alpha = 1f
                    if (rightSlider.alpha != 1f) rightSlider.alpha = 1f
                } else if (rootAlphaField != null) {
                    val cAlpha = runCatching { rootAlphaField.getFloat(centerSlider) }.getOrDefault(0f)
                    val lAlpha = runCatching { rootAlphaField.getFloat(leftSlider) }.getOrDefault(0f)
                    val rAlpha = runCatching { rootAlphaField.getFloat(rightSlider) }.getOrDefault(0f)
                    val active = when {
                        lAlpha >= cAlpha && lAlpha >= rAlpha && lAlpha > 0.01f -> leftSlider
                        rAlpha >= cAlpha && rAlpha >= lAlpha && rAlpha > 0.01f -> rightSlider
                        cAlpha > 0.01f -> centerSlider
                        else -> null
                    }
                    if (active != null) {
                        val otherAlpha = (1f - darkAlpha * 1.5f).coerceIn(0f, 1f)
                        if (active !== centerSlider && centerSlider.alpha != otherAlpha) {
                            centerSlider.alpha = otherAlpha
                        }
                        if (active !== leftSlider && leftSlider.alpha != otherAlpha) {
                            leftSlider.alpha = otherAlpha
                        }
                        if (active !== rightSlider && rightSlider.alpha != otherAlpha) {
                            rightSlider.alpha = otherAlpha
                        }
                    }
                }
            } catch (t: Throwable) {
                warnOnce("predraw", "$tag: preDraw failed", t)
            }
            true
        }

        val layoutChangeListener = View.OnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            try {
                val currentWidth = (right - left).takeIf { it > 0 } ?: sliderWidth
                applyHorizontalPlacement(
                    context = context,
                    talkbackLayout = talkbackLayout,
                    centerSlider = centerSlider,
                    leftSlider = leftSlider,
                    rightSlider = rightSlider,
                    sliderWidth = currentWidth,
                )
                if (bottom > top) {
                    alignVerticalBounds(leftSlider, top, bottom)
                    alignVerticalBounds(rightSlider, top, bottom)
                }
            } catch (t: Throwable) {
                warnOnce("layout-change", "$tag: layout change failed", t)
            }
        }

        val group = SliderGroup(
            center = centerSlider,
            left = leftSlider,
            right = rightSlider,
            talkbackLayout = talkbackLayout,
            dark = realDark,
            overlaySlot = overlaySlot,
            preDrawListener = preDrawListener,
            layoutChangeListener = layoutChangeListener,
        )

        val leftLp = FrameLayout.LayoutParams(centerLp)
        val rightLp = FrameLayout.LayoutParams(centerLp)
        talkbackLayout.addView(leftSlider, leftLp)
        talkbackLayout.addView(rightSlider, rightLp)
        val observer = talkbackLayout.viewTreeObserver
        if (observer.isAlive) observer.addOnPreDrawListener(preDrawListener)
        centerSlider.addOnLayoutChangeListener(layoutChangeListener)
        auxiliarySliders[leftSlider] = true
        auxiliarySliders[rightSlider] = true
        groupsByCenter[centerSlider] = group
        applyHorizontalPlacement(
            context = context,
            talkbackLayout = talkbackLayout,
            centerSlider = centerSlider,
            leftSlider = leftSlider,
            rightSlider = rightSlider,
            sliderWidth = sliderWidth,
        )
    }

    private fun cleanupDialog(dialog: Any?, binding: Binding) {
        if (dialog == null) return
        val centerSlider = binding.centerSliderField.get(dialog) as? View ?: return
        val group = groupsByCenter.remove(centerSlider) ?: return
        cleanupGroup(group, restoreMenu = false)
    }

    private fun restoreNativeMenu(centerSlider: View) {
        val group = groupsByCenter.remove(centerSlider) ?: return
        cleanupGroup(group, restoreMenu = true)
    }

    /**
     * 取消特殊分区确认后重建左右滑条。
     *
     * 触发一次动作后，原生 SliderView 已把自己的元素收起并淡出；取消确认时不能只保留
     * 中心滑条，需要移除旧滑条并重新创建、按原 Window 重新 show，恢复完整电源菜单。
     */
    private fun reopenExtraSliders(dialog: Any, centerSlider: View, binding: Binding) {
        val previous = groupsByCenter.remove(centerSlider) ?: return
        val window = previous.window
        cleanupGroup(previous, restoreMenu = true)
        if (window == null) return
        attachExtraSliders(dialog, binding)
        val fresh = groupsByCenter[centerSlider] ?: return
        fresh.window = window
        runCatching { binding.showMethod.invoke(fresh.left, window) }
            .onFailure { warnOnce("reopen-left", "$tag: reopen left slider failed", it) }
        runCatching { binding.showMethod.invoke(fresh.right, window) }
            .onFailure { warnOnce("reopen-right", "$tag: reopen right slider failed", it) }
    }

    private fun cleanupGroup(group: SliderGroup, restoreMenu: Boolean) {
        runCatching {
            val observer = group.talkbackLayout.viewTreeObserver
            if (observer.isAlive) observer.removeOnPreDrawListener(group.preDrawListener)
        }.onFailure {
            warnOnce("predraw-remove", "$tag: remove preDraw listener failed", it)
        }
        runCatching { group.center.removeOnLayoutChangeListener(group.layoutChangeListener) }
            .onFailure {
                warnOnce("layout-remove", "$tag: remove layout listener failed", it)
            }
        auxiliarySliders.remove(group.left)
        auxiliarySliders.remove(group.right)
        group.overlaySlot.clear()
        if (restoreMenu) {
            runCatching { (group.left.parent as? ViewGroup)?.removeView(group.left) }
                .onFailure { warnOnce("remove-left", "$tag: remove left slider failed", it) }
            runCatching { (group.right.parent as? ViewGroup)?.removeView(group.right) }
                .onFailure { warnOnce("remove-right", "$tag: remove right slider failed", it) }
            runCatching { if (group.center.alpha != 1f) group.center.alpha = 1f }
                .onFailure { warnOnce("restore-center", "$tag: restore center slider failed", it) }
            runCatching { if (group.dark.alpha != 0f) group.dark.alpha = 0f }
                .onFailure { warnOnce("restore-dark", "$tag: restore dark backdrop failed", it) }
        }
    }

    private fun handleSliderAction(
        slider: PowerMenuSlider,
        mode: Int,
        dialog: Any,
        context: Context,
        centerSlider: View,
        binding: Binding,
        slot: OverlaySlot,
    ) {
        try {
            if (!isEnabled()) {
                restoreNativeMenu(centerSlider)
                return
            }
            val reason = PowerMenuPolicy.reasonFor(slider, mode)
            if (reason == null) {
                // 未定义的滑动方向：不弹确认、不重启；恢复宿主中心滑条状态，
                // 避免额外滑条已完成的收起动画把遮罩留在不透明状态。
                restoreNativeMenu(centerSlider)
                return
            }
            if (!PowerMenuPolicy.requiresConfirmation(reason)) return
            if (!groupsByCenter.containsKey(centerSlider)) return
            if (slot.isShowing()) return
            val root = binding.rootField.get(dialog) as? FrameLayout
            if (root == null) {
                warnOnce("root", "$tag: mRoot unavailable, skip confirmation", null)
                return
            }
            val overlay = PowerMenuConfirmOverlay.showConfirmation(
                root = root,
                dialog = dialog,
                reason = reason,
                context = context,
                dismissDialog = binding.dismissDialogMethod,
                onCancel = { reopenExtraSliders(dialog, centerSlider, binding) },
            )
            if (overlay != null) slot.put(overlay)
        } catch (t: Throwable) {
            warnOnce("action-$slider-$mode", "$tag: action handling failed", t)
        }
    }

    // ---------------- 额外滑条视图配置 ----------------

    @SuppressLint("ClickableViewAccessibility")
    private fun configureExtraSlider(
        context: Context,
        slider: FrameLayout,
        centerSlider: View,
        sliderWidth: Int,
        useMaterial: Boolean,
        binding: Binding,
        topLabel: String,
        bottomLabel: String,
    ) {
        slider.clipChildren = false
        slider.clipToPadding = false
        runCatching { binding.setUseMaterialMethod?.invoke(slider, useMaterial) }
            .onFailure { warnOnce("use-material", "$tag: setUseMaterialBackground failed", it) }

        runCatching {
            val clonedBg = centerSlider.background?.constantState?.newDrawable(context.resources)?.mutate()
            if (clonedBg != null) {
                clonedBg.alpha = 0
                slider.background = clonedBg
            }
        }.onFailure {
            warnOnce("clone-bg", "$tag: clone center slider background failed", it)
        }

        if (useMaterial) {
            binding.setBorderDrawableMethod?.let { method ->
                applyBorderDrawable(context, slider, method)
            }
        }

        slider.setOnTouchListener { _, _ -> true }

        updateTextElement(
            element = runCatching { binding.shutdownTextField.get(slider) }.getOrNull(),
            label = topLabel,
            sliderWidth = sliderWidth,
            binding = binding,
        )
        updateTextElement(
            element = runCatching { binding.rebootTextField.get(slider) }.getOrNull(),
            label = bottomLabel,
            sliderWidth = sliderWidth,
            binding = binding,
        )
    }

    private fun updateTextElement(
        element: Any?,
        label: String,
        sliderWidth: Int,
        binding: Binding,
    ) {
        if (element == null) return
        runCatching {
            val textView = binding.elementViewField.get(element) as? TextView ?: return
            textView.isSingleLine = true
            textView.text = label
            val textWidth = ceil(textView.paint.measureText(label).toDouble()).toInt() + 2
            binding.elementWidthField.setInt(element, textWidth)
            binding.elementLeftField.setInt(element, (sliderWidth - textWidth) / 2)
        }.onFailure {
            warnOnce("update-text", "$tag: update extra slider text failed", it)
        }
    }

    private fun applyBorderDrawable(
        context: Context,
        slider: FrameLayout,
        setBorderDrawableMethod: Method,
    ) {
        runCatching {
            val loader = slider.javaClass.classLoader ?: return
            val utilClass = loader.loadClass(GLOBAL_ACTIONS_UTIL_CLASS)
            val res = context.resources
            val pkg = context.packageName
            val arrayId = res.getIdentifier("slider_border_gradient_colors", "array", pkg)
            val widthId = res.getIdentifier("slider_border_width", "dimen", pkg)
            val radiusId = res.getIdentifier("slider_border_radius", "dimen", pkg)
            val colorBgId = res.getIdentifier("color_progress_bg", "color", pkg)
                .takeIf { it != 0 }
                ?: runCatching {
                    loader.loadClass("miui.systemui.quicksettings.common.R\$color")
                        .getField("color_progress_bg")
                        .getInt(null)
                }.getOrDefault(0)
            if (arrayId == 0 || widthId == 0 || radiusId == 0 || colorBgId == 0) return

            val getColorArray = utilClass.getDeclaredMethod(
                "getColorArray",
                Resources::class.java,
                Int::class.javaPrimitiveType!!,
            ).apply { isAccessible = true }
            val colors = getColorArray.invoke(null, res, arrayId) as? IntArray ?: return

            val addBorder = utilClass.getDeclaredMethod(
                "addBorder",
                View::class.java,
                Int::class.javaPrimitiveType!!,
                IntArray::class.java,
                Int::class.javaPrimitiveType!!,
                Int::class.javaPrimitiveType!!,
            ).apply { isAccessible = true }
            val border = addBorder.invoke(null, slider, colorBgId, colors, widthId, radiusId) ?: return
            runCatching {
                border.javaClass.getMethod("setAlpha", Int::class.javaPrimitiveType!!).invoke(border, 0)
            }.onFailure {
                warnOnce("border-alpha", "$tag: reset border alpha failed", it)
            }
            setBorderDrawableMethod.invoke(slider, border)
        }.onFailure {
            warnOnce("border", "$tag: apply border drawable failed", it)
        }
    }

    private fun applyHorizontalPlacement(
        context: Context,
        talkbackLayout: View,
        centerSlider: View,
        leftSlider: View,
        rightSlider: View,
        sliderWidth: Int,
    ) {
        val density = context.resources.displayMetrics.density
        val parentWidth = talkbackLayout.width.takeIf { it > 0 }
            ?: context.resources.displayMetrics.widthPixels
        val centerLeft = if (centerSlider.width > 0) centerSlider.left else (parentWidth - sliderWidth) / 2
        val desiredGap = (sliderWidth * 0.28f).roundToInt()
            .coerceIn((8f * density).roundToInt(), (28f * density).roundToInt())
        val outerMargin = (12f * density).roundToInt()
        val minGap = (4f * density).roundToInt()
        val maxGapLeft = (centerLeft - outerMargin - sliderWidth).coerceAtLeast(minGap)
        val maxGapRight = (parentWidth - (centerLeft + sliderWidth) - outerMargin - sliderWidth)
            .coerceAtLeast(minGap)
        val gap = desiredGap.coerceAtMost(minOf(maxGapLeft, maxGapRight))
        val offset = (sliderWidth + gap).toFloat()

        if (leftSlider.translationX != -offset) {
            leftSlider.translationX = -offset
        }
        if (rightSlider.translationX != offset) {
            rightSlider.translationX = offset
        }
    }

    private fun alignVerticalBounds(slider: View, top: Int, bottom: Int) {
        if (slider.top != top || slider.bottom != bottom) {
            slider.layout(slider.left, top, slider.right, bottom)
        }
    }

    private fun createSliderCallback(
        classLoader: ClassLoader,
        callbackClass: Class<*>,
        onAction: (Int) -> Unit,
    ): Any = Proxy.newProxyInstance(classLoader, arrayOf(callbackClass)) { proxy, method, args ->
        try {
            when (method.name) {
                "action" -> {
                    val mode = (args?.getOrNull(0) as? Int) ?: -1
                    onAction(mode)
                    null
                }
                "onConfigChanged", "sliderViewDismiss", "textViewAlphaAnimator" -> null
                "equals" -> proxy === args?.getOrNull(0)
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "PowerMenuExtraSliderCallback@${System.identityHashCode(proxy)}"
                else -> null
            }
        } catch (t: Throwable) {
            warnOnce("callback-${method.name}", "$tag: slider callback ${method.name} failed", t)
            null
        }
    }

    private fun isEnabled(): Boolean = HookPrefs.getBoolean(PowerMenuKeys.MULTI_FUNCTION, false)

    private fun warnOnce(label: String, message: String, error: Throwable?) {
        if (!warnings.add(label)) return
        if (error != null) HookHelper.log(message, error) else HookHelper.log(message)
    }

    // ---------------- 内部状态 ----------------

    /** 保存当前对话框确认浮层引用，供取消 / 关闭清理。 */
    private class OverlaySlot {
        private var view: View? = null

        fun isShowing(): Boolean = view?.parent != null

        fun put(overlay: View?) {
            clear()
            view = overlay
        }

        fun clear() {
            val current = view ?: return
            view = null
            PowerMenuConfirmOverlay.remove(current)
        }
    }

    private class SliderGroup(
        val center: View,
        val left: FrameLayout,
        val right: FrameLayout,
        val talkbackLayout: FrameLayout,
        val dark: FrameLayout,
        val overlaySlot: OverlaySlot,
        val preDrawListener: ViewTreeObserver.OnPreDrawListener,
        val layoutChangeListener: View.OnLayoutChangeListener,
    ) {
        var window: Window? = null

        fun all(): List<View> = listOf(center, left, right)
    }

    private class Binding(
        val callbackClass: Class<*>,
        val sliderConstructor: Constructor<*>,
        val contextField: Field,
        val centerSliderField: Field,
        val talkbackLayoutField: Field,
        val rootField: Field,
        val useMaterialField: Field?,
        val darkField: Field?,
        val rootAlphaField: Field?,
        val sliderWidthField: Field?,
        val shutdownTextField: Field,
        val rebootTextField: Field,
        val elementViewField: Field,
        val elementWidthField: Field,
        val elementLeftField: Field,
        val showMethod: Method,
        val dismissMethod: Method,
        val dismissWithoutAnimationMethod: Method,
        val startBlurMethod: Method,
        val initViewsMethod: Method,
        val sliderViewDismissMethod: Method,
        val dismissDialogMethod: Method?,
        val setUseMaterialMethod: Method?,
        val setBorderDrawableMethod: Method?,
    )

    private companion object {
        const val DIALOG_CLASS = "com.android.systemui.miui.globalactions.MiuiGlobalActionsDialog"
        const val SLIDER_CLASS = "com.android.systemui.miui.globalactions.SliderView"
        const val SLIDER_CALLBACK_CLASS = "com.android.systemui.miui.globalactions.SliderView\$Callback"
        const val SLIDER_BASE_ELEMENT_CLASS = "com.android.systemui.miui.globalactions.SliderView\$BaseElement"
        const val GLOBAL_ACTIONS_UTIL_CLASS = "com.android.systemui.miui.globalactions.Util"
        const val DEFAULT_SLIDER_WIDTH_DP = 96f
    }
}

private fun requireField(clazz: Class<*>, name: String): Field =
    clazz.fieldOrNull(name) ?: throw NoSuchFieldException("${clazz.name}#$name")

internal enum class RebootFailure { ROOT_UNAVAILABLE, FAILED }

/**
 * 后台线程先尝试 `PowerManager.reboot(reason)`；系统界面缺少 `REBOOT` 权限或调用失败时，
 * 经定向有序广播交给 HyperRefine App 进程的 Root 桥接执行白名单重启命令并等待结果。
 * 失败记录日志并回调 [onFailure]，由确认浮层提示。
 */
internal fun rebootWithReason(
    context: Context,
    reason: String,
    onFailure: ((RebootFailure) -> Unit)? = null,
) {
    val appContext = runCatching { context.applicationContext ?: context }.getOrDefault(context)
    val started = runCatching {
        val worker = Thread({
            val ok = runCatching {
                val powerManager = appContext.getSystemService(PowerManager::class.java)
                if (powerManager == null) {
                    HookHelper.log("PowerMenuSlidersHook: PowerManager unavailable for reason=$reason")
                    false
                } else {
                    powerManager.reboot(reason)
                    true
                }
            }.onFailure {
                if (it is SecurityException) {
                    HookHelper.log(
                        "PowerMenuSlidersHook: PowerManager.reboot($reason) rejected " +
                            "(${it.javaClass.simpleName}: ${it.message}); using root bridge",
                    )
                } else {
                    HookHelper.log("PowerMenuSlidersHook: reboot($reason) failed", it)
                }
            }.getOrDefault(false)
            if (ok) return@Thread
            runCatching {
                Handler(Looper.getMainLooper()).post {
                    requestRootReboot(appContext, reason, onFailure)
                }
            }.onFailure {
                HookHelper.log("PowerMenuSlidersHook: post root bridge request failed", it)
                dispatchRebootFailure(onFailure, RebootFailure.FAILED)
            }
        }, "HyperRefine-PowerMenuReboot")
        worker.isDaemon = true
        worker.start()
    }.onFailure {
        HookHelper.log("PowerMenuSlidersHook: reboot worker start failed", it)
    }
    if (started.isFailure) dispatchRebootFailure(onFailure, RebootFailure.FAILED)
}

private fun requestRootReboot(
    context: Context,
    reason: String,
    onFailure: ((RebootFailure) -> Unit)?,
) {
    if (!PowerMenuPolicy.isValidReason(reason)) {
        HookHelper.log("PowerMenuSlidersHook: unsupported reboot reason=$reason")
        dispatchRebootFailure(onFailure, RebootFailure.FAILED)
        return
    }
    val mainHandler = Handler(Looper.getMainLooper())
    val finished = AtomicBoolean(false)
    var timeoutRunnable: Runnable? = null
    val finish: (RebootFailure?) -> Unit = { failure ->
        if (finished.compareAndSet(false, true)) {
            timeoutRunnable?.let(mainHandler::removeCallbacks)
            if (failure != null) dispatchRebootFailure(onFailure, failure)
        }
    }
    val timeout = Runnable {
        if (finished.compareAndSet(false, true)) {
            HookHelper.log("PowerMenuSlidersHook: root reboot bridge timed out for reason=$reason")
            dispatchRebootFailure(onFailure, RebootFailure.FAILED)
        }
    }
    timeoutRunnable = timeout
    val resultReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val code = resultCode
            if (code == PowerMenuRebootContract.RESULT_OK) {
                HookHelper.log("PowerMenuSlidersHook: reboot($reason) handed to root bridge")
                finish(null)
            } else {
                HookHelper.log("PowerMenuSlidersHook: root reboot bridge failed for reason=$reason code=$code")
                val failure = if (code == PowerMenuRebootContract.RESULT_ROOT_UNAVAILABLE) {
                    RebootFailure.ROOT_UNAVAILABLE
                } else {
                    RebootFailure.FAILED
                }
                finish(failure)
            }
        }
    }
    mainHandler.postDelayed(timeout, PowerMenuRebootContract.RESULT_TIMEOUT_MS)
    val sent = runCatching {
        val intent = Intent(PowerMenuRebootContract.ACTION_REBOOT_REQUEST)
            .setComponent(
                ComponentName(
                    PowerMenuRebootContract.MODULE_PACKAGE,
                    PowerMenuRebootContract.RECEIVER_CLASS,
                ),
            )
            .putExtra(
                PowerMenuRebootContract.EXTRA_SOURCE_PACKAGE,
                PowerMenuRebootContract.SOURCE_PACKAGE,
            )
            .putExtra(PowerMenuRebootContract.EXTRA_REASON, reason)
            .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES or Intent.FLAG_RECEIVER_FOREGROUND)
        val options = BroadcastOptions.makeBasic().apply {
            setShareIdentityEnabled(true)
        }
        context.sendOrderedBroadcast(
            intent,
            null,
            options.toBundle(),
            resultReceiver,
            mainHandler,
            PowerMenuRebootContract.RESULT_REJECTED,
            null,
            null,
        )
        true
    }.onFailure {
        HookHelper.log("PowerMenuSlidersHook: send root bridge request failed", it)
    }.getOrDefault(false)
    if (!sent) {
        finished.set(true)
        mainHandler.removeCallbacks(timeout)
        dispatchRebootFailure(onFailure, RebootFailure.FAILED)
    }
}

private fun dispatchRebootFailure(
    onFailure: ((RebootFailure) -> Unit)?,
    failure: RebootFailure,
) {
    if (onFailure == null) return
    val deliver: () -> Unit = {
        runCatching { onFailure(failure) }.onFailure {
            HookHelper.log("PowerMenuSlidersHook: reboot failure callback failed", it)
        }
    }
    if (Looper.myLooper() == Looper.getMainLooper()) {
        deliver()
    } else {
        runCatching {
            Handler(Looper.getMainLooper()).post { deliver() }
        }.onFailure {
            HookHelper.log("PowerMenuSlidersHook: post reboot failure failed", it)
        }
    }
}
