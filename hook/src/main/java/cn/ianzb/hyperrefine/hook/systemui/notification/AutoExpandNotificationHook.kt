/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) 2026 HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package cn.ianzb.hyperrefine.hook.systemui.notification

import android.service.notification.StatusBarNotification
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

/**
 * 通知自动展开：修改 RowAppearanceCoordinator 的官方展开开关字段，
 * 并在首条模式开启「忽略焦点」时从渲染前列表中过滤焦点通知。
 * 偏好变化时对已挂载的协调器重新应用最新模式，关闭后恢复实例原始字段值。
 */
class AutoExpandNotificationHook : BaseHook() {
    override val key: String = NotificationExtraKeys.AUTO_EXPAND

    private data class ExpandSnapshot(val mode: String, val ignoreFocus: Boolean)

    @Volatile
    private var snapshot = ExpandSnapshot(
        NotificationExtraKeys.AUTO_EXPAND_DEFAULT,
        false,
    )

    private val coordinators: MutableMap<Any, BooleanArray> =
        Collections.synchronizedMap(WeakHashMap())

    override fun init() {
        val loader = target.classLoader
        val coordinatorClass = findClassOrNull(COORDINATOR_CLASS, loader)
            ?: throw IllegalStateException("$tag: RowAppearanceCoordinator not found")
        val attachMethods = coordinatorClass.methodsNamed("attach").filter { method ->
            !Modifier.isStatic(method.modifiers) &&
                !Modifier.isAbstract(method.modifiers) &&
                method.returnType == Void.TYPE
        }
        check(attachMethods.isNotEmpty()) {
            "$tag: RowAppearanceCoordinator.attach signature mismatch"
        }

        val autoExpandFirstField = coordinatorClass.requiredMutableBooleanField("mAutoExpandFirstNotification")
        val alwaysExpandUngroupedField =
            coordinatorClass.requiredMutableBooleanField("mAlwaysExpandNonGroupedNotification")

        snapshot = readSnapshot()
        attachMethods.forEach { attachMethod ->
            safeAfter(attachMethod, label = "autoExpandAttach") { param ->
                val coordinator = param.thisObject ?: return@safeAfter
                if (!coordinatorClass.isInstance(coordinator)) return@safeAfter
                val original = captureOriginal(
                    coordinator,
                    autoExpandFirstField,
                    alwaysExpandUngroupedField,
                )
                applyMode(
                    coordinator,
                    original,
                    snapshot.mode,
                    autoExpandFirstField,
                    alwaysExpandUngroupedField,
                )
            }
        }
        HookPrefs.registerForKeys(
            setOf(
                NotificationExtraKeys.AUTO_EXPAND,
                NotificationExtraKeys.AUTO_EXPAND_IGNORE_FOCUS,
            ),
        ) {
            try {
                snapshot = readSnapshot()
                applyStoredCoordinators(autoExpandFirstField, alwaysExpandUngroupedField)
            } catch (t: Throwable) {
                HookHelper.log("$tag: preference listener failed", t)
            }
        }

        installFocusFilter(loader)
    }

    private fun readSnapshot(): ExpandSnapshot {
        val mode = HookPrefs.getString(
            NotificationExtraKeys.AUTO_EXPAND,
            NotificationExtraKeys.AUTO_EXPAND_DEFAULT,
        ) ?: NotificationExtraKeys.AUTO_EXPAND_DEFAULT
        return ExpandSnapshot(
            mode = NotificationExpandPolicy.normalizeMode(mode),
            ignoreFocus = HookPrefs.getBoolean(
                NotificationExtraKeys.AUTO_EXPAND_IGNORE_FOCUS,
                false,
            ),
        )
    }

    private fun captureOriginal(
        coordinator: Any,
        autoExpandFirstField: Field,
        alwaysExpandUngroupedField: Field,
    ): BooleanArray = synchronized(coordinators) {
        coordinators[coordinator] ?: booleanArrayOf(
            autoExpandFirstField.getBoolean(coordinator),
            alwaysExpandUngroupedField.getBoolean(coordinator),
        ).also { coordinators[coordinator] = it }
    }

