package cn.ianzb.hyperrefine.hook.connect

import cn.ianzb.hyperrefine.hook.glass.HyperLightGlass

import android.content.Context
import android.content.res.Resources
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.systemui.glass.CcGlassKeys
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/** Uses the card framework's own glass renderer for shared control surfaces. */
class ExpandedDeviceCardGlassHook : BaseHook() {
    override val key: String = CcGlassKeys.DEVICE_CARD

    override fun init() {
        val loader = target.classLoader
        if (target.packageName == MiLinkLoad.SMART_HOME_PACKAGE) {
            initSmartHome(loader)
            return
        }
        val utils = Reflect.findClass(MATERIAL_UTILS, loader)
        val miLinkMaterial = resolveMiLinkMaterial(utils) ?: run {
            HookHelper.log("$tag: no supported MiLink card material API")
            return
        }
        val applyGlass: (View, Int, Drawable?) -> Unit = { view, type, shape ->
            applyCardGlass(view, type, shape) {
                if (miLinkMaterial.style.invoke(null, view.context) != 1) return@applyCardGlass false
                if (miLinkMaterial.supports.invoke(null, view) != true) return@applyCardGlass false
                val renderer = miLinkMaterial.factory.invoke(null, view.context) ?: return@applyCardGlass false
                HyperLightGlass.manage(view, HyperLightGlass.Scene.DEFAULT)
                miLinkMaterial.render.invoke(renderer, view, type)
                true
            }
        }
        val deviceCard = Reflect.findClassIfExists(DEVICE_CARD_VIEW, loader)
        val headsetCard = Reflect.findClassIfExists(HEADSET_CARD_VIEW, loader)
        HookHelper.intercept(miLinkMaterial.panel) { chain ->
            val view = chain.args.getOrNull(0) as? View ?: return@intercept chain.proceed()
            val type = chain.args.getOrNull(1) as? Int ?: return@intercept chain.proceed()
            if (!CcGlassKeys.isEnabled(key)) return@intercept chain.proceed()
            if (type == 0) {
                HyperLightGlass.manage(view, HyperLightGlass.Scene.DEFAULT)
                return@intercept chain.proceed()
            }
            if (type !in 1..2 || !isSharedCardControl(view, deviceCard)) {
                return@intercept chain.proceed()
            }
            val shape = view.background
            val result = chain.proceed()
            val drawable = CONTROL_OUTLINES[resourceName(view)]
            applyGlass(view, type, drawable?.let { loadControlOutline(view, it) } ?: shape ?: view.background)
            result
        }
        hookSynergyState(applyGlass)
        if (headsetCard != null) {
            hookHeadsetPreferences(headsetCard)
            hookHeadsetVolumeSection(headsetCard, applyGlass)
        }
        hookHeadsetRouteRows(applyGlass)
        HookHelper.log("$tag: MiLink card material API bound to ${miLinkMaterial.panel.name}")
        logHeadsetPreferences("MiLink UI startup")
    }

    private fun initSmartHome(loader: ClassLoader?) {
        val presentation = SmartHomeCardPresentation(loader)
        val latestApply = resolveSmartHomeNativeGlass(loader)?.let { native ->
            val apply: (View, Int, Drawable?) -> Unit = { view, type, shape ->
                applyCardGlass(view, type, shape) {
                    if (!SmartHomeCardPresentation.canUseGlass(view)) return@applyCardGlass false
                    HyperLightGlass.manage(view, HyperLightGlass.Scene.DEFAULT)
                    native(view)
                    true
                }
            }
            apply
        }
        val legacyApply = resolveSmartHomeLegacyGlass(loader)
        if (latestApply == null && legacyApply == null) {
            HookHelper.log("$tag: no supported smart home card glass renderer")
            return
        }
        hookSmartHomeCardControls(legacyApply, latestApply, presentation)
    }

