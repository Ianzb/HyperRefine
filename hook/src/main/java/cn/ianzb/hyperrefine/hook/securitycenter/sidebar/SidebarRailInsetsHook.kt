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

import android.content.res.Configuration
import android.graphics.Outline
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** Required dual-column rail geometry; preserve host children, listeners and animations. */
internal class SidebarRailInsetsHook(
    private val loader: ClassLoader,
    private val settings: SidebarAppearanceSettings,
    private val spacing: SidebarColumnSpacingSettings,
    private val shape: SidebarShapeSettings,
    private val logError: (String, Throwable) -> Unit,
) {
    private class Item(icon: View, placeholder: View, indicator: View) {
        val icon = WeakReference(icon)
        val placeholder = WeakReference(placeholder)
        val indicator = WeakReference(indicator)
        val badgeWidth = indicator.layoutParams.width
        val badgeHeight = indicator.layoutParams.height
    }

    private class InsetsState {
        val outline = Outline()
        var width = -1
        var shortEdge = -1
        var provider: ViewOutlineProvider? = null
        var configuration: Configuration? = null
        var fit: SidebarRailInsets? = null
    }

    private val items = Collections.synchronizedMap(WeakHashMap<FrameLayout, Item>())
    private val listInsets = Collections.synchronizedMap(WeakHashMap<View, SidebarRailInsets>())
    private val dockInsets = Collections.synchronizedMap(WeakHashMap<View, InsetsState>())

    fun install() {
        val targets = SidebarTargets.resolve(loader)
        val dockType = loader.loadClass("com.miui.gamebooster.windowmanager.newbox.p0")
        val recyclerType = loader.loadClass("androidx.recyclerview.widget.RecyclerView")
        val gridType = loader.loadClass("androidx.recyclerview.widget.GridLayoutManager")
        val gridParams = loader.loadClass("androidx.recyclerview.widget.GridLayoutManager\$b")
        val spanIndex = gridParams.getDeclaredMethod("a")
        val position = gridParams.getMethod("getViewLayoutPosition")
        val holder = loader.loadClass("${targets.adapter}\$f")
        val iconField = holder.getDeclaredField("b").apply { isAccessible = true }
        val placeholderField = holder.getDeclaredField("c").apply { isAccessible = true }
        val indicatorField = holder.getDeclaredField("e").apply { isAccessible = true }
        val itemView = loader.loadClass("androidx.recyclerview.widget.RecyclerView\$c0")
            .getDeclaredField("itemView").apply { isAccessible = true }

        fun dimensions(dock: View, width: Int): SidebarRailInsets {
            val state = synchronized(dockInsets) { dockInsets.getOrPut(dock) { InsetsState() } }
            val configuration = dock.resources.configuration
            // Heights above the rail width cannot change its round-rect radius. Avoid resource
            // lookups and outline allocation on every height animation frame.
            val shortEdge = dock.measuredHeight.takeIf { it > 0 }?.coerceAtMost(width) ?: width
            state.fit?.let { fit ->
                if (state.width == width && state.shortEdge == shortEdge &&
                    state.provider === dock.outlineProvider && state.configuration == configuration
                ) return fit
            }
            val density = dock.resources.displayMetrics.density
            val iconId = dock.resources.getIdentifier("dock_item_edge", "dimen", "com.miui.securitycenter")
            val nativeIcon = if (iconId == 0) (48f * density).roundToInt()
            else dock.resources.getDimensionPixelSize(iconId)
            val requested = sidebarScaledSize(
                nativeIcon,
                if (settings.iconScaleEnabled) settings.iconScale else 0f,
                minimum = 0,
            )
            val radiusId = dock.resources.getIdentifier("global_dock_bg_radius", "dimen", "com.miui.securitycenter")
            val nativeRadius = if (radiusId == 0) 24f * density else dock.resources.getDimension(radiusId)
            val fallback = sidebarAdjustedRadius(
                nativeRadius,
                if (shape.radiusEnabled) shape.radius else 0f,
                density,
            )
            val outline = state.outline
            outline.setEmpty()
            val radius = runCatching {
                dock.outlineProvider?.getOutline(dock, outline)
                if (outline.isEmpty) fallback else outline.radius.takeIf { it >= 0f } ?: fallback
            }.getOrDefault(fallback)
            return sidebarRailInsets(
                width,
                sidebarCardRadius(radius, width, dock.measuredHeight),
                requested,
                density,
                spacing,
            ).also {
                state.width = width
                state.shortEdge = shortEdge
                state.provider = dock.outlineProvider
                state.configuration = Configuration(configuration)
                state.fit = it
            }
        }

        hook(
            loader.loadClass(targets.adapter)
                .getDeclaredMethod(targets.adapterCreateHolder, ViewGroup::class.java, Int::class.javaPrimitiveType),
            "register-item",
        ) { chain ->
            val result = chain.proceed()
            runCatching {
                val root = itemView.get(result) as? FrameLayout ?: return@runCatching
                val icon = iconField.get(result) as? View ?: return@runCatching
                val placeholder = placeholderField.get(result) as? View ?: return@runCatching
                val indicator = indicatorField.get(result) as? View ?: return@runCatching
                if (listOf(icon, placeholder, indicator).all {
                        it.parent === root && it.layoutParams is FrameLayout.LayoutParams
                    }
                ) items[root] = Item(icon, placeholder, indicator)
            }.onFailure { logError("Could not register rail icon geometry", it) }
            result
        }

        // Only RecyclerViews directly owned by the rail enter the padding path. Do not hook
        // framework FrameLayout.onMeasure, which also runs for every unrelated tool-card view.
        hook(
            recyclerType.getDeclaredMethod(
                "onMeasure",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            ),
            "list-measure",
        ) { chain ->
            val list = chain.thisObject as? View ?: return@hook chain.proceed()
            val dock = list.parent as? View ?: return@hook chain.proceed()
            if (dock.javaClass != dockType) return@hook chain.proceed()
            runCatching {
                val widthSpec = chain.args.getOrNull(0) as? Int ?: 0
                val width = View.MeasureSpec.getSize(widthSpec).takeIf { it > 0 } ?: list.measuredWidth
                if (width > 0) {
                    val fit = dimensions(dock, width)
                    listInsets[list] = fit
                    if (list.paddingLeft != fit.edge || list.paddingRight != fit.edge || list.paddingTop != fit.edge) {
                        list.setPadding(fit.edge, fit.edge, fit.edge, list.paddingBottom)
                    }
                }
            }.onFailure { logError("Could not measure rail padding", it) }
            chain.proceed()
        }

        // Run before GridLayoutManager's measurement-cache check so changed child geometry
        // can force the real item to measure. Preserve the host's native child and animations.
        hook(
            gridType.getDeclaredMethod(
                "P",
                View::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
            ),
            "item-measure",
        ) { chain ->
            val root = chain.args.getOrNull(0) as? FrameLayout ?: return@hook chain.proceed()
            runCatching {
                val item = items[root] ?: return@runCatching
                val list = root.parent as? ViewGroup ?: return@runCatching
                val dock = list.parent as? View ?: return@runCatching
                if (dock.javaClass != dockType || !gridParams.isInstance(root.layoutParams)) return@runCatching
                val fit = listInsets[list] ?: dimensions(
                    dock,
                    list.measuredWidth.takeIf { it > 0 } ?: dock.measuredWidth,
                )
                val params = root.layoutParams
                val span = spanIndex.invoke(params) as Int
                val adapterPosition = position.invoke(params) as Int
                if (span !in 0..1 || adapterPosition < 0) return@runCatching
                val leftColumn = (span == 0) != (list.layoutDirection == View.LAYOUT_DIRECTION_RTL)
                val widthSpec = chain.args.getOrNull(1) as? Int ?: 0
                val cellWidth = View.MeasureSpec.getSize(widthSpec)
                val size = fit.icon.coerceAtMost(cellWidth.coerceAtLeast(0))
                val top = if (adapterPosition < 2) 0 else (8f * root.resources.displayMetrics.density).roundToInt()
                val alignment = Gravity.TOP or if (leftColumn) Gravity.LEFT else Gravity.RIGHT
                var changed = false
                fun alignIcon(view: View?) {
                    val params = view?.layoutParams as? FrameLayout.LayoutParams ?: return
                    if (params.width == size && params.height == size && params.gravity == alignment &&
                        params.topMargin == top && params.leftMargin == 0 && params.rightMargin == 0 &&
                        params.marginStart == 0 && params.marginEnd == 0 && params.bottomMargin == 0
                    ) return
                    params.apply {
                        width = size
                        height = size
                        gravity = alignment
                        topMargin = top
                        leftMargin = 0
                        rightMargin = 0
                        marginStart = 0
                        marginEnd = 0
                        bottomMargin = 0
                    }
                    view.forceLayout()
                    changed = true
                }
                alignIcon(item.icon.get())
                alignIcon(item.placeholder.get())
                // Keep the edit indicator fully inside its icon, preserving its real
                // view and Folme scale/alpha state instead of transforming the root.
                item.indicator.get()?.let { badge ->
                    val badgeWidth = item.badgeWidth.coerceIn(0, size)
                    val badgeHeight = item.badgeHeight.coerceIn(0, size)
                    val badgeLeft = (if (leftColumn) 0 else cellWidth - size) + size - badgeWidth
                    val params = badge.layoutParams as FrameLayout.LayoutParams
                    if (params.width != badgeWidth || params.height != badgeHeight ||
                        params.gravity != (Gravity.TOP or Gravity.LEFT) || params.leftMargin != badgeLeft ||
                        params.topMargin != top || params.rightMargin != 0 || params.bottomMargin != 0
                    ) {
                        params.apply {
                            width = badgeWidth
                            height = badgeHeight
                            gravity = Gravity.TOP or Gravity.LEFT
                            marginStart = Int.MIN_VALUE
                            marginEnd = Int.MIN_VALUE
                            leftMargin = badgeLeft
                            rightMargin = 0
                            topMargin = top
                            bottomMargin = 0
                        }
                        badge.forceLayout()
                        changed = true
                    }
                }
                if (changed) root.forceLayout()
            }.onFailure { logError("Could not measure aligned rail icons", it) }
            chain.proceed()
        }
    }

    private fun hook(method: Method, label: String, callback: (XposedInterface.Chain) -> Any?) {
        HookHelper.deoptimize(method)
        HookHelper.intercept(method, mode = XposedInterface.ExceptionMode.PROTECTIVE) { chain ->
            try {
                callback(chain)
            } catch (t: Throwable) {
                logError("$label failed", t)
                throw t
            }
        }
    }
}