    private fun applyStoredCoordinators(
        autoExpandFirstField: Field,
        alwaysExpandUngroupedField: Field,
    ) {
        val mode = snapshot.mode
        val stored = synchronized(coordinators) {
            coordinators.entries.map { it.key to it.value }
        }
        stored.forEach { (coordinator, original) ->
            applyMode(
                coordinator,
                original,
                mode,
                autoExpandFirstField,
                alwaysExpandUngroupedField,
            )
        }
    }

    private fun applyMode(
        coordinator: Any,
        original: BooleanArray,
        mode: String,
        autoExpandFirstField: Field,
        alwaysExpandUngroupedField: Field,
    ) {
        val field = NotificationExpandPolicy.fieldFor(mode)
        autoExpandFirstField.setBoolean(
            coordinator,
            if (field == AutoExpandField.FIRST) true else original[0],
        )
        alwaysExpandUngroupedField.setBoolean(
            coordinator,
            if (field == AutoExpandField.UNGROUPED) true else original[1],
        )
    }

    private fun installFocusFilter(loader: ClassLoader?) {
        val members = try {
            resolveFocusFilterMembers(loader)
        } catch (t: Throwable) {
            HookHelper.log("$tag: ignore-focus filter resolution failed", t)
            null
        }
        if (members == null) {
            HookHelper.log("$tag: ignore-focus filter skipped (anchors unavailable)")
            return
        }
        val extractor: (Any?) -> Boolean? = { item -> extractFocus(item, members) }
        members.renderMethods.forEach { method ->
            try {
                safeBefore(method, label = "autoExpandFocusFilter") { param ->
                    val current = snapshot
                    if (!NotificationExpandPolicy.shouldFilterFocus(current.mode, current.ignoreFocus)) {
                        return@safeBefore
                    }
                    @Suppress("UNCHECKED_CAST")
                    val rawList = param.args.getOrNull(0) as? List<Any?> ?: return@safeBefore
                    val filtered = NotificationExpandPolicy.filterFocusedEntries(
                        mode = current.mode,
                        ignoreFocus = current.ignoreFocus,
                        items = rawList,
                        focusState = extractor,
                    ) ?: return@safeBefore
                    param.setArg(0, ArrayList(filtered))
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: ignore-focus filter hook failed: ${method.name}", t)
            }
        }
    }

    private fun extractFocus(item: Any?, members: FocusFilterMembers): Boolean? {
        if (item == null || !members.pipelineEntryClass.isInstance(item)) return null
        return try {
            val listEntry = members.asListEntry.invoke(item) ?: return null
            if (!members.listEntryClass.isInstance(listEntry)) return null
            val representative = members.getRepresentativeEntry.invoke(listEntry) ?: return null
            if (!members.notificationEntryClass.isInstance(representative)) return null
            val sbn = members.mSbn.get(representative) ?: return null
            if (!members.expandedNotificationClass.isInstance(sbn)) return null
            members.mIsFocusNotification.getBoolean(sbn)
        } catch (_: Throwable) {
            null
        }
    }

    private fun resolveFocusFilterMembers(loader: ClassLoader?): FocusFilterMembers? {
        val filterClass = findClassOrNull(FOCUS_FILTER_CLASS, loader) ?: return null
        val renderMethods = findRenderMethods(filterClass)
        if (renderMethods.isEmpty()) return null
        val pipelineClass = findClassOrNull(PIPELINE_ENTRY_CLASS, loader) ?: return null
        val listEntryClass = findClassOrNull(LIST_ENTRY_CLASS, loader) ?: return null
        val notificationEntryClass = findClassOrNull(NOTIFICATION_ENTRY_CLASS, loader) ?: return null
        val expandedClass = findClassOrNull(EXPANDED_NOTIFICATION_CLASS, loader) ?: return null

        val asListEntry = pipelineClass.methodOrNull("asListEntry") ?: return null
        if (!isCompatibleNoArgMethod(asListEntry, listEntryClass)) return null
        val getRepresentativeEntry = listEntryClass.methodOrNull("getRepresentativeEntry") ?: return null
        if (!isCompatibleNoArgMethod(getRepresentativeEntry, notificationEntryClass)) return null
        val mSbn = notificationEntryClass.fieldOrNull("mSbn") ?: return null
        if (Modifier.isStatic(mSbn.modifiers) || !isSbnType(mSbn.type, expandedClass)) return null
        val mIsFocus = expandedClass.fieldOrNull("mIsFocusNotification") ?: return null
        if (Modifier.isStatic(mIsFocus.modifiers) || mIsFocus.type != Boolean::class.javaPrimitiveType) {
            return null
        }
        return FocusFilterMembers(
            renderMethods = renderMethods,
            pipelineEntryClass = pipelineClass,
            listEntryClass = listEntryClass,
            notificationEntryClass = notificationEntryClass,
            expandedNotificationClass = expandedClass,
            asListEntry = asListEntry,
            getRepresentativeEntry = getRepresentativeEntry,
            mSbn = mSbn,
            mIsFocusNotification = mIsFocus,
        )
    }

    private fun findRenderMethods(clazz: Class<*>): List<Method> {
        val found = LinkedHashMap<String, Method>()
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            val declared = try {
                current.declaredMethods
            } catch (_: Throwable) {
                emptyArray<Method>()
            }
            for (method in declared) {
                if (!method.name.startsWith(RENDER_METHOD_PREFIX)) continue
                if (method.parameterTypes.isEmpty()) continue
                if (!List::class.java.isAssignableFrom(method.parameterTypes[0])) continue
                val signature = method.name + method.parameterTypes.joinToString(",") { it.name }
                if (signature in found) continue
                try {
                    method.isAccessible = true
                } catch (_: Throwable) {
                }
                found[signature] = method
            }
            current = current.superclass
        }
        return found.values.toList()
    }