    /** Latest Mi Home (11.11.x) uses its own material renderer; reuse its glass implementation. */
    private fun resolveSmartHomeNativeGlass(loader: ClassLoader?): ((View) -> Unit)? {
        for (className in SMART_HOME_GLASS_RENDERERS) {
            val cls = Reflect.findClassIfExists(className, loader) ?: continue
            val renderer = runCatching { Reflect.getStaticObjectField(cls, "OooO00o") }.getOrNull()
                ?.takeIf { cls.isInstance(it) } ?: continue
            val apply = cls.declaredMethods.firstOrNull {
                it.name == "OooO0OO" && !Modifier.isStatic(it.modifiers) &&
                    it.returnType == Void.TYPE && it.parameterCount == 1 &&
                    it.parameterTypes[0] == View::class.java
            }?.apply { isAccessible = true } ?: continue
            HookHelper.log("$tag: smart home glass renderer = $className")
            return { view -> apply.invoke(renderer, view) }
        }
        return null
    }

    /** Pre-11.11 Mi Home bundles the MiLink card material SDK under `com.milink.util.MaterialUtils`. */
    private fun resolveSmartHomeLegacyGlass(loader: ClassLoader?): ((View, Int, Drawable?) -> Unit)? {
        val utils = Reflect.findClassIfExists(MATERIAL_UTILS, loader) ?: return null
        val style = utils.declaredMethods.firstOrNull {
            it.name == "OooOo0o" && Modifier.isStatic(it.modifiers) &&
                it.returnType == Int::class.javaPrimitiveType && it.parameterCount == 1 &&
                it.parameterTypes[0] == Context::class.java
        }?.apply { isAccessible = true } ?: return null
        val factory = utils.declaredMethods.firstOrNull {
            it.name == "OooOo" && Modifier.isStatic(it.modifiers) &&
                !it.returnType.isPrimitive && it.parameterCount == 1 &&
                it.parameterTypes[0] == Context::class.java
        }?.apply { isAccessible = true } ?: return null
        val render = runCatching {
            factory.returnType.getMethod("OooO0OO", View::class.java, Int::class.javaPrimitiveType)
        }.getOrNull()?.takeIf {
            !Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE
        }?.apply { isAccessible = true } ?: return null
        return { view, type, shape ->
            applyCardGlass(view, type, shape) {
                if (style.invoke(null, view.context) != 1) return@applyCardGlass false
                if (!SmartHomeCardPresentation.canUseGlass(view)) return@applyCardGlass false
                val renderer = factory.invoke(null, view.context) ?: return@applyCardGlass false
                HyperLightGlass.manage(view, HyperLightGlass.Scene.DEFAULT)
                render.invoke(renderer, view, type)
                true
            }
        }
    }

    private class MiLinkMaterial(
        val supports: Method,
        val style: Method,
        val factory: Method,
        val render: Method,
        val panel: Method,
    )

    private fun resolveMiLinkMaterial(utils: Class<*>): MiLinkMaterial? {
        // 18.2.5 reassigned names that 18.2.4 used, so resolve each known API as a unit.
        return resolveMiLinkMaterial(utils, "r", "n", "o", "j")
            ?: resolveMiLinkMaterial(utils, "s", "o", "p", "k")
    }

    private fun resolveMiLinkMaterial(
        utils: Class<*>, supportsName: String, styleName: String, factoryName: String, panelName: String,
    ): MiLinkMaterial? {
        val viewType = View::class.java
        val intType = Int::class.javaPrimitiveType!!
        fun staticMethod(name: String, vararg parameters: Class<*>): Method? =
            Reflect.findMethodIfExists(utils, name, *parameters)?.takeIf { Modifier.isStatic(it.modifiers) }

        val panel = staticMethod(panelName, viewType, intType)
            ?.takeIf { it.returnType == Void.TYPE } ?: return null
        val supports = staticMethod(supportsName, viewType)
            ?.takeIf { it.returnType == Boolean::class.javaPrimitiveType } ?: return null
        val style = staticMethod(styleName, Context::class.java)
            ?.takeIf { it.returnType == intType } ?: return null
        val factory = staticMethod(factoryName, Context::class.java)
            ?.takeUnless { it.returnType.isPrimitive } ?: return null
        val render = runCatching { factory.returnType.getMethod("b", viewType, intType) }.getOrNull()
            ?.takeIf { !Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE } ?: return null
        render.isAccessible = true
        return MiLinkMaterial(supports, style, factory, render, panel)
    }

    private fun logHeadsetPreferences(stage: String) {
        val master = HookPrefs.getBoolean(CcGlassKeys.MASTER, false)
        val scene = HookPrefs.getBoolean(key, true)
        HookHelper.log("$tag: $stage (master=$master, scene=$scene)")
    }

