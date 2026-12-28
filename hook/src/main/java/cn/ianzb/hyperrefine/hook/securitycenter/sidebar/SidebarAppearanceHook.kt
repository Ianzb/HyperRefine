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
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RelativeLayout
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * Expanded rail dimensions, fitted tool cards and adaptive all-apps panel for the
 * Phone Manager sidebar. Installed only when BaseLoad reports a relevant switch enabled.
 */
class SidebarAppearanceHook(
    private val enabledKeys: List<String>,
) : BaseHook() {
    override val key: String = enabledKeys.first()
    override val keys: List<String> = enabledKeys

    private val dockHeightScope = ThreadLocal<Boolean>()
    private val parentHeightRead = ThreadLocal<Int>()
    private val measureWidth = ThreadLocal<Int>()
    private val nativeBoxRead = ThreadLocal<Boolean>()
    private val lookups = Collections.synchronizedMap(WeakHashMap<Any, WeakReference<Any>>())
    private val spanTables = Collections.synchronizedMap(WeakHashMap<Any, SidebarSpanTable>())

    private class PanelMeasureState(val availableWidth: Int, val configuration: Configuration)
    private val panelMeasureStates = Collections.synchronizedMap(WeakHashMap<View, PanelMeasureState>())
    private val loggedErrors = ConcurrentHashMap.newKeySet<String>()

    override fun init() {
        val loader = target.classLoader ?: return
        val settings = readSidebarAppearanceSettings()
        val spacing = readSidebarColumnSpacingSettings()
        val shape = readSidebarShapeSettings()
        val targets = runCatching { SidebarTargets.resolve(loader) }.getOrElse {
            logOnce("Could not identify sidebar appearance targets (${SidebarTargets.diagnose(loader)})", it)
            return
        }
        if (settings.anyEnabled) {
            runCatching {
                val turbo = loader.loadClass(TURBO)
                val utils = loader.loadClass(targets.turboUtils)
                if (settings.dualRowApps || settings.widthScaleEnabled && settings.widthScale != 0f) {
                    installWidth(loader, turbo, utils, targets, settings, spacing)
                }
                if (settings.heightScaleEnabled && settings.heightScale != 0f) {
                    installHeight(loader, turbo, utils, targets, settings)
                }
            }.onFailure { logOnce("Could not install sidebar dimensions", it) }
            if (settings.dualRowApps) {
                runCatching { installGrid(loader, targets) }
                    .onFailure { logOnce("Could not install sidebar two-column layout", it) }
            }
            if (settings.dualRowApps) {
                runCatching {
                    SidebarRailInsetsHook(loader, settings, spacing, shape, ::logOnce).install()
                }.onFailure { logOnce("Could not align sidebar two-column icon corners", it) }
            }
            if (settings.iconScaleEnabled && settings.iconScale != 0f) {
                runCatching { installIcons(loader, targets, settings.iconScale) }
                    .onFailure { logOnce("Could not install sidebar icon scaling", it) }
            }
        }
        runCatching { installToolboxScaling(loader, settings) }
            .onFailure { logOnce("Could not install sidebar toolbox scaling", it) }
        runCatching { installAdaptiveLayout(loader, targets, settings) }
            .onFailure { logOnce("Could not install sidebar adaptive layout", it) }
        runCatching { installAdaptiveAppItems(loader) }
            .onFailure { logOnce("Could not install sidebar adaptive app items", it) }
    }

    private fun installWidth(
        loader: ClassLoader,
        turbo: Class<*>,
        utils: Class<*>,
        targets: SidebarTargets,
        settings: SidebarAppearanceSettings,
        spacing: SidebarColumnSpacingSettings,
    ) {
        fun adjustedWidth(original: Int, context: Context): Int {
            val edge = context.resources.getIdentifier("dock_item_edge", "dimen", "com.miui.securitycenter")
            val density = context.resources.displayMetrics.density
            val icon = if (edge != 0) context.resources.getDimensionPixelSize(edge) else (48f * density).toInt()
            return sidebarSpacedWidth(original, settings, spacing, density, icon)
        }
        val application = loader.loadClass("com.miui.securitycenter.Application")
            .getDeclaredMethod(targets.applicationGetter)
        val width = turbo.getDeclaredField("h").apply { isAccessible = true }
        hook(turbo.getDeclaredMethod(targets.turboInitMethod, Context::class.java), "initial-width") { chain ->
            val result = chain.proceed()
            runCatching {
                val context = chain.args.getOrNull(0) as? Context ?: return@runCatching
                val owner = chain.thisObject ?: return@runCatching
                val original = width.getInt(owner)
                if (original > 0) width.setInt(owner, adjustedWidth(original, context))
            }.onFailure { logOnce("Could not adjust sidebar initial width", it) }
            result
        }
        hook(utils.getDeclaredMethod(targets.utilsAnimWidth), "animation-width") { chain ->
            val original = chain.proceed()
            if (original !is Int) return@hook original
            val context = runCatching { application.invoke(null) as? Context }.getOrNull()
                ?: return@hook original
            try {
                adjustedWidth(original, context)
            } catch (t: Throwable) {
                logOnce("Could not adjust sidebar animation width", t)
                original
            }
        }
    }

    private fun installHeight(
        loader: ClassLoader,
        turbo: Class<*>,
        utils: Class<*>,
        targets: SidebarTargets,
        settings: SidebarAppearanceSettings,
    ) {
        val percent = if (settings.heightScaleEnabled) settings.heightScale else 0f
        val nativeHeight = utils.getDeclaredMethod(targets.utilsContentHeight)
        if (percent != 0f) {
            hook(nativeHeight, "content-height") { chain ->
                val original = withoutHeightScope { chain.proceed() }
                if (original !is Int) return@hook original
                sidebarScaledSize(original, percent)
            }
            targets.utilsToolboxHeight?.let { toolboxMethod ->
                hook(utils.getDeclaredMethod(toolboxMethod), "toolbox-content-height") { chain ->
                    val original = withoutHeightScope { chain.proceed() }
                    if (original !is Int) return@hook original
                    sidebarScaledSize(original, percent)
                }
            }
            hook(utils.getDeclaredMethod(targets.utilsMaxHeight), "scoped-height-limit") { chain ->
                val original = chain.proceed()
                if (original !is Int) return@hook original
                val parentMinimum = parentHeightRead.get()
                when {
                    parentMinimum != null -> {
                        // Consume before RelativeLayout measures any video/conversation/game child.
                        parentHeightRead.remove()
                        maxOf(original, parentMinimum)
                    }
                    dockHeightScope.get() == true -> sidebarScaledSize(original, percent)
                    else -> original
                }
            }
            val animation = loader.loadClass(NEWBOX + "s0")
            // j/l each read the edit height independently. Scope only their max-height reads.
            val animMethods = if (targets.animHeightWithViewGroup) {
                listOf(
                    animation.getDeclaredMethod("j", Boolean::class.javaPrimitiveType, ViewGroup::class.java),
                    animation.getDeclaredMethod(
                        "l",
                        Boolean::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType,
                        ViewGroup::class.java,
                    ),
                )
            } else {
                listOf(
                    animation.getDeclaredMethod("j", Boolean::class.javaPrimitiveType),
                    animation.getDeclaredMethod("l", Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType),
                )
            }
            (animMethods + turbo.getDeclaredMethod(targets.turboFixedParamsMethod, Int::class.javaPrimitiveType))
                .forEach { method ->
                    hook(method, "height-scope:${method.name}") { chain -> inHeightScope { chain.proceed() } }
                }
        }
        listOf(
            utils.getDeclaredMethod(targets.utilsLayoutHeight),
            utils.getDeclaredMethod(targets.utilsLayoutHeightWithArg, Int::class.javaPrimitiveType),
        ).forEach { method ->
            hook(method, "layout-height:${method.name}") { chain ->
                val result = inHeightScope { chain.proceed() }
                // A grid's shorter content must not shrink the existing wrap-content rail.
                if (result == ViewGroup.LayoutParams.WRAP_CONTENT) {
                    runCatching { nativeHeight.invoke(null) as Int }
                        .onFailure { logOnce("Could not resolve native sidebar height", it) }
                        .getOrDefault(result)
                } else {
                    result
                }
            }
        }
    }

    private fun installGrid(loader: ClassLoader, targets: SidebarTargets) {
        val dock = loader.loadClass(NEWBOX + "p0")
        val recycler = loader.loadClass("androidx.recyclerview.widget.RecyclerView")
        val grid = loader.loadClass("androidx.recyclerview.widget.GridLayoutManager")
        val defaultLookup = loader.loadClass("androidx.recyclerview.widget.GridLayoutManager\$a")
        val layoutManager = loader.loadClass("androidx.recyclerview.widget.RecyclerView\$n")
        val getAdapter = recycler.getMethod("getAdapter")
        val getLookup = grid.getDeclaredMethod("M")
        val adapterClass = loader.loadClass(targets.adapter)
        val getType = adapterClass.getMethod("getItemViewType", Int::class.javaPrimitiveType)
        val getCount = adapterClass.getMethod("getItemCount")

        fun table(adapter: Any): SidebarSpanTable = synchronized(spanTables) {
            spanTables.getOrPut(adapter) { SidebarSpanTable() }
        }.also { cache ->
            cache.prepare {
                IntArray(getCount.invoke(adapter) as Int) { position ->
                    if (getType.invoke(adapter, position) == 2) 2 else 1
                }
            }
        }

        // Include single-item, range, payload and DiffUtil notifications. Invalidate before
        // dispatch: RecyclerView observers may synchronously query the new span geometry.
        loader.loadClass("androidx.recyclerview.widget.RecyclerView\$h").declaredMethods
            .filter { it.name.startsWith("notify") }.forEach { method ->
                hook(method, "invalidate-spans:${method.name}:${method.parameterCount}") { chain ->
                    chain.thisObject?.let { spanTables[it]?.invalidate() }
                    chain.proceed()
                }
            }
        hook(defaultLookup.getDeclaredMethod("f", Int::class.javaPrimitiveType), "divider-span") { chain ->
            val position = chain.args.getOrNull(0) as? Int ?: return@hook chain.proceed()
            val replacement = try {
                val adapter = chain.thisObject?.let { lookups[it] }?.get()
                if (adapter == null) null else table(adapter).size(position)
            } catch (t: Throwable) {
                logOnce("Could not compute sidebar span size", t)
                null
            }
            if (replacement == null) chain.proceed() else replacement
        }
        hook(
            defaultLookup.getDeclaredMethod("e", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType),
            "span-index",
        ) { chain ->
            val args = chain.args
            val position = args.getOrNull(0) as? Int
            val spanCount = args.getOrNull(1) as? Int
            if (position == null || spanCount != 2) return@hook chain.proceed()
            val replacement = try {
                val adapter = chain.thisObject?.let { lookups[it] }?.get()
                if (adapter == null) null else table(adapter).index(position)
            } catch (t: Throwable) {
                logOnce("Could not compute sidebar span index", t)
                null
            }
            if (replacement == null) chain.proceed() else replacement
        }
        val baseLookup: Class<*> = defaultLookup.superclass ?: return
        hook(
            baseLookup.getDeclaredMethod("d", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType),
            "span-group",
        ) { chain ->
            val args = chain.args
            val position = args.getOrNull(0) as? Int
            val spanCount = args.getOrNull(1) as? Int
            if (position == null || spanCount != 2) return@hook chain.proceed()
            val replacement = try {
                val adapter = chain.thisObject?.let { lookups[it] }?.get()
                if (adapter == null) null else table(adapter).group(position)
            } catch (t: Throwable) {
                logOnce("Could not compute sidebar span group", t)
                null
            }
            if (replacement == null) chain.proceed() else replacement
        }
        val recyclerField = dock.getDeclaredField("i").apply { isAccessible = true }
        val setManager = recycler.getMethod("setLayoutManager", layoutManager)
        val constructor = grid.getConstructor(Context::class.java, Int::class.javaPrimitiveType)
        hook(dock.getDeclaredMethod(targets.dockInitListMethod), "rail-grid") { chain ->
            val result = chain.proceed()
            runCatching {
                val owner = chain.thisObject ?: return@runCatching
                val view = recyclerField.get(owner) as? View ?: return@runCatching
                val adapter = getAdapter.invoke(view) ?: return@runCatching
                val manager = constructor.newInstance(view.context, 2)
                val lookup = getLookup.invoke(manager) ?: return@runCatching
                lookups[lookup] = WeakReference(adapter)
                setManager.invoke(view, manager)
            }.onFailure { logOnce("Could not apply sidebar grid", it) }
            result
        }
        // Native rail drag allows UP/DOWN (3). Add LEFT/RIGHT (12) only when it is enabled.
        val drag = loader.loadClass(NEWBOX + "u0")
        val holder = loader.loadClass("androidx.recyclerview.widget.RecyclerView\$c0")
        hook(drag.getDeclaredMethod("k", recycler, holder), "grid-drag-directions") { chain ->
            val original = chain.proceed()
            if (original !is Int) return@hook original
            if (original == 0) original else original or 0x000c000c
        }
    }

    private fun installIcons(loader: ClassLoader, targets: SidebarTargets, percent: Float) {
        val holder = loader.loadClass("${targets.adapter}\$f")
        val icon = holder.getDeclaredField("b").apply { isAccessible = true }
        val placeholder = holder.getDeclaredField("c").apply { isAccessible = true }
        val adapter = loader.loadClass(targets.adapter)
        hook(
            adapter.getDeclaredMethod(
                targets.adapterCreateHolder,
                ViewGroup::class.java,
                Int::class.javaPrimitiveType,
            ),
            "new-icon",
        ) { chain ->
            val result = chain.proceed()
            runCatching {
                resizeIcon(icon.get(result) as? View, percent)
                resizeIcon(placeholder.get(result) as? View, percent)
            }.onFailure { logOnce("Could not scale sidebar icon", it) }
            result
        }
        val dock = loader.loadClass(NEWBOX + "p0")
        val bottomIcon = dock.getDeclaredField("l").apply { isAccessible = true }
        hook(dock.getDeclaredMethod(targets.dockInitBottomMethod), "bottom-icon") { chain ->
            val result = chain.proceed()
            runCatching { resizeIcon(bottomIcon.get(chain.thisObject) as? View, percent) }
                .onFailure { logOnce("Could not scale sidebar bottom icon", it) }
            result
        }
    }

    private fun resizeIcon(view: View?, percent: Float) {
        val params = view?.layoutParams ?: return
        params.width = sidebarScaledSize(params.width, percent, minimum = 0)
        params.height = sidebarScaledSize(params.height, percent, minimum = 0)
        view.layoutParams = params
    }

    private fun installToolboxScaling(loader: ClassLoader, settings: SidebarAppearanceSettings) {
        val turbo = loader.loadClass(TURBO)
        val getBox = turbo.getDeclaredMethod("getBoxView")
        val getDock = turbo.getDeclaredMethod("getDockLayout")
        val getWidth = turbo.getDeclaredMethod("getBoxViewWidth")
        val getHeight = turbo.getDeclaredMethod("getBoxViewHeight")
        val target = turbo.getDeclaredMethod("getTargetBox")
        val percent = if (settings.heightScaleEnabled) settings.heightScale else 0f
        hook(target, "toolbox-container") { chain ->
            val result = chain.proceed()
            runCatching {
                val view = result as? View ?: return@runCatching result
                // Legacy standalone toolboxes keep their separate window ownership.
                val owner = chain.thisObject ?: return@runCatching result
                if (view.parent != null || getDock.invoke(owner) == null) return@runCatching result
                val (width, height) = inNativeBoxRead {
                    (getWidth.invoke(owner) as Int) to (getHeight.invoke(owner) as Int)
                }
                if (width <= 0 || height <= 0) result
                else SidebarToolboxScaleLayout(view, width, height, percent)
            }.onFailure { logOnce("Could not wrap sidebar toolbox", it) }.getOrDefault(result)
        }
        listOf(getWidth, getHeight).forEach { method ->
            hook(method, "toolbox-dimension:${method.name}") { chain ->
                val original = chain.proceed()
                val box = runCatching {
                    if (nativeBoxRead.get() == true) null
                    else chain.thisObject?.let { getBox.invoke(it) as? SidebarToolboxScaleLayout }
                }.onFailure { logOnce("Could not read sidebar toolbox dimension", it) }.getOrNull()
                    ?: return@hook original
                if (method == getWidth) box.fit.width else box.fit.height
            }
        }
    }

    private fun installAdaptiveLayout(
        loader: ClassLoader,
        targets: SidebarTargets,
        settings: SidebarAppearanceSettings,
    ) {
        val turbo = loader.loadClass(TURBO)
        val wrapper = loader.loadClass(targets.sidebarWrapper)
        val getTurbo = wrapper.getDeclaredMethod("C")
        val getDockWidth = turbo.getDeclaredMethod("getDockContainerWidth")
        val getDock = turbo.getDeclaredMethod("getDockLayout")
        val getBox = turbo.getDeclaredMethod("getBoxView")
        val getApps = turbo.getDeclaredMethod("getAppsLayout")
        val getBoxWidth = turbo.getDeclaredMethod("getBoxViewWidth")
        val getBoxHeight = turbo.getDeclaredMethod("getBoxViewHeight")
        val isLeft = turbo.getDeclaredMethod(targets.turboIsLeftMethod)
        val panel = loader.loadClass(targets.allAppsPanel)
        val updatePanel = panel.getDeclaredMethod(targets.allAppsUpdateSpecMethod).apply { isAccessible = true }
        val spec = loader.loadClass(targets.allAppsSpecData)
        val specWidth = spec.getDeclaredMethod("a")
        val specColumns = spec.getDeclaredMethod("b")
        val newSpec = spec.getConstructor(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
        val vertical = loader.loadClass("com.miui.gamebooster.utils.${targets.displayUtils}")
            .getDeclaredMethod(targets.displayPortraitMethod, Context::class.java)
        val nativeLimit = loader.loadClass(targets.turboUtils).getDeclaredMethod(targets.utilsMaxHeight)
        val heightChanged = settings.heightScaleEnabled && settings.heightScale != 0f

        hook(
            loader.loadClass(targets.allAppsSpecHelper).getDeclaredMethod("c", Context::class.java, wrapper),
            "all-apps-spec",
        ) { chain ->
            val result = chain.proceed()
            runCatching {
                val owner = chain.args.getOrNull(1)?.let { getTurbo.invoke(it) } as? ViewGroup
                    ?: return@runCatching result
                val context = chain.args.getOrNull(0) as? Context ?: return@runCatching result
                val viewport = measureWidth.get()?.takeIf { it > 0 } ?: owner.width.takeIf { it > 0 }
                    ?: context.resources.displayMetrics.widthPixels
                val oppositePadding = if (isLeft.invoke(owner) == true) owner.paddingRight else owner.paddingLeft
                val gap = context.resources.getIdentifier("dp_8", "dimen", "com.miui.securitycenter")
                    .takeIf { it != 0 }?.let { context.resources.getDimensionPixelSize(it) }
                    ?: return@runCatching result
                val available = viewport - (getDockWidth.invoke(owner) as Int) - oppositePadding - 2 * gap
                val originalWidth = specWidth.invoke(result) as Int
                val originalColumns = specColumns.invoke(result) as Int
                val adapted = sidebarAllAppsSpec(originalColumns, originalWidth, available)
                if (adapted.width == originalWidth && adapted.columns == originalColumns) result
                else newSpec.newInstance(adapted.columns, adapted.width)
            }.onFailure { logOnce("Could not adapt sidebar all-apps specification", it) }.getOrDefault(result)
        }

        hook(
            turbo.getDeclaredMethod("onMeasure", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType),
            "adaptive-parent-measure",
        ) { chain ->
            val owner = chain.thisObject as? ViewGroup ?: return@hook chain.proceed()
            val widthSpec = chain.args.getOrNull(0) as? Int ?: return@hook chain.proceed()
            val heightSpec = chain.args.getOrNull(1) as? Int ?: return@hook chain.proceed()
            val oldWidth = measureWidth.get()
            val oldParentRead = parentHeightRead.get()
            measureWidth.set(View.MeasureSpec.getSize(widthSpec))
            var adjustedHeightSpec = heightSpec
            try {
                runCatching {
                    (getApps.invoke(owner) as? View)?.let { apps ->
                        val measuredWidth = View.MeasureSpec.getSize(widthSpec).takeIf { it > 0 }
                            ?: owner.width.takeIf { it > 0 } ?: apps.width
                        val oppositePadding = if (isLeft.invoke(owner) == true) owner.paddingRight
                        else owner.paddingLeft
                        val availableWidth = measuredWidth - (getDockWidth.invoke(owner) as Int) - oppositePadding
                        val previous = panelMeasureStates[apps]
                        val configuration = owner.resources.configuration
                        if (previous == null || previous.availableWidth != availableWidth ||
                            previous.configuration != configuration
                        ) {
                            updatePanel.invoke(apps)
                            panelMeasureStates[apps] = PanelMeasureState(availableWidth, Configuration(configuration))
                        }
                        val dock = getDock.invoke(owner) as? View
                        val params = apps.layoutParams as? RelativeLayout.LayoutParams
                        if (dock != null && dock.id > 0 && dock.parent === owner && apps.parent === owner &&
                            params != null &&
                            (params.getRule(RelativeLayout.ALIGN_TOP) != dock.id ||
                                params.getRule(RelativeLayout.ALIGN_BOTTOM) != dock.id ||
                                params.height != ViewGroup.LayoutParams.WRAP_CONTENT ||
                                params.topMargin != 0 || params.bottomMargin != 0)
                        ) {
                            // RelativeLayout measures the rail first, then derives this card's
                            // exact bounds from it, including bottom anchoring and edit animation.
                            params.addRule(RelativeLayout.ALIGN_TOP, dock.id)
                            params.addRule(RelativeLayout.ALIGN_BOTTOM, dock.id)
                            params.height = ViewGroup.LayoutParams.WRAP_CONTENT
                            params.topMargin = 0
                            params.bottomMargin = 0
                            apps.layoutParams = params
                        }
                    }
                    (getBox.invoke(owner) as? SidebarToolboxScaleLayout)?.let { box ->
                        val (width, height) = inNativeBoxRead {
                            (getBoxWidth.invoke(owner) as Int) to (getBoxHeight.invoke(owner) as Int)
                        }
                        val oppositePadding = if (isLeft.invoke(owner) == true) owner.paddingRight
                        else owner.paddingLeft
                        val margins = box.layoutParams as? ViewGroup.MarginLayoutParams
                        val viewport = View.MeasureSpec.getSize(widthSpec).takeIf { it > 0 }
                            ?: owner.context.resources.displayMetrics.widthPixels
                        val available = viewport - (getDockWidth.invoke(owner) as Int) - oppositePadding -
                            (margins?.leftMargin ?: 0) - (margins?.rightMargin ?: 0)
                        val windowHeight = owner.rootView.height.takeIf { it > 0 }
                            ?: owner.context.resources.displayMetrics.heightPixels
                        val ownerMargins = owner.layoutParams as? ViewGroup.MarginLayoutParams
                        val maxHeight = windowHeight - (ownerMargins?.topMargin ?: 0) -
                            (ownerMargins?.bottomMargin ?: 0) - owner.paddingTop - owner.paddingBottom -
                            (margins?.topMargin ?: 0) - (margins?.bottomMargin ?: 0)
                        val dock = (getDock.invoke(owner) as? View)?.takeIf {
                            it.id > 0 && it.parent === owner && box.parent === owner
                        }
                        box.configure(width, height, available, maxHeight)
                        val params = box.layoutParams as? RelativeLayout.LayoutParams
                        if (dock != null && params != null &&
                            (params.getRule(RelativeLayout.ALIGN_TOP) != dock.id ||
                                params.getRule(RelativeLayout.ALIGN_BOTTOM) != dock.id ||
                                params.topMargin != 0 || params.bottomMargin != 0)
                        ) {
                            // Use the same final edge constraints as the all-apps card, instead
                            // of reading a sibling's provisional height during parent measurement.
                            params.addRule(RelativeLayout.ALIGN_TOP, dock.id)
                            params.addRule(RelativeLayout.ALIGN_BOTTOM, dock.id)
                            params.topMargin = 0
                            params.bottomMargin = 0
                            box.layoutParams = params
                        }
                    }
                    if (heightChanged) {
                        // Only the common container grows. Fitted cards keep their native content
                        // measurement inside their own scaled footprint and rounded outline.
                        val children = listOfNotNull(
                            getDock.invoke(owner) as? View,
                            getBox.invoke(owner) as? View,
                            getApps.invoke(owner) as? View,
                        )
                        val needed = children.maxOfOrNull { view ->
                            val params = view.layoutParams
                            val margins = params as? ViewGroup.MarginLayoutParams
                            val contentHeight = (view as? SidebarToolboxScaleLayout)?.fit?.height
                                ?: params?.height?.takeIf { it > 0 } ?: 0
                            contentHeight + (margins?.topMargin ?: 0) + (margins?.bottomMargin ?: 0)
                        } ?: 0
                        val minimum = maxOf(
                            nativeLimit.invoke(null) as Int,
                            needed + owner.paddingTop + owner.paddingBottom,
                        )
                        if (vertical.invoke(null, owner.context) == true) {
                            parentHeightRead.set(minimum)
                        } else if (View.MeasureSpec.getMode(heightSpec) != View.MeasureSpec.UNSPECIFIED &&
                            minimum > View.MeasureSpec.getSize(heightSpec)
                        ) {
                            adjustedHeightSpec = View.MeasureSpec.makeMeasureSpec(
                                minimum,
                                View.MeasureSpec.getMode(heightSpec),
                            )
                        }
                        owner.clipChildren = false
                        owner.clipToPadding = false
                    }
                }.onFailure { logOnce("Could not adapt sidebar parent bounds", it) }
                chain.proceed(arrayOf<Any?>(widthSpec, adjustedHeightSpec))
            } finally {
                if (oldWidth == null) measureWidth.remove() else measureWidth.set(oldWidth)
                if (oldParentRead == null) parentHeightRead.remove() else parentHeightRead.set(oldParentRead)
            }
        }
    }

    private fun installAdaptiveAppItems(loader: ClassLoader) {
        val factory = loader.loadClass("com.miui.dock.allapps.b")
            .getDeclaredMethod("m", ViewGroup::class.java, Int::class.javaPrimitiveType)
        hook(factory, "all-apps-item") { chain ->
            val result = chain.proceed()
            runCatching {
                val root = result as? LinearLayout ?: return@runCatching result
                val layout = root.resources.getIdentifier("layout_apps_view_icon", "layout", "com.miui.securitycenter")
                if (layout == 0 || chain.args.getOrNull(1) != layout) result
                else SidebarAllAppsItemLayout.adapt(root)
            }.onFailure { logOnce("Could not adapt sidebar app item", it) }.getOrDefault(result)
        }
    }

    private inline fun <T> inHeightScope(block: () -> T): T {
        val previous = dockHeightScope.get()
        dockHeightScope.set(true)
        return try {
            block()
        } finally {
            if (previous == null) dockHeightScope.remove() else dockHeightScope.set(previous)
        }
    }

    private inline fun <T> withoutHeightScope(block: () -> T): T {
        val previous = dockHeightScope.get()
        dockHeightScope.remove()
        return try {
            block()
        } finally {
            if (previous == null) dockHeightScope.remove() else dockHeightScope.set(previous)
        }
    }

    private inline fun <T> inNativeBoxRead(block: () -> T): T {
        val previous = nativeBoxRead.get()
        nativeBoxRead.set(true)
        return try {
            block()
        } finally {
            if (previous == null) nativeBoxRead.remove() else nativeBoxRead.set(previous)
        }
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

    private fun logOnce(label: String, error: Throwable) {
        if (loggedErrors.add(label)) HookHelper.log("$tag: $label", error)
    }

    private companion object {
        const val NEWBOX = "com.miui.gamebooster.windowmanager.newbox."
        const val TURBO = NEWBOX + "TurboLayout"
    }
}
