/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemui.notification

import android.service.notification.StatusBarNotification
import android.view.View
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.parsePackageSet
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

internal object DefaultExpandPolicy {
    fun shouldExpand(
        enabled: Boolean,
        packageName: String?,
        onKeyguard: Boolean,
        isSummaryWithChildren: Boolean,
        targetPackages: Set<String>,
    ): Boolean =
        enabled &&
            !onKeyguard &&
            !isSummaryWithChildren &&
            !packageName.isNullOrEmpty() &&
            packageName in targetPackages

    fun shouldChangeSystemExpandedParam(
        requestedExpanded: Boolean,
        enabled: Boolean,
        packageName: String?,
        onKeyguard: Boolean,
        isSummaryWithChildren: Boolean,
        targetPackages: Set<String>,
    ): Boolean =
        !requestedExpanded && shouldExpand(
            enabled,
            packageName,
            onKeyguard,
            isSummaryWithChildren,
            targetPackages,
        )

    fun shouldExpandAfterKeyguardChange(
        newOnKeyguard: Boolean,
        userChangedExpansion: Boolean,
        alreadySystemExpanded: Boolean,
        enabled: Boolean,
        packageName: String?,
        isSummaryWithChildren: Boolean,
        targetPackages: Set<String>,
    ): Boolean =
        !newOnKeyguard &&
            !userChangedExpansion &&
            !alreadySystemExpanded &&
            shouldExpand(enabled, packageName, false, isSummaryWithChildren, targetPackages)

    fun shouldPerformHeadsUpExpand(
        enabled: Boolean,
        packageName: String?,
        onKeyguard: Boolean,
        isSummaryWithChildren: Boolean,
        isPinned: Boolean,
        expandedWhenPinned: Boolean,
        isExpandable: Boolean,
        targetPackages: Set<String>,
    ): Boolean =
        shouldExpand(enabled, packageName, onKeyguard, isSummaryWithChildren, targetPackages) &&
            isPinned &&
            !expandedWhenPinned &&
            isExpandable
}

/** 指定应用通知默认展开：修改官方展开参数或调用官方展开点击回调，不自建 View。 */
class DefaultExpandNotificationHook : BaseHook() {
    override val key: String = NotificationExtraKeys.DEFAULT_EXPAND

    private class RowSnapshot(
        val pkg: String?,
        val onKeyguard: Boolean,
        val summary: Boolean,
        val userChanged: Boolean,
        val systemExpanded: Boolean,
    )

    private class HeadsUpMembers(
        val setHeadsUpMethod: Method,
        val setPinnedStatusMethod: Method,
        val isPinnedMethod: Method,
        val isExpandableMethod: Method,
        val getExpandClickListenerMethod: Method,
        val pinnedIsPinnedMethod: Method,
        val expandedWhenPinnedField: Field,
    )