    private fun hookHeadsetPreferences(card: Class<*>) {
        val attach = Reflect.findMethodIfExists(card, "onAttachedToWindow") ?: return
        var lastSettings: Pair<Boolean, Boolean>? = null
        HookHelper.hookAfter(attach) {
            val current = HookPrefs.getBoolean(CcGlassKeys.MASTER, false) to HookPrefs.getBoolean(key, true)
            if (lastSettings != current) {
                lastSettings = current
                HookHelper.log("$tag: headset attached (master=${current.first}, scene=${current.second})")
            }
        }
    }

    private fun hookHeadsetVolumeSection(card: Class<*>, applyGlass: (View, Int, Drawable?) -> Unit) {
        val section = Reflect.findClassIfExists("com.miui.circulateplus.world.headset.v1", target.classLoader) ?: return
        val constructor = section.declaredConstructors.singleOrNull {
            it.parameterTypes.contentEquals(arrayOf(card))
        } ?: return
        val volume = Reflect.findMethodIfExists(section, "u")?.takeIf { it.returnType == View::class.java } ?: return
        val pendingLayouts = java.util.Collections.newSetFromMap(WeakHashMap<View, Boolean>())
        fun applyVolume(view: View) {
            if (!CcGlassKeys.isEnabled(key) || !view.isAttachedToWindow ||
                resourceName(view) !in HEADSET_VOLUME_SURFACES
            ) return
            val shape = loadControlOutline(view, "miplay_detail_header_bg_shape") ?: view.background
            applyGlass(view, 2, shape)
        }
        fun refreshVolume(view: View) {
            if (!CcGlassKeys.isEnabled(key)) return
            if (view.isLaidOut && !view.isLayoutRequested) {
                applyVolume(view)
            } else if (pendingLayouts.add(view)) {
                view.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                    override fun onLayoutChange(
                        v: View, left: Int, top: Int, right: Int, bottom: Int,
                        oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int,
                    ) {
                        v.removeOnLayoutChangeListener(this)
                        pendingLayouts.remove(v)
                        if (right > left && bottom > top) applyVolume(v)
                    }
                })
            }
        }
        val volumes = WeakHashMap<View, java.lang.ref.WeakReference<View>>()
        HookHelper.hookAfter(constructor) { param ->
            val owner = param.args.firstOrNull() as? View ?: return@hookAfter
            val landscapeId = owner.resources.getIdentifier("miplay_volume", "id", target.packageName)
            val view = landscapeId.takeIf { it != 0 }?.let { owner.findViewById<View>(it) }
                ?: volume.invoke(param.thisObject) as? View ?: return@hookAfter
            volumes[owner] = java.lang.ref.WeakReference(view)
            if (view.isAttachedToWindow) refreshVolume(view)
        }
        listOfNotNull(
            Reflect.findMethodIfExists(card, "onAttachedToWindow"),
            Reflect.findMethodIfExists(card, "onConfigurationChanged", Configuration::class.java),
        ).forEach { refresh ->
            HookHelper.hookAfter(refresh) { param ->
                volumes[param.thisObject]?.get()?.let { view ->
                    view.post { if (view.isAttachedToWindow) refreshVolume(view) }
                }
            }
        }
    }

    private fun hookHeadsetRouteRows(applyGlass: (View, Int, Drawable?) -> Unit) {
        val fragment = Reflect.findClassIfExists(HEADSET_ROUTE_FRAGMENT, target.classLoader) ?: return
        val newBinding = findHeadsetRouteBinding(fragment, "p1", "e1")
        val (bind, refresh) = newBinding ?: findHeadsetRouteBinding(fragment, "a1", "U0") ?: return
        val rowsByFragment = WeakHashMap<Any, WeakHashMap<View, Int>>()
        HookHelper.hookAfter(bind) { param ->
            if (!CcGlassKeys.isEnabled(key)) return@hookAfter
            val owner = param.thisObject ?: return@hookAfter
            val item = param.args.getOrNull(0) as? View ?: return@hookAfter
            val type = when ((param.args.getOrNull(1) as? Enum<*>)?.name) {
                "HIGHLIGHTED" -> ROUTE_SELECTED_MATERIAL
                "DEFAULT", "LOADING" -> ROUTE_DEFAULT_MATERIAL
                else -> return@hookAfter
            }
            val id = item.resources.getIdentifier(HEADSET_ROUTE_ROW, "id", item.context.packageName)
            val row = if (id != 0) item.findViewById<View>(id) else null
            if (row != null) {
                rowsByFragment.getOrPut(owner) { WeakHashMap() }[row] = type
                applyGlass(row, type, row.background)
            }
        }
        HookHelper.hookAfter(refresh) { param ->
            if (!CcGlassKeys.isEnabled(key)) return@hookAfter
            // The stock refresh clears the material on every unselected destination.
            rowsByFragment[param.thisObject]?.forEach { (row, type) ->
                if (type == ROUTE_DEFAULT_MATERIAL) applyGlass(row, type, row.background)
            }
        }
    }

    private fun findHeadsetRouteBinding(
        fragment: Class<*>, bindName: String, refreshName: String,
    ): Pair<Method, Method>? {
        val bind = fragment.declaredMethods.singleOrNull {
            it.name == bindName && it.returnType == Void.TYPE && !Modifier.isStatic(it.modifiers) &&
                it.parameterCount == 2 && it.parameterTypes[0] == View::class.java && it.parameterTypes[1].isEnum
        } ?: return null
        val refresh = Reflect.findMethodIfExists(fragment, refreshName)
            ?.takeIf { it.returnType == Void.TYPE && !Modifier.isStatic(it.modifiers) } ?: return null
        return bind to refresh
    }

    private fun hookSynergyState(applyGlass: (View, Int, Drawable?) -> Unit) {
        val synergy = Reflect.findClassIfExists(SYNERGY_VIEW, target.classLoader) ?: return
        val state = synergy.declaredMethods.firstOrNull {
            it.name == "setState" && it.parameterCount == 1 && it.parameterTypes[0].isEnum
        } ?: return
        HookHelper.hookAfter(state) { param ->
            if (!CcGlassKeys.isEnabled(key) || (param.args.getOrNull(0) as? Enum<*>)?.name != "NORMAL") {
                return@hookAfter
            }
            val host = param.thisObject as? View ?: return@hookAfter
            val id = host.resources.getIdentifier("item_container", "id", host.context.packageName)
            if (id != 0) host.findViewById<View>(id)?.let { applyGlass(it, 2, it.background) }
        }
    }

    private fun hookSmartHomeCardControls(
        legacyApplyGlass: ((View, Int, Drawable?) -> Unit)?,
        latestApplyGlass: ((View, Int, Drawable?) -> Unit)?,
        presentation: SmartHomeCardPresentation,
    ) {
        val loader = target.classLoader
        val host = Reflect.findClassIfExists(SMART_HOME_CARD_HOST, loader) ?: return
        val registered = WeakHashMap<View, Int>()
        val roots = WeakHashMap<View, Boolean>()
        Reflect.findMethodIfExists(host, "attachRoot", FrameLayout::class.java, View::class.java)?.let { attachRoot ->
            HookHelper.hookBefore(attachRoot) { param ->
                (param.args.getOrNull(1) as? View)?.let { roots[it] = true }
            }
        }
        host.declaredMethods.firstOrNull {
            it.name == "registerBlurView" && it.parameterCount == 3 &&
                it.parameterTypes[0] == View::class.java
        }?.let { register ->
            HookHelper.hookAfter(register) { param ->
                val view = param.args.getOrNull(0) as? View ?: return@hookAfter
                val resource = param.args.getOrNull(2) as? Int ?: return@hookAfter
                registered[view] = resource
            }
        }
        var installed = 0

        if (latestApplyGlass != null) {
            val material = SMART_HOME_MATERIAL_CLASSES.firstNotNullOfOrNull { className ->
                val cls = Reflect.findClassIfExists(className, loader) ?: return@firstNotNullOfOrNull null
                val method = cls.declaredMethods.firstOrNull {
                    it.name == "OooO00o" && Modifier.isStatic(it.modifiers) &&
                        it.returnType == Void.TYPE && it.parameterCount == 2 &&
                        it.parameterTypes[0] == Int::class.javaPrimitiveType &&
                        it.parameterTypes[1] == View::class.java
                } ?: return@firstNotNullOfOrNull null
                className to method
            }
            if (material != null) {
                val applyMaterial = material.second
                HookHelper.log("$tag: smart home card material API bound to ${material.first}")
                HookHelper.intercept(applyMaterial) { chain ->
                    val type = chain.args.getOrNull(0) as? Int ?: return@intercept chain.proceed()
                    val view = chain.args.getOrNull(1) as? View ?: return@intercept chain.proceed()
                    val resource = registered[view]
                    val shape = view.background
                    val result = chain.proceed()
                    if (CcGlassKeys.isEnabled(key)) {
                        if (type == 0 && resource != null) {
                            presentation.applyBackdrop(view)
                        } else if ((type in 1..2 || type == 4) && (resource != null || isInsideRoot(view, roots))) {
                            val original = registeredDrawable(view, resource) ?: shape
                            latestApplyGlass(view, type, original)
                        }
                    }
                    result
                }
                installed++
            }
        }

        if (legacyApplyGlass != null) {
            val providerUtils = Reflect.findClassIfExists(SMART_HOME_MATERIAL, loader)
            val applyPanel = providerUtils?.declaredMethods?.firstOrNull {
                it.name == "OooOo00" && it.returnType == Void.TYPE && it.parameterCount == 2 &&
                    it.parameterTypes[0] == View::class.java &&
                    it.parameterTypes[1] == Int::class.javaPrimitiveType
            }
            if (applyPanel != null) {
                HookHelper.intercept(applyPanel) { chain ->
                    val view = chain.args.getOrNull(0) as? View ?: return@intercept chain.proceed()
                    val type = chain.args.getOrNull(1) as? Int ?: return@intercept chain.proceed()
                    val resource = registered[view]
                    val shape = view.background
                    val result = chain.proceed()
                    if (CcGlassKeys.isEnabled(key)) {
                        if (type == 0 && resource != null) {
                            presentation.applyBackdrop(view)
                        } else if (type in 1..2 && (resource != null || isInsideRoot(view, roots))) {
                            val original = registeredDrawable(view, resource) ?: shape
                            legacyApplyGlass(view, type, original)
                        }
                    }
                    result
                }
                installed++
            }
            val helper = Reflect.findClassIfExists("_m_j.vza", loader)
            val sketch = Reflect.findClassIfExists(SMART_HOME_SKETCH, loader)
            val applySketch = if (helper != null && sketch != null) {
                helper.declaredMethods.firstOrNull {
                    it.name == "OooOOo" && it.returnType == Void.TYPE && it.parameterCount == 2 &&
                        it.parameterTypes[0] == sketch && it.parameterTypes[1] == Resources::class.java
                }
            } else null
            if (applySketch != null) {
                HookHelper.intercept(applySketch) { chain ->
                    val view = chain.args.getOrNull(0) as? View ?: return@intercept chain.proceed()
                    val shape = view.background
                    val result = chain.proceed()
                    if (CcGlassKeys.isEnabled(key) && isInsideRoot(view, roots) && view.background is ColorDrawable) {
                        legacyApplyGlass(view, 2, shape ?: view.background)
                    }
                    result
                }
                installed++
            }
        }

        if (installed == 0) {
            HookHelper.log("$tag: no supported smart home material API")
        } else {
            HookHelper.log("$tag: smart home card material API hooks=$installed")
        }
    }

    private fun registeredDrawable(view: View, resource: Int?): Drawable? =
        resource?.let { runCatching { view.resources.getDrawable(it, view.context.theme) }.getOrNull() }

    private fun isInsideRoot(view: View, roots: Map<View, Boolean>): Boolean {
        var current: View? = view
        while (current != null) {
            if (roots[current] == true) return true
            current = current.parent as? View
        }
        return false
    }

    private fun applyCardGlass(
        view: View,
        type: Int,
        shape: Drawable?,
        applyNative: () -> Boolean,
    ) {
        val name = resourceName(view)
        // Keep the stock shape and round-rect outline while removing its solid fill.
        val gradient = (shape?.current as? GradientDrawable)
            ?.constantState?.newDrawable(view.resources)?.mutate() as? GradientDrawable
        val transparent = when {
            gradient != null -> gradient.apply { setColor(Color.TRANSPARENT) }
            shape is ColorDrawable || view.outlineProvider !== ViewOutlineProvider.BACKGROUND ->
                ColorDrawable(Color.TRANSPARENT)
            else -> return
        }
        runCatching {
            if (!applyNative()) return
            view.background = transparent
            if (gradient != null && (name in CONTROL_OUTLINES || name == HEADSET_ROUTE_ROW)) {
                val radius = gradient.cornerRadius
                view.outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(target: View, outline: android.graphics.Outline) {
                        outline.setRoundRect(0, 0, target.width, target.height, radius)
                        outline.alpha = 1f
                    }
                }
            }
            view.invalidateOutline()
        }.onFailure { HookHelper.log("$tag: apply expanded card material failed", it) }
    }

    private fun isSharedCardControl(view: View, deviceCard: Class<*>?): Boolean {
        var ancestor: View? = view
        while (ancestor != null) {
            when (ancestor.javaClass.name) {
                BASE_CARD_VIEW -> return ancestor !== view
                SYNERGY_VIEW -> return resourceName(view) in SYNERGY_SURFACES
                WATCH_CARD_VIEW -> return resourceName(view) == WATCH_MORE_BUTTON
                HEADSET_CARD_VIEW -> return resourceName(view) in HEADSET_SURFACES
            }
            if (deviceCard?.isInstance(ancestor) == true) return ancestor !== view
            ancestor = ancestor.parent as? View
        }
        return false
    }

    private fun resourceName(view: View): String? =
        runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull()

    private fun loadControlOutline(view: View, name: String): Drawable? = runCatching {
        val resources = view.resources
        val packageName = resources.getResourcePackageName(view.id)
        val id = resources.getIdentifier(name, "drawable", packageName)
        if (id == 0) null else resources.getDrawable(id, view.context.theme)
    }.getOrNull()

    private companion object {
        const val MATERIAL_UTILS = "com.milink.util.MaterialUtils"
        const val BASE_CARD_VIEW = "com.milink.cardframelibrary.adapters.BaseCardView"
        const val SYNERGY_VIEW = "com.miui.circulate.world.sticker.ui.SynergyView"
        val SYNERGY_SURFACES = setOf("item_container", "item_icon_container")
        const val DEVICE_CARD_VIEW = "com.miui.circulate.world.sticker.blecard.BleView"
        const val WATCH_CARD_VIEW = "com.miui.circulate.world.watch.WatchControlView"
        const val WATCH_MORE_BUTTON = "watch_more_btn"
        const val HEADSET_CARD_VIEW = "com.miui.circulateplus.world.headset.HeadSetsDetail"
        const val HEADSET_ROUTE_FRAGMENT = "com.miui.circulate.world.headset.ui.HeadsetCirculateFragment"
        const val HEADSET_ROUTE_ROW = "circulate_device_item_container"
        const val ROUTE_DEFAULT_MATERIAL = 2
        const val ROUTE_SELECTED_MATERIAL = 3
        val HEADSET_VOLUME_SURFACES = setOf("volume_bar", "miplay_volume")
        val HEADSET_SURFACES = HEADSET_VOLUME_SURFACES +
            setOf("headset_more_settings", "anc_select_card", "mi_audio_effect_select_card")
        val CONTROL_OUTLINES = mapOf(
            WATCH_MORE_BUTTON to "watch_more_btn_shape",
            "headset_more_settings" to "headset_detail_more_settings_shape",
            "volume_bar" to "miplay_detail_header_bg_shape",
            "miplay_volume" to "miplay_detail_header_bg_shape",
        )
        const val SMART_HOME_CARD_HOST = "com.xiaomi.smarthome.fusion.MiJiaControlViewHostService"
        const val SMART_HOME_MATERIAL = "com.xiaomi.smarthome.control.utils.material.MaterialUtils"
        const val SMART_HOME_SKETCH = "com.xiaomi.smarthome.newui.widget.topnavi.widgets.SketchCardView"
    }
}

internal val SMART_HOME_MATERIAL_CLASSES = arrayOf("_m_j.xk9", "_m_j.zk9")
internal val SMART_HOME_GLASS_RENDERERS = arrayOf("_m_j.vj9", "_m_j.xj9")
