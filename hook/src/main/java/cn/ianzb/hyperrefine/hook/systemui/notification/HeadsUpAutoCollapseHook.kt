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

import android.os.Handler
import android.os.Looper
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.IdentityHashMap

internal object HeadsUpAutoCollapsePolicy {
    const val MIN_DELAY_SECONDS = 1
    const val MAX_DELAY_SECONDS = 60
    const val DEFAULT_DELAY_SECONDS = 5

    fun clampDelaySeconds(seconds: Int): Int =
        seconds.coerceIn(MIN_DELAY_SECONDS, MAX_DELAY_SECONDS)

    fun shouldAutoDismiss(
        enabled: Boolean,
        expanded: Boolean,
        rowPinned: Boolean,
        remoteInputActive: Boolean,
        onKeyguard: Boolean,
    ): Boolean =
        enabled && expanded && rowPinned && !remoteInputActive && !onKeyguard
}

/** 自动收起展开的通知横幅：延迟触发官方 HeadsUpEntry.mRemoveRunnable，仅从悬浮层移除、保留列表通知。 */
class HeadsUpAutoCollapseHook : BaseHook() {
    override val key: String = NotificationExtraKeys.HEADS_UP_AUTO_COLLAPSE

    private class HeadsUpSnapshot(
        val expanded: Boolean,
        val remoteInputActive: Boolean,
        val rowPinned: Boolean,
    )

