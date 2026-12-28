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

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/** SecurityCenter: synchronize the selector capacity and the rail's edit slots. */
class SidebarIconCountHook : BaseHook() {
    override val key: String = SidebarKeys.ICON_COUNT_MODE
    override val keys: List<String> = listOf(SidebarKeys.ICON_COUNT_MODE, SidebarKeys.ICON_COUNT_CUSTOM)

    private var installed = false
    private val comparisonScope = ThreadLocal<Boolean>()
    private val loggedErrors = ConcurrentHashMap.newKeySet<String>()

    override fun init() {
        if (installed) return
        val loader = target.classLoader ?: return
        val limit = readSidebarIconCountSettings().limit ?: return
        installed = true
        runCatching { installHooks(loader, limit) }
            .onFailure { logOnce("Could not install sidebar icon capacity", it) }
    }

    private fun installHooks(loader: ClassLoader, limit: Int) {
        val targets = SidebarTargets.resolve(loader)
        val helper = loader.loadClass("com.miui.gamebooster.windowmanager.newbox.r0")
        val edit = helper.getDeclaredMethod("c", List::class.java, Int::class.javaPrimitiveType)
        val add = helper.getDeclaredMethod(
            "d",
            List::class.java,
            loader.loadClass("com.miui.gamebooster.windowmanager.newbox.y"),
            loader.loadClass(targets.item),
            Int::class.javaPrimitiveType,
        )
        val viewModel = loader.loadClass(targets.allAppsViewModel)
        val count = viewModel.getDeclaredMethod("J")
        val callers = listOf("x", "y", "z").map { viewModel.getDeclaredMethod(it, List::class.java) } +
            loader.loadClass("${targets.allAppsViewModel}\$i").getDeclaredMethod("invokeSuspend", Any::class.java)
        val app = loader.loadClass(targets.app)
        val shortcut = loader.loadClass(targets.shortcut)
        val getApp = app.getDeclaredMethod("g")
        val appKind = getApp.returnType.getDeclaredField("e").apply { isAccessible = true }
        // Resolve the entire version-specific boundary before registering any hook.
        callers.forEach { method ->
            hook(method, "scope:${method.declaringClass.name}:${method.name}") { chain ->
                val previous = comparisonScope.get()
                comparisonScope.set(true)
                try {
                    chain.proceed()
                } finally {
                    if (previous == null) comparisonScope.remove() else comparisonScope.set(previous)
                }
            }
        }
        hook(count, "selection-capacity") { chain ->
            val result = chain.proceed()
            // All scoped callers use J() only for size()/16 predicates, as checked in smali.
            // Actual models, persistence, adapter counts and ordinary List.size stay intact.
            if (comparisonScope.get() == true && result is List<*>) {
                Collections.nCopies<Any?>(sidebarNativeComparisonCount(result.size, limit), null)
            } else {
                result
            }
        }
        hook(edit, "edit-slots") { chain ->
            val args = chain.args
            // Keep existing pins when lowering the limit. Saving an unchanged edit session
            // must not silently delete the user's previously saved applications.
            val slotLimit = try {
                val source = args.getOrNull(0) as? List<*>
                val existing = source?.count { item ->
                    shortcut.isInstance(item) ||
                        app.isInstance(item) && appKind.getInt(getApp.invoke(item)) == 0
                } ?: 0
                maxOf(limit, existing)
            } catch (t: Throwable) {
                logOnce("Could not count sidebar edit slots", t)
                null
            }
            if (slotLimit == null) chain.proceed()
            else chain.proceed(arrayOf<Any?>(args.getOrNull(0), slotLimit))
        }
        hook(add, "add-slot") { chain ->
            val args = chain.args
            chain.proceed(arrayOf<Any?>(args.getOrNull(0), args.getOrNull(1), args.getOrNull(2), limit))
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
}