    override fun init() {
        val loader = target.classLoader
        val rowClass = findClassOrNull(
            "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow",
            loader,
        ) ?: throw IllegalStateException("ExpandableNotificationRow not found")
        require(View::class.java.isAssignableFrom(rowClass)) { "ExpandableNotificationRow is not a View" }

        val setSystemExpandedMethod = rowClass.methodOrNull("setSystemExpanded", Boolean::class.javaPrimitiveType!!)
            ?: throw IllegalStateException("setSystemExpanded not found")
        val setOnKeyguardMethod = rowClass.methodOrNull("setOnKeyguard", Boolean::class.javaPrimitiveType!!)
            ?: throw IllegalStateException("setOnKeyguard not found")
        require(setSystemExpandedMethod.returnType == Void.TYPE && setOnKeyguardMethod.returnType == Void.TYPE) {
            "Expand row setter return type mismatch"
        }

        val getEntryMethod = rowClass.methodOrNull("getEntry")
            ?: throw IllegalStateException("ExpandableNotificationRow.getEntry not found")
        require(getEntryMethod.returnType != Void.TYPE) { "getEntry return type invalid" }

        val entryClass = findClassOrNull(
            "com.android.systemui.statusbar.notification.collection.NotificationEntry",
            loader,
        ) ?: throw IllegalStateException("NotificationEntry not found")
        require(getEntryMethod.returnType.isAssignableFrom(entryClass) || entryClass.isAssignableFrom(getEntryMethod.returnType)) {
            "getEntry return type mismatch"
        }

        val mSbnField = entryClass.fieldOrNull("mSbn")
            ?: throw IllegalStateException("NotificationEntry.mSbn not found")
        require(StatusBarNotification::class.java.isAssignableFrom(mSbnField.type)) { "mSbn type mismatch" }

        val onKeyguardField = rowClass.requiredBooleanField("mOnKeyguard")
        val summaryField = rowClass.requiredBooleanField("mIsSummaryWithChildren")
        val systemExpandedField = rowClass.requiredBooleanField("mIsSystemExpanded")
        val userChangedField = rowClass.requiredBooleanField("mHasUserChangedExpansion")

        // 可选 HUN 分支：全部成员校验通过才挂载，不影响列表展开主分支独立性。
        val hunMembers = runCatching { resolveHunMembers(rowClass) }.getOrNull()

        val pkgCacheRef = PackageSetCache()
        HookPrefs.registerForKeys(setOf(NotificationExtraKeys.DEFAULT_EXPAND_PACKAGES)) {
            pkgCacheRef.invalidate()
        }

        fun snapshot(row: View): RowSnapshot? = runCatching {
            RowSnapshot(
                pkg = resolvePackageName(row, getEntryMethod, mSbnField),
                onKeyguard = onKeyguardField.getBoolean(row),
                summary = summaryField.getBoolean(row),
                userChanged = userChangedField.getBoolean(row),
                systemExpanded = systemExpandedField.getBoolean(row),
            )
        }.getOrNull()

        safeBefore(setSystemExpandedMethod, label = "defaultExpandParam") { param ->
            val requested = param.args.getOrNull(0) as? Boolean ?: return@safeBefore
            if (requested) return@safeBefore
            val row = param.thisObject as? View ?: return@safeBefore
            if (!rowClass.isInstance(row)) return@safeBefore
            val info = snapshot(row) ?: return@safeBefore
            if (DefaultExpandPolicy.shouldChangeSystemExpandedParam(
                    requestedExpanded = requested,
                    enabled = HookPrefs.getBoolean(NotificationExtraKeys.DEFAULT_EXPAND, false),
                    packageName = info.pkg,
                    onKeyguard = info.onKeyguard,
                    isSummaryWithChildren = info.summary,
                    targetPackages = pkgCacheRef.current(),
                )
            ) {
                param.setArg(0, true)
            }
        }

        safeAfter(setOnKeyguardMethod, label = "defaultExpandUnlock") { param ->
            val onKeyguard = param.args.getOrNull(0) as? Boolean ?: return@safeAfter
            if (onKeyguard) return@safeAfter
            val row = param.thisObject as? View ?: return@safeAfter
            if (!rowClass.isInstance(row)) return@safeAfter
            val info = snapshot(row) ?: return@safeAfter
            if (DefaultExpandPolicy.shouldExpandAfterKeyguardChange(
                    newOnKeyguard = onKeyguard,
                    userChangedExpansion = info.userChanged,
                    alreadySystemExpanded = info.systemExpanded,
                    enabled = HookPrefs.getBoolean(NotificationExtraKeys.DEFAULT_EXPAND, false),
                    packageName = info.pkg,
                    isSummaryWithChildren = info.summary,
                    targetPackages = pkgCacheRef.current(),
                )
            ) {
                try {
                    setSystemExpandedMethod.invoke(row, true)
                } catch (_: Throwable) {
                    // 补展开失败不影响 setOnKeyguard 原结果。
                }
            }
        }

        if (hunMembers != null) {
            val hun = hunMembers
            val pendingTasks: MutableMap<View, Runnable> =
                Collections.synchronizedMap(WeakHashMap<View, Runnable>())

            val cancelPending: (View) -> Unit = { rowView ->
                pendingTasks.remove(rowView)?.let { rowView.removeCallbacks(it) }
            }

            val canExpandRow: (View) -> Boolean = { rowView ->
                val info = snapshot(rowView)
                info != null && DefaultExpandPolicy.shouldExpand(
                    HookPrefs.getBoolean(NotificationExtraKeys.DEFAULT_EXPAND, false),
                    info.pkg,
                    info.onKeyguard,
                    info.summary,
                    pkgCacheRef.current(),
                )
            }

            val scheduleHeadsUpExpand: (View) -> Unit = { rowView ->
                cancelPending(rowView)
                if (canExpandRow(rowView)) {
                    val rowRef = WeakReference(rowView)
                    val task = object : Runnable {
                        override fun run() {
                            val targetRow = rowRef.get()
                            if (targetRow != null) {
                                pendingTasks.remove(targetRow)
                            }
                            runQuietly {
                                if (targetRow == null || !targetRow.isAttachedToWindow) return@runQuietly
                                val pinned = hun.isPinnedMethod.invoke(targetRow) as? Boolean ?: return@runQuietly
                                val expandable = hun.isExpandableMethod.invoke(targetRow) as? Boolean ?: return@runQuietly
                                val info = snapshot(targetRow) ?: return@runQuietly
                                val expandedWhenPinned = hun.expandedWhenPinnedField.getBoolean(targetRow)
                                if (DefaultExpandPolicy.shouldPerformHeadsUpExpand(
                                        enabled = HookPrefs.getBoolean(NotificationExtraKeys.DEFAULT_EXPAND, false),
                                        packageName = info.pkg,
                                        onKeyguard = info.onKeyguard,
                                        isSummaryWithChildren = info.summary,
                                        isPinned = pinned,
                                        expandedWhenPinned = expandedWhenPinned,
                                        isExpandable = expandable,
                                        targetPackages = pkgCacheRef.current(),
                                    )
                                ) {
                                    val listener = hun.getExpandClickListenerMethod.invoke(targetRow) as? View.OnClickListener
                                    listener?.onClick(targetRow)
                                }
                            }
                        }
                    }
                    pendingTasks[rowView] = task
                    rowView.postDelayed(task, HEADS_UP_EXPAND_DELAY_MS)
                }
            }

            safeAfter(hun.setHeadsUpMethod, label = "defaultExpandHun") { param ->
                val show = param.args.getOrNull(0) as? Boolean ?: return@safeAfter
                val rowView = param.thisObject as? View ?: return@safeAfter
                if (show) scheduleHeadsUpExpand(rowView) else cancelPending(rowView)
            }

            safeAfter(hun.setPinnedStatusMethod, label = "defaultExpandPinned") { param ->
                val rowView = param.thisObject as? View ?: return@safeAfter
                val pinnedObj = param.args.getOrNull(0)
                val pinned = pinnedObj != null &&
                    runCatching { hun.pinnedIsPinnedMethod.invoke(pinnedObj) as? Boolean }.getOrNull() == true
                if (pinned) scheduleHeadsUpExpand(rowView) else cancelPending(rowView)
            }
        }
    }

