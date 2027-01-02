/*
 * Adapted from HyperChanger (https://github.com/ColdP/HyperChanger)
 * Copyright (C) 2026 btm_m
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 *
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package cn.ianzb.hyperrefine.hook.securitycenter.sidebar

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Parcelable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/** Geometry and the optional bottom button only; shared sidebar glass keeps its owner. */
class SidebarShapeHook(
    private val enabledKeys: List<String>,
) : BaseHook() {
    override val key: String = enabledKeys.first()
    override val keys: List<String> = enabledKeys

    private lateinit var targets: SidebarTargets
    private var cardTypes: Set<String> = emptySet()
    private var settings = SidebarShapeSettings()
    private val cards = Collections.synchronizedMap(WeakHashMap<View, CardState>())
    private val capsules = Collections.synchronizedMap(WeakHashMap<ImageView, Boolean>())
    private val loggedErrors = ConcurrentHashMap.newKeySet<String>()

    private class CardState(var nativeRadius: Float) {
        var background: Drawable? = null
        var radius = Float.NaN
        var provider: ViewOutlineProvider? = null
    }

    override fun init() {
        val loader = target.classLoader ?: return
        settings = readSidebarShapeSettings()
        if (!settings.radiusEnabled && !settings.capsuleButton) return
        targets = runCatching { SidebarTargets.resolve(loader) }.getOrElse {
            logOnce("Could not identify sidebar shape targets (${SidebarTargets.diagnose(loader)})", it)
            return
        }
        val dockType = runCatching { resolveDockType(loader) }
            .onFailure { logOnce("Could not resolve sidebar dock layout", it) }
            .getOrNull()
        cardTypes = setOfNotNull(
            dockType?.name,
            targets.gameMainView,
            targets.brightnessView,
            targets.allAppsPanel,
        )
        attempt("native card outlines") {
            hook(
                loader.loadClass("com.miui.common.utils.n")
                    .getDeclaredMethod("a", View::class.java, Float::class.javaPrimitiveType),
                "native-radius",
            ) { chain ->
                val view = chain.args.getOrNull(0) as? View ?: return@hook chain.proceed()
                val result = chain.proceed()
                runCatching {
                    val radius = chain.args.getOrNull(1) as? Float ?: return@runCatching
                    if (isCard(view)) {
                        register(view).nativeRadius = radius
                        applyRadius(view)
                    }
                }.onFailure { logOnce("Could not apply native card radius", it) }
                result
            }
        }
        if (settings.radiusEnabled) {
            installToolCard(loader, targets.video, targets.videoMaterialMethod, "b")
            installToolCard(loader, targets.conversation, targets.conversationMaterialMethod, "d")
            attempt("all-apps card outline") {
                val material = loader.loadClass(targets.allAppsMaterialHelper)
                val applyMaterial = if (targets.allAppsMaterialHasDockMode) {
                    material.getDeclaredMethod(
                        "c",
                        ViewGroup::class.java,
                        Context::class.java,
                        Boolean::class.javaPrimitiveType,
                    )
                } else {
                    material.getDeclaredMethod("c", ViewGroup::class.java, Context::class.java)
                }
                listOf(
                    applyMaterial,
                    material.getDeclaredMethod("e", View::class.java, Resources::class.java),
                ).forEach { method ->
                    hook(method, "all-apps:${method.name}") { chain ->
                        val view = chain.args.getOrNull(0) as? View
                        runCatching {
                            if (view != null && isCard(view)) register(view)
                        }.onFailure { logOnce("Could not register all-apps card", it) }
                        val result = chain.proceed()
                        runCatching {
                            if (view != null && isCard(view)) applyRadius(view)
                        }.onFailure { logOnce("Could not apply all-apps card radius", it) }
                        result
                    }
                }
            }
            attempt("brightness card outline") {
                hook(loader.loadClass(targets.brightnessView).getDeclaredMethod("e"), "brightness") { chain ->
                    val result = chain.proceed()
                    runCatching {
                        val view = chain.thisObject as? View ?: return@runCatching
                        register(view)
                        applyRadius(view)
                    }.onFailure { logOnce("Could not apply brightness card radius", it) }
                    result
                }
            }
            attempt("final scaled card outlines") {
                val turbo = loader.loadClass(NEWBOX + "TurboLayout")
                hook(
                    turbo.getDeclaredMethod(
                        "onMeasure",
                        Int::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType,
                    ),
                    "measured-cards",
                ) { chain ->
                    val result = chain.proceed()
                    // The existing toolbox owner has now resolved the real transform scale.
                    runCatching {
                        synchronized(cards) { cards.keys.toList() }.forEach(::applyRadius)
                    }.onFailure { logOnce("Could not refresh measured card outlines", it) }
                    result
                }
                val getDock = turbo.getDeclaredMethod("getDockLayout")
                hook(turbo.getDeclaredMethod(targets.turboMaterialRefreshMethod), "dock-material-refresh") { chain ->
                    val result = chain.proceed()
                    runCatching {
                        (getDock.invoke(chain.thisObject) as? View)?.let {
                            register(it)
                            applyRadius(it)
                        }
                    }.onFailure { logOnce("Could not apply dock material radius", it) }
                    result
                }
            }
        }
        if (settings.capsuleButton) installCapsule(loader)
    }

    private fun isCard(view: View) = view.javaClass.name in cardTypes || cards.containsKey(view)

    private fun register(view: View): CardState = synchronized(cards) {
        cards.getOrPut(view) {
            val resource = view.resources.getIdentifier("global_dock_bg_radius", "dimen", "com.miui.securitycenter")
            CardState(
                if (resource == 0) 24f * view.resources.displayMetrics.density
                else view.resources.getDimension(resource),
            )
        }
    }

    private fun installToolCard(loader: ClassLoader, typeName: String, methodName: String, fieldName: String) =
        attempt("tool card outline: $typeName") {
            val type = loader.loadClass(typeName)
            val field = type.getDeclaredField(fieldName).apply { isAccessible = true }
            hook(type.getDeclaredMethod(methodName), "tool:$typeName") { chain ->
                val owner = chain.thisObject ?: return@hook chain.proceed()
                runCatching { (field.get(owner) as? View)?.let(::register) }
                    .onFailure { logOnce("Could not register tool card", it) }
                val result = chain.proceed()
                runCatching {
                    (field.get(owner) as? View)?.let {
                        register(it)
                        applyRadius(it)
                    }
                }.onFailure { logOnce("Could not apply tool card radius", it) }
                result
            }
        }

    private fun effectiveRadius(view: View, width: Int, height: Int): Float {
        var scale = 1f
        var parent = view.parent
        while (parent is View) {
            if (parent is SidebarToolboxScaleLayout) {
                scale = parent.fit.scale.takeIf { it > 0f } ?: 1f
                break
            }
            parent = parent.parent
        }
        val baseline = register(view).nativeRadius
        val requested = sidebarAdjustedRadius(baseline, settings.radius, view.resources.displayMetrics.density)
        return sidebarCardRadius(requested / scale, width, height)
    }

    private fun applyRadius(view: View) {
        if (!settings.radiusEnabled || settings.radius == 0f) return
        val state = register(view)
        val provider = state.provider ?: object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, effectiveRadius(view, view.width, view.height))
            }
        }.also { state.provider = it }
        if (view.outlineProvider !== provider) view.outlineProvider = provider
        view.clipToOutline = true
        val radius = effectiveRadius(view, view.measuredWidth, view.measuredHeight)
        if (state.background !== view.background || state.radius != radius) {
            val background = view.background?.mutate()
            if (view.background !== background) view.background = background
            roundBackground(background, radius)
            state.background = background
            state.radius = radius
            view.invalidateOutline()
        }
    }

    private fun roundBackground(drawable: Drawable?, radius: Float) {
        when (drawable) {
            is GradientDrawable -> drawable.cornerRadius = radius
            is LayerDrawable -> for (index in 0 until drawable.numberOfLayers) {
                roundBackground(drawable.getDrawable(index), radius)
            }
            is StateListDrawable -> for (index in 0 until drawable.stateCount) {
                roundBackground(drawable.getStateDrawable(index), radius)
            }
        }
    }

    private fun resolveDockType(loader: ClassLoader): Class<*> {
        val turbo = loader.loadClass(NEWBOX + "TurboLayout")
        val dock = turbo.getDeclaredMethod("getDockLayout").returnType
        require(FrameLayout::class.java.isAssignableFrom(dock)) {
            "Unexpected sidebar dock layout type: ${dock.name}"
        }
        return dock
    }

    private fun installCapsule(loader: ClassLoader) = attempt("capsule button") {
        val dock = resolveDockType(loader)
        val bottom = dock.getDeclaredField("l").apply { isAccessible = true }
        require(ImageView::class.java.isAssignableFrom(bottom.type)) {
            "Unexpected sidebar bottom icon field ${dock.name}.l: ${bottom.type.name}"
        }
        val recycler = dock.getDeclaredField("i").apply { isAccessible = true }
        require(View::class.java.isAssignableFrom(recycler.type)) {
            "Unexpected sidebar icon list field ${dock.name}.i: ${recycler.type.name}"
        }
        val left = dock.getDeclaredField("b").apply { isAccessible = true }
        require(left.type == Boolean::class.javaPrimitiveType || left.type == Boolean::class.javaObjectType) {
            "Unexpected sidebar direction field ${dock.name}.b: ${left.type.name}"
        }

        fun style(owner: Any, refresh: Boolean) {
            val button = bottom.get(owner) as? ImageView ?: return
            val first = !capsules.containsKey(button)
            if (button.drawable !is SidebarCapsuleDrawable) {
                val text = button.resources.getIdentifier("all_app_name", "color", "com.miui.securitycenter")
                val dark = button.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                    Configuration.UI_MODE_NIGHT_YES
                val color = if (text == 0) {
                    if (dark) Color.WHITE else Color.BLACK
                } else {
                    button.context.getColor(text)
                }
                button.setImageDrawable(SidebarCapsuleDrawable(color, button.resources.displayMetrics.density))
                button.imageTintList = null
                button.clearColorFilter()
                button.scaleType = ImageView.ScaleType.FIT_XY
                button.setPadding(0, 0, 0, 0)
                button.background = ColorDrawable(Color.TRANSPARENT)
            }
            val drawable = button.drawable as? SidebarCapsuleDrawable ?: return
            drawable.arrowLeft = left.getBoolean(owner)
            button.outlineProvider = CAPSULE_OUTLINE
            button.clipToOutline = true
            if (first || refresh) {
                capsules[button] = true
                attempt("native capsule material and bloom") { applyCapsuleMaterial(button, loader) }
            }
        }

        val refreshMethods = listOf(
            targets.dockInitBottomMethod,
            targets.dockBottomIconMethod,
            targets.dockBottomMaterialMethod,
        ).map { name ->
            dock.getDeclaredMethod(name).also { method ->
                require(method.parameterCount == 0 && method.returnType == Void.TYPE) {
                    "Unexpected sidebar capsule refresh method ${dock.name}.$name"
                }
            }
        }
        val measure = FrameLayout::class.java.getDeclaredMethod(
            "onMeasure",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
        )
        refreshMethods.forEach { method ->
            hook(method, "capsule:${method.name}") { chain ->
                val result = chain.proceed()
                val owner = chain.thisObject
                if (owner != null) {
                    attempt("capsule style refresh") { style(owner, true) }
                }
                result
            }
        }
        // The dock layout inherits this implementation. Limit the framework hook to this exact host class.
        hook(measure, "capsule-measure") { chain ->
            if (chain.thisObject?.javaClass != dock) return@hook chain.proceed()
            val owner = chain.thisObject as? FrameLayout ?: return@hook chain.proceed()
            attempt("capsule measured bounds") {
                style(owner, false)
                val button = bottom.get(owner) as? ImageView ?: return@attempt
                val list = recycler.get(owner) as? View ?: return@attempt
                val widthSpec = chain.args.getOrNull(0) as? Int ?: return@attempt
                val heightSpec = chain.args.getOrNull(1) as? Int ?: return@attempt
                val width = View.MeasureSpec.getSize(widthSpec).takeIf { it > 0 } ?: owner.measuredWidth
                val height = if (View.MeasureSpec.getMode(heightSpec) == View.MeasureSpec.EXACTLY) {
                    View.MeasureSpec.getSize(heightSpec)
                } else {
                    owner.layoutParams?.height?.takeIf { it > 0 }
                        ?: owner.measuredHeight.takeIf { it > 0 } ?: View.MeasureSpec.getSize(heightSpec)
                }
                val baseline = register(owner).nativeRadius
                val density = owner.resources.displayMetrics.density
                val radius = if (settings.radiusEnabled) sidebarAdjustedRadius(baseline, settings.radius, density)
                else baseline
                val bounds = sidebarCapsuleBounds(width, height, radius, density)
                (button.layoutParams as? FrameLayout.LayoutParams)?.apply {
                    this.width = bounds.width
                    this.height = bounds.height
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    leftMargin = 0
                    rightMargin = 0
                    bottomMargin = bounds.bottomInset
                }
                (list.layoutParams as? FrameLayout.LayoutParams)?.bottomMargin = bounds.listBottomSpace
            }
            chain.proceed()
        }
    }

    private fun applyCapsuleMaterial(view: View, loader: ClassLoader) {
        loader.loadClass("com.miui.common.utils.n")
            .getDeclaredMethod(targets.blurPassWindowMethod, View::class.java, Boolean::class.javaPrimitiveType)
            .invoke(null, view, true)
        View::class.java.getMethod("clearMiBackgroundBlendColor").invoke(view)
        // Without the advanced material path the capsule keeps the native blur pass only.
        if (!settings.advancedMaterial) return
        val bloom = loader.loadClass("miuix.theme.token.b").getField(targets.bloom).get(null) as FloatArray
        applyCapsuleAdvancedMaterial(view, loader, bloom)
    }

    private fun applyCapsuleAdvancedMaterial(view: View, loader: ClassLoader, bloom: FloatArray) {
        // Native FloatingEffectHelper uses the O/P advanced tokens with blur and bloom.
        // p0.L uses this exact stronger bloom token. This path never enables MiGlass.
        val dark = view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        val colorType = loader.loadClass("miuix.theme.token.c")
        val colors = colorType.getField(if (dark) "P" else "O").get(null)
        val builderType = loader.loadClass("miuix.theme.token.MaterialToken\$b")
        val builder = builderType.getConstructor(Int::class.javaPrimitiveType).newInstance(30)
        builderType.getDeclaredMethod("f", colorType).invoke(builder, colors)
        builderType.getDeclaredMethod("j", Int::class.javaPrimitiveType).invoke(builder, 8)
        builderType.getDeclaredMethod("b", FloatArray::class.java).invoke(builder, bloom.copyOf())
        val material = builderType.getDeclaredMethod("a").invoke(builder) ?: return
        val adapterType = loader.loadClass("${targets.material}.j")
        val adapter = adapterType.getDeclaredMethod("a", Parcelable::class.java).invoke(null, material) ?: return
        val blur = checkNotNull(adapterType.getDeclaredMethod("c").invoke(adapter))
        val blend = checkNotNull(adapterType.getDeclaredMethod("d").invoke(adapter))
        val stroke = checkNotNull(adapterType.getDeclaredMethod("b").invoke(adapter))
        val blendType = blend.javaClass
        val originalColors = blendType.getField("a").get(blend) as IntArray
        val modes = blendType.getField("b").get(blend) as IntArray
        val extra = blendType.getField("c").get(blend) as? FloatArray
        val tuned = blendType.getConstructor(IntArray::class.java, IntArray::class.java, FloatArray::class.java)
            .newInstance(sidebarCapsuleBlendColors(originalColors), modes.copyOf(), extra?.copyOf())
        val apply = loader.loadClass("${targets.material}.g")
        apply.getDeclaredMethod("b", View::class.java, blur.javaClass).invoke(null, view, blur)
        apply.getDeclaredMethod("e", View::class.java, blendType, stroke.javaClass).invoke(null, view, tuned, stroke)
    }

    private fun hook(method: Method, label: String, callback: (XposedInterface.Chain) -> Any?) {
        HookHelper.deoptimize(method)
        HookHelper.intercept(method, mode = XposedInterface.ExceptionMode.PROTECTIVE) { chain ->
            try {
                callback(chain)
            } catch (t: Throwable) {
                logOnce("$label failed", t)
                throw t
            }
        }
    }

    private fun attempt(label: String, block: () -> Unit) {
        runCatching(block).onFailure { logOnce(label, it) }
    }

    private fun logOnce(label: String, error: Throwable) {
        if (loggedErrors.add(label)) HookHelper.log("$tag: $label", error)
    }

    private companion object {
        const val NEWBOX = "com.miui.gamebooster.windowmanager.newbox."
        val CAPSULE_OUTLINE = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, minOf(view.width, view.height) / 2f)
            }
        }
    }
}