    override fun init() {
        val loader = target.classLoader
        val headsUpEntryClass = findClassOrNull(
            "com.android.systemui.statusbar.notification.headsup.HeadsUpManagerImpl\$HeadsUpEntry",
            loader,
        ) ?: throw IllegalStateException("HeadsUpManagerImpl.HeadsUpEntry not found")
        val headsUpManagerImplClass = findClassOrNull(
            "com.android.systemui.statusbar.notification.headsup.HeadsUpManagerImpl",
            loader,
        ) ?: throw IllegalStateException("HeadsUpManagerImpl not found")
        val presenterClass = findClassOrNull(
            "com.android.systemui.statusbar.phone.StatusBarNotificationPresenter",
            loader,
        ) ?: throw IllegalStateException("StatusBarNotificationPresenter not found")
        val expandableRowClass = findClassOrNull(
            "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow",
            loader,
        ) ?: throw IllegalStateException("ExpandableNotificationRow not found")
        val entryAdapterClass = findClassOrNull(
            "com.android.systemui.statusbar.notification.collection.EntryAdapter",
            loader,
        ) ?: throw IllegalStateException("EntryAdapter not found")
        val keyguardImplClass = findClassOrNull(
            "com.android.systemui.statusbar.policy.KeyguardStateControllerImpl",
            loader,
        ) ?: throw IllegalStateException("KeyguardStateControllerImpl not found")

        val updateEntryMethod = headsUpEntryClass.methodOrNull(
            "updateEntry",
            String::class.java,
            Boolean::class.javaPrimitiveType!!,
        ) ?: throw IllegalStateException("HeadsUpEntry.updateEntry not found")
        require(updateEntryMethod.returnType == Void.TYPE) { "updateEntry return type mismatch" }

        val onExpandClickedMethod = presenterClass.methodOrNull(
            "onExpandClicked",
            expandableRowClass,
            entryAdapterClass,
            Boolean::class.javaPrimitiveType!!,
        ) ?: throw IllegalStateException("onExpandClicked not found")
        require(onExpandClickedMethod.returnType == Void.TYPE) { "onExpandClicked return type mismatch" }

        val expandedField = headsUpEntryClass.requiredBooleanField("mExpanded")
        val remoteInputField = headsUpEntryClass.requiredBooleanField("mRemoteInputActive")
        val mEntryField = headsUpEntryClass.fieldOrNull("mEntry")
            ?: throw IllegalStateException("HeadsUpEntry.mEntry not found")
        require(!Modifier.isStatic(mEntryField.modifiers)) { "mEntry must be instance field" }

        val removeRunnableField = headsUpEntryClass.fieldOrNull("mRemoveRunnable")
            ?: throw IllegalStateException("HeadsUpEntry.mRemoveRunnable not found")
        require(Runnable::class.java.isAssignableFrom(removeRunnableField.type)) {
            "mRemoveRunnable is not Runnable"
        }

        val isRowPinnedMethod = mEntryField.type.methodOrNull("isRowPinned")
            ?: throw IllegalStateException("NotificationEntry.isRowPinned not found")
        require(isRowPinnedMethod.returnType == Boolean::class.javaPrimitiveType) {
            "isRowPinned return type mismatch"
        }

        val getKeyMethod = entryAdapterClass.methodOrNull("getKey")
            ?: throw IllegalStateException("EntryAdapter.getKey not found")
        require(getKeyMethod.returnType == String::class.java) { "getKey return type mismatch" }

        val headsUpManagerField = presenterClass.fieldOrNull("mHeadsUpManager")
            ?: throw IllegalStateException("presenter.mHeadsUpManager not found")
        val getHeadsUpEntryMethod = headsUpManagerImplClass.methodOrNull("getHeadsUpEntry", String::class.java)
            ?: throw IllegalStateException("getHeadsUpEntry not found")
        require(headsUpEntryClass.isAssignableFrom(getHeadsUpEntryMethod.returnType)) {
            "getHeadsUpEntry return type mismatch"
        }

        val keyguardField = presenterClass.fieldOrNull("mKeyguardStateController")
            ?: throw IllegalStateException("presenter.mKeyguardStateController not found")
        val mShowingField = keyguardImplClass.requiredBooleanField("mShowing")

        val mainHandler = Handler(Looper.getMainLooper())
        val pendingLock = Any()
        // HeadsUpEntry 覆写 equals，使用 IdentityHashMap 按实例记录待执行任务避免相互覆盖。
        val pendingTasks = IdentityHashMap<Any, Runnable>()
        val presenterRefHolder = arrayOfNulls<WeakReference<Any>>(1)

        fun readOnKeyguard(presenter: Any?): Boolean {
            if (presenter == null || !presenterClass.isInstance(presenter)) return true
            return runCatching {
                val ksc = keyguardField.get(presenter) ?: return true
                if (!keyguardImplClass.isInstance(ksc)) return true
                mShowingField.getBoolean(ksc)
            }.getOrDefault(true)
        }

        fun readSnapshot(entryObj: Any): HeadsUpSnapshot? = runCatching {
            val notificationEntry = mEntryField.get(entryObj) ?: return null
            HeadsUpSnapshot(
                expanded = expandedField.getBoolean(entryObj),
                remoteInputActive = remoteInputField.getBoolean(entryObj),
                rowPinned = isRowPinnedMethod.invoke(notificationEntry) as? Boolean ?: false,
            )
        }.getOrNull()

        val cancelAllPending: () -> Unit = {
            val tasks: List<Runnable>
            synchronized(pendingLock) {
                tasks = pendingTasks.values.toList()
                pendingTasks.clear()
            }
            for (task in tasks) mainHandler.removeCallbacks(task)
        }

        fun scheduleOrCancel(entryObj: Any, onKeyguardOverride: Boolean?) {
            // 每次先移除旧任务：防止重复回调堆积，也在开关关闭时立即取消已调度回调。
            val old = synchronized(pendingLock) { pendingTasks.remove(entryObj) }
            if (old != null) mainHandler.removeCallbacks(old)

            val enabled = HookPrefs.getBoolean(NotificationExtraKeys.HEADS_UP_AUTO_COLLAPSE, false)
            if (!enabled) return

            val presenter = presenterRefHolder[0]?.get()
            val onKeyguard = onKeyguardOverride ?: readOnKeyguard(presenter)
            val snapshot = readSnapshot(entryObj) ?: return
            if (!HeadsUpAutoCollapsePolicy.shouldAutoDismiss(
                    enabled,
                    snapshot.expanded,
                    snapshot.rowPinned,
                    snapshot.remoteInputActive,
                    onKeyguard,
                )
            ) {
                return
            }

            val delaySeconds = HeadsUpAutoCollapsePolicy.clampDelaySeconds(
                HookPrefs.getIntFlexible(
                    NotificationExtraKeys.HEADS_UP_COLLAPSE_DELAY,
                    HeadsUpAutoCollapsePolicy.DEFAULT_DELAY_SECONDS,
                ),
            )
            val entryRef = WeakReference(entryObj)
            val task = object : Runnable {
                override fun run() {
                    val targetEntry = entryRef.get()
                    if (targetEntry != null) {
                        synchronized(pendingLock) { pendingTasks.remove(targetEntry) }
                    }
                    runHeadsUpQuietly {
                        if (targetEntry == null) return@runHeadsUpQuietly
                        val stillEnabled = HookPrefs.getBoolean(NotificationExtraKeys.HEADS_UP_AUTO_COLLAPSE, false)
                        val currentSnapshot = readSnapshot(targetEntry) ?: return@runHeadsUpQuietly
                        if (HeadsUpAutoCollapsePolicy.shouldAutoDismiss(
                                stillEnabled,
                                currentSnapshot.expanded,
                                currentSnapshot.rowPinned,
                                currentSnapshot.remoteInputActive,
                                readOnKeyguard(presenterRefHolder[0]?.get()),
                            )
                        ) {
                            val removeRunnable = removeRunnableField.get(targetEntry) as? Runnable
                            removeRunnable?.run()
                        }
                    }
                }
            }
            synchronized(pendingLock) { pendingTasks[entryObj] = task }
            if (!mainHandler.postDelayed(task, delaySeconds * 1000L)) {
                synchronized(pendingLock) { pendingTasks.remove(entryObj) }
            }
        }

        HookPrefs.registerListener {
            if (!HookPrefs.getBoolean(NotificationExtraKeys.HEADS_UP_AUTO_COLLAPSE, false)) cancelAllPending()
        }

        safeAfter(updateEntryMethod, label = "headsUpUpdateEntry") { param ->
            val entryObj = param.thisObject
            if (entryObj != null && headsUpEntryClass.isInstance(entryObj)) {
                scheduleOrCancel(entryObj, null)
            }
        }

        safeAfter(onExpandClickedMethod, label = "headsUpOnExpand") { param ->
            val presenter = param.thisObject ?: return@safeAfter
            if (!presenterClass.isInstance(presenter)) return@safeAfter
            presenterRefHolder[0] = WeakReference(presenter)

            val adapter = param.args.getOrNull(1) ?: return@safeAfter
            val key = runCatching { getKeyMethod.invoke(adapter) as? String }.getOrNull() ?: return@safeAfter
            val managerObj = headsUpManagerField.get(presenter) ?: return@safeAfter
            if (!headsUpManagerImplClass.isInstance(managerObj)) return@safeAfter
            val headsUpEntry = runCatching { getHeadsUpEntryMethod.invoke(managerObj, key) }.getOrNull()
                ?: return@safeAfter
            scheduleOrCancel(headsUpEntry, onKeyguardOverride = readOnKeyguard(presenter))
        }
    }

    private fun Class<*>.requiredBooleanField(name: String): Field {
        val f = fieldOrNull(name) ?: throw IllegalStateException("Missing boolean field $name")
        require(f.type == Boolean::class.javaPrimitiveType && !Modifier.isStatic(f.modifiers)) {
            "Field $name is not instance boolean"
        }
        return f
    }
}

private inline fun runHeadsUpQuietly(block: () -> Unit) {
    try {
        block()
    } catch (_: Throwable) {
        // 收起任务异常静默处理，不影响横幅与列表。
    }
}