    private fun resolveHunMembers(rowClass: Class<*>): HeadsUpMembers? {
        val setHeadsUp = rowClass.methodOrNull("setHeadsUp", Boolean::class.javaPrimitiveType!!) ?: return null
        val setPinnedStatus = rowClass.methodsNamed("setPinnedStatus")
            .firstOrNull { it.parameterTypes.size == 1 && it.returnType == Void.TYPE } ?: return null
        val pinnedParamClass = setPinnedStatus.parameterTypes.firstOrNull() ?: return null
        val pinnedIsPinned = pinnedParamClass.methodOrNull("isPinned") ?: return null
        val isPinned = rowClass.methodOrNull("isPinned") ?: return null
        val isExpandable = rowClass.methodOrNull("isExpandable") ?: return null
        val getExpandClick = rowClass.methodOrNull("getExpandClickListener") ?: return null
        val expandedWhenPinned = rowClass.fieldOrNull("mExpandedWhenPinned") ?: return null

        if (setHeadsUp.returnType != Void.TYPE ||
            setPinnedStatus.returnType != Void.TYPE ||
            pinnedIsPinned.returnType != Boolean::class.javaPrimitiveType ||
            isPinned.returnType != Boolean::class.javaPrimitiveType ||
            isExpandable.returnType != Boolean::class.javaPrimitiveType ||
            getExpandClick.returnType != View.OnClickListener::class.java ||
            expandedWhenPinned.type != Boolean::class.javaPrimitiveType ||
            Modifier.isStatic(expandedWhenPinned.modifiers)
        ) {
            return null
        }

        return HeadsUpMembers(
            setHeadsUpMethod = setHeadsUp,
            setPinnedStatusMethod = setPinnedStatus,
            isPinnedMethod = isPinned,
            isExpandableMethod = isExpandable,
            getExpandClickListenerMethod = getExpandClick,
            pinnedIsPinnedMethod = pinnedIsPinned,
            expandedWhenPinnedField = expandedWhenPinned,
        )
    }

    private fun resolvePackageName(row: View, getEntryMethod: Method, mSbnField: Field): String? {
        val entry = getEntryMethod.invoke(row) ?: return null
        val sbnObj = mSbnField.get(entry) ?: return null
        val sbn = sbnObj as? StatusBarNotification ?: return null
        return runCatching { sbn.packageName }.getOrNull()
    }

    private fun Class<*>.requiredBooleanField(name: String): Field {
        val f = fieldOrNull(name) ?: throw IllegalStateException("Missing boolean field $name")
        require(f.type == Boolean::class.javaPrimitiveType && !Modifier.isStatic(f.modifiers)) {
            "Field $name is not instance boolean"
        }
        return f
    }

    private class PackageSetCache {
        @Volatile
        private var entry: Pair<String, Set<String>>? = null

        fun invalidate() {
            entry = null
        }

        fun current(): Set<String> {
            val raw = HookPrefs.getString(NotificationExtraKeys.DEFAULT_EXPAND_PACKAGES, "") ?: ""
            val cached = entry
            if (cached != null && cached.first == raw) return cached.second
            val parsed = raw to parsePackageSet(raw)
            entry = parsed
            return parsed.second
        }
    }

    companion object {
        private const val HEADS_UP_EXPAND_DELAY_MS = 60L
    }
}

private inline fun runQuietly(block: () -> Unit) {
    try {
        block()
    } catch (_: Throwable) {
        // 定时任务内部异常静默吞掉，绝不影响通知栏。
    }
}
