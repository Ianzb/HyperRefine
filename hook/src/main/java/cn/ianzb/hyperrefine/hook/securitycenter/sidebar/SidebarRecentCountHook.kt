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
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * SecurityCenter: limit how many recent / predicted apps the dock appends after pinned apps.
 *
 * The host rebuilds the dock in `m()` (clear list, add pinned apps) and then calls the private
 * append method `k(...)` twice (predicted and default suggestion lists), stopping at
 * `pinnedNames.size + 8`. When configured below 8, the list is trimmed back to
 * `resolvedPinnedSize + recentCount` after each append call; configured 0 keeps pinned apps only.
 * Target class / method / field shapes are validated before hooking; any mismatch keeps the
 * host's native behavior.
 */
class SidebarRecentCountHook : BaseHook() {

    override val key: String = SidebarKeys.RECENT_COUNT
    override val keys: List<String> = listOf(SidebarKeys.RECENT_COUNT)

    private var installed = false
    private val reloadScope = SidebarReloadScope()
    private val loggedErrors = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var dockListField: Field? = null

    @Volatile
    private var dockListLookupDone = false

    override fun init() {
        if (installed) return
        if (readSidebarRecentCount() >= SIDEBAR_RECENT_COUNT_DEFAULT) return
        val loader = target.classLoader ?: return
        val targets = runCatching { SidebarTargets.resolve(loader) }
            .onFailure { logOnce("Could not resolve sidebar targets", it) }
            .getOrNull() ?: return
        val managerName = targets.dockManager ?: run {
            HookHelper.log("$tag: recent app count is not mapped for ${targets.name}, skip")
            return
        }
        val managerCls = runCatching { loader.loadClass(managerName) }.getOrNull()
        if (managerCls == null) {
            HookHelper.log("$tag: $managerName not found, skip")
            return
        }
        val reload = managerCls.declaredMethods.firstOrNull { method ->
            method.name == "m" && method.parameterCount == 0 && method.returnType == Void.TYPE
        }
        val append = managerCls.declaredMethods.firstOrNull { method ->
            method.name == "k" && method.returnType == Void.TYPE &&
                method.parameterTypes.size == 6 &&
                method.parameterTypes[0] == Context::class.java &&
                (1..4).all { method.parameterTypes[it] == List::class.java } &&
                method.parameterTypes[5] == Int::class.javaPrimitiveType
        }
        if (reload == null || append == null) {
            HookHelper.log("$tag: sidebar dock manager shape mismatch on ${managerCls.name}, skip")
            return
        }
        installHooks(reload, append)
        installed = true
    }

    private fun installHooks(reload: Method, append: Method) {
        runCatching { reload.isAccessible = true }
        runCatching { append.isAccessible = true }
        HookHelper.deoptimize(append)
        val handle = HookHelper.intercept(reload, mode = XposedInterface.ExceptionMode.PROTECTIVE) { chain ->
            val manager = chain.thisObject ?: return@intercept chain.proceed()
            reloadScope.during(manager, readSidebarRecentCount()) { chain.proceed() }
        }
        try {
            HookHelper.intercept(append, mode = XposedInterface.ExceptionMode.PROTECTIVE) { chain ->
                val manager = chain.thisObject ?: return@intercept chain.proceed()
                val list = resolveDockList(manager) ?: return@intercept chain.proceed()
                val limit = reloadScope.limit(manager, list) ?: return@intercept chain.proceed()
                val before = list.size
                val result = chain.proceed()
                runCatching {
                    if (resolveDockList(manager) === list) {
                        trimDockList(list, maxOf(before, limit))
                    }
                }.onFailure { logOnce("Could not trim recent sidebar apps", it) }
                result
            }
        } catch (failure: Throwable) {
            runCatching { handle.unhook() }.onFailure { failure.addSuppressed(it) }
            throw failure
        }
    }

    private fun resolveDockList(manager: Any): MutableList<*>? {
        if (!dockListLookupDone) {
            synchronized(this) {
                if (!dockListLookupDone) {
                    dockListField = findDockListField(manager)
                    dockListLookupDone = true
                }
            }
        }
        val field = dockListField ?: return null
        return runCatching { field.get(manager) as? MutableList<*> }
            .onFailure { logOnce("Could not read sidebar dock list", it) }
            .getOrNull()
    }

    private fun findDockListField(manager: Any): Field? {
        var current: Class<*>? = manager.javaClass
        var found: Field? = null
        while (current != null && current != Any::class.java) {
            for (field in current.declaredFields) {
                if (Modifier.isStatic(field.modifiers)) continue
                if (!List::class.java.isAssignableFrom(field.type)) continue
                val value = runCatching {
                    field.isAccessible = true
                    field.get(manager)
                }.getOrNull()
                if (value is CopyOnWriteArrayList<*>) {
                    if (found != null) {
                        HookHelper.log("$tag: multiple CopyOnWriteArrayList fields on ${manager.javaClass.name}, skip")
                        return null
                    }
                    found = field
                }
            }
            current = current.superclass
        }
        if (found == null) {
            HookHelper.log("$tag: CopyOnWriteArrayList dock field not found on ${manager.javaClass.name}, skip")
        }
        return found
    }

    private fun trimDockList(dockList: MutableList<*>, limit: Int) {
        val end = dockList.size
        if (end > limit) dockList.subList(limit, end).clear()
    }

    private fun logOnce(label: String, error: Throwable) {
        if (loggedErrors.add(label)) HookHelper.log("$tag: $label", error)
    }
}

/** 两次追加只在同一管理器的同一轮重建内共享固定项数量。 */
internal class SidebarReloadScope {
    private class Frame(val owner: Any, val count: Int) {
        var list: List<*>? = null
        var limit = 0
    }

    private val current = ThreadLocal<Frame>()

    fun <T> during(owner: Any, count: Int, block: () -> T): T {
        val previous = current.get()
        current.set(Frame(owner, count))
        return try {
            block()
        } finally {
            if (previous == null) current.remove() else current.set(previous)
        }
    }

    fun limit(owner: Any, list: List<*>): Int? {
        val frame = current.get() ?: return null
        if (frame.owner !== owner || frame.count >= SIDEBAR_RECENT_COUNT_DEFAULT) return null
        if (frame.list == null) {
            frame.list = list
            frame.limit = sidebarRecentAppLimit(list.size, frame.count)
        }
        return frame.limit.takeIf { frame.list === list }
    }
}