    private fun isCompatibleNoArgMethod(method: Method, returnClass: Class<*>): Boolean {
        if (Modifier.isStatic(method.modifiers)) return false
        if (method.parameterTypes.isNotEmpty()) return false
        if (method.returnType == Void.TYPE) return false
        return returnClass.isAssignableFrom(method.returnType) ||
            method.returnType.isAssignableFrom(returnClass)
    }

    private fun isSbnType(type: Class<*>, expandedClass: Class<*>): Boolean =
        StatusBarNotification::class.java.isAssignableFrom(type) || expandedClass.isAssignableFrom(type)

    private fun Class<*>.requiredMutableBooleanField(name: String): Field {
        val field = fieldOrNull(name) ?: throw IllegalStateException("$tag: $name not found")
        check(
            field.type == Boolean::class.javaPrimitiveType &&
                !Modifier.isStatic(field.modifiers) &&
                !Modifier.isFinal(field.modifiers)
        ) { "$tag: $name is not mutable instance boolean" }
        return field
    }

    private class FocusFilterMembers(
        val renderMethods: List<Method>,
        val pipelineEntryClass: Class<*>,
        val listEntryClass: Class<*>,
        val notificationEntryClass: Class<*>,
        val expandedNotificationClass: Class<*>,
        val asListEntry: Method,
        val getRepresentativeEntry: Method,
        val mSbn: Field,
        val mIsFocusNotification: Field,
    )

    private companion object {
        const val COORDINATOR_CLASS =
            "com.android.systemui.statusbar.notification.collection.coordinator.RowAppearanceCoordinator"
        const val FOCUS_FILTER_CLASS =
            "com.android.systemui.statusbar.notification.collection.coordinator.RowAppearanceCoordinator\$attach\$1"
        const val PIPELINE_ENTRY_CLASS =
            "com.android.systemui.statusbar.notification.collection.PipelineEntry"
        const val LIST_ENTRY_CLASS =
            "com.android.systemui.statusbar.notification.collection.ListEntry"
        const val NOTIFICATION_ENTRY_CLASS =
            "com.android.systemui.statusbar.notification.collection.NotificationEntry"
        const val EXPANDED_NOTIFICATION_CLASS =
            "com.android.systemui.statusbar.notification.ExpandedNotification"
        const val RENDER_METHOD_PREFIX = "onBeforeRenderList"
    }
}
