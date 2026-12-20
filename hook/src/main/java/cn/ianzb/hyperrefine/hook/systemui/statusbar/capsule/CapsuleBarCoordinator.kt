/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 126828eb62ae2d790998d7edfafb99d06b9943c6.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: session-driven coordination for all four verified hosts (including QS_FAKE).
 * Native baselines are tracked separately from capsule-added entries; the capsule never hides the native
 * battery view because it is hosted inside it.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import android.view.View
import android.view.ViewGroup
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.util.WeakHashMap

/** 胶囊与原生状态栏（IconManager / MiuiStatusIconContainer）之间的协调器。 */
object CapsuleBarCoordinator {

    private const val TAG = "CapsuleBar coordinator"

    private class BlockTracker(
        var base: List<String> = emptyList(),
        var lastReturned: List<String> = emptyList(),
        var added: Set<String> = emptySet(),
        var initialized: Boolean = false,
    )

    private class GroupTracker(
        var nativeIgnored: LinkedHashSet<String> = LinkedHashSet(),
        var capsuleAdded: LinkedHashSet<String> = LinkedHashSet(),
        var lastReturned: List<String> = emptyList(),
        var initialized: Boolean = false,
    )

    private class SuppressedRoot(
        val view: View,
        val slot: String,
        val originalVisibility: Int,
        val location: CapsuleLocation,
    )

    private val blockTrackers = WeakHashMap<Any, BlockTracker>()
    private val groupTrackers = WeakHashMap<ViewGroup, GroupTracker>()
    private val suppressedRoots = WeakHashMap<ViewGroup, LinkedHashMap<View, SuppressedRoot>>()
    private val modernRootCache = WeakHashMap<Class<*>, Boolean>()

    // ---------------- IconManager block list ----------------

    fun isCapsuleBlockSlot(manager: Any?, slot: String): Boolean {
        if (manager == null) return false
        val tracker = blockTrackers[manager] ?: return false
        return slot in tracker.added
    }

    /**
     * 合并 IconManager 的 block list：保留原生基线，仅在对应宿主会话已接管时
     * 追加胶囊槽位。重复调用幂等。
     */
    fun mergeBlockList(manager: Any?, incoming: List<String>): List<String> {
        if (manager == null) return incoming
        val tracker = blockTrackers.getOrPut(manager) { BlockTracker() }
        if (!tracker.initialized) {
            val initial = incoming.distinct()
            tracker.base = initial
            tracker.lastReturned = initial
            tracker.initialized = true
        } else if (incoming != tracker.lastReturned) {
            tracker.base = incoming.filterNot { it in tracker.added }.distinct()
        }
        val session = sessionForManager(manager)
        val wanted = if (session?.isTakeoverActive() == true) {
            mergeSlots(tracker.base, session)
        } else {
            tracker.base
        }
        tracker.added = wanted.filterNot { it in tracker.base }.toSet()
        tracker.lastReturned = wanted
        return wanted
    }

    /** `StatusBarIconControllerImpl.addIconGroup` 之后登记 IconManager 与其容器。 */
    fun onIconGroupRegistered(controller: Any?, manager: Any?) {
        if (manager == null) return
        val tracker = blockTrackers.getOrPut(manager) { BlockTracker() }
        if (!tracker.initialized) {
            val current = readManagerBlockList(manager)
            if (current != null) {
                tracker.base = current.distinct()
                tracker.lastReturned = current.distinct()
                tracker.initialized = true
            }
        }
        val group = managerGroup(manager)
        if (group != null) {
            sessionForManager(manager)?.let { session ->
                groupTrackers.getOrPut(group) { GroupTracker() }
                syncGroup(group)
                if (session.isTakeoverActive()) pushBlockList(manager)
            }
        } else {
            pushBlockList(manager)
        }
    }

    fun refreshBlockLists() {
        blockTrackers.keys.toList().forEach { manager ->
            runCatching { pushBlockList(manager) }
        }
    }

    private fun pushBlockList(manager: Any) {
        val tracker = blockTrackers[manager] ?: return
        val current = readManagerBlockList(manager) ?: return
        if (!tracker.initialized) {
            tracker.base = current.distinct()
            tracker.lastReturned = current.distinct()
            tracker.initialized = true
        }
        val session = sessionForManager(manager)
        val wanted = if (session?.isTakeoverActive() == true) {
            mergeSlots(tracker.base, session)
        } else {
            tracker.base
        }
        tracker.added = wanted.filterNot { it in tracker.base }.toSet()
        tracker.lastReturned = wanted
        if (wanted != current) {
            runCatching { Reflect.callMethod(manager, "setBlockList", wanted) }
                .onFailure { HookHelper.log("$TAG setBlockList failed", it) }
        }
    }

    private fun readManagerBlockList(manager: Any): List<String>? =
        runCatching {
            (Reflect.getObjectField(manager, "mBlockList") as? List<*>)?.mapNotNull { it as? String }
        }.getOrNull()

    private fun managerGroup(manager: Any): ViewGroup? =
        runCatching { Reflect.getObjectField(manager, "mGroup") as? ViewGroup }.getOrNull()

    private fun sessionForManager(manager: Any): CapsuleHostSession? {
        managerGroup(manager)?.let { group ->
            CapsuleHostManager.sessionForView(group)?.let { return it }
        }
        val locationName = runCatching {
            Reflect.getObjectField(manager, "mLocation")?.toString()
        }.getOrNull()
        val location = CapsuleBarSlots.locationOfManager(locationName) ?: return null
        return CapsuleHostManager.sessionsForLocation(location).firstOrNull()
    }

    // ---------------- MiuiStatusIconContainer ignoredSlots ----------------

    /** `setIgnoredSlots` before hook：把胶囊接管槽位并入列表并记住原生基线。 */
    fun filterIgnoredSlots(group: ViewGroup, incoming: List<String>): List<String> {
        val session = CapsuleHostManager.sessionForView(group) ?: return incoming
        val tracker = groupTrackers.getOrPut(group) { GroupTracker() }
        val cleanIncoming = incoming.filterNot { it in tracker.capsuleAdded }.distinct()
        if (!tracker.initialized || incoming != tracker.lastReturned) {
            tracker.nativeIgnored = LinkedHashSet(cleanIncoming)
            tracker.initialized = true
        }
        val wanted = if (session.isTakeoverActive()) mergeSlots(tracker.nativeIgnored, session)
        else tracker.nativeIgnored.toList()
        tracker.capsuleAdded = LinkedHashSet(wanted.filterNot { it in tracker.nativeIgnored })
        tracker.lastReturned = wanted
        return wanted
    }

    /** `addIgnoredSlots` 之后只记录原生新增；若胶囊正在接管则把改动同步进列表。 */
    fun onIgnoredSlotsAdded(group: ViewGroup?) {
        if (group == null) return
        val tracker = groupTrackers[group] ?: return
        val raw = rawIgnoredSlots(group)
        if (raw != tracker.lastReturned) {
            tracker.nativeIgnored = LinkedHashSet(raw.filterNot { it in tracker.capsuleAdded })
        }
        syncGroup(group)
    }

    /** 该 slot 是否由胶囊临时加入 ignoredSlots（供 StatusBarIconRuntime 还原逻辑过滤）。 */
    fun isCapsuleAddedSlot(group: ViewGroup?, slot: String): Boolean {
        if (group == null) return false
        val tracker = groupTrackers[group] ?: return false
        return slot in tracker.capsuleAdded
    }

    /** StatusBarIconRuntime 在处理某个 slot 前询问是否应整体交给胶囊。 */
    fun shouldHideSlotInGroup(group: ViewGroup?, slot: String?): Boolean {
        if (group == null || slot.isNullOrEmpty()) return false
        if (!CapsuleBarSlots.isTargetHiddenSlot(slot)) return false
        val session = CapsuleHostManager.sessionForView(group) ?: return false
        return session.isTakeoverActive()
    }

    /** `MiuiStatusIconContainer.onViewAdded` 之后记录动态槽位并同步。 */
    fun onContainerViewAdded(group: ViewGroup?, child: View?) {
        if (group == null || child == null) return
        if (CapsuleBarSlots.isCapsuleView(child)) return
        val session = CapsuleHostManager.sessionForView(group) ?: return
        val slot = readSlot(child) ?: return
        if (!CapsuleBarSlots.isTargetHiddenSlot(slot)) return
        groupTrackers.getOrPut(group) { GroupTracker() }
        if (session.isTakeoverActive()) {
            runCatching { syncGroup(group) }
        }
    }

    fun registerGroup(group: ViewGroup?) {
        if (group == null) return
        if (CapsuleHostManager.sessionForView(group) == null) return
        groupTrackers.getOrPut(group) { GroupTracker() }
        runCatching { syncGroup(group) }
    }

    /** 把胶囊接管槽位直接写入容器的 ignoredSlots（不经过 setIgnoredSlots，避免 hook 递归）。 */
    fun syncGroup(group: ViewGroup) {
        val session = CapsuleHostManager.sessionForView(group) ?: return
        val tracker = groupTrackers.getOrPut(group) { GroupTracker() }
        val raw = rawIgnoredSlots(group)
        if (!tracker.initialized || raw != tracker.lastReturned) {
            tracker.nativeIgnored = LinkedHashSet(raw.filterNot { it in tracker.capsuleAdded })
            tracker.initialized = true
        }
        val wanted = if (session.isTakeoverActive()) mergeSlots(tracker.nativeIgnored, session)
        else tracker.nativeIgnored.toList()
        tracker.capsuleAdded = LinkedHashSet(wanted.filterNot { it in tracker.nativeIgnored })
        tracker.lastReturned = wanted
        if (raw != wanted) {
            writeIgnoredSlots(group, wanted)
        }
    }

    fun syncAllGroups() {
        groupTrackers.keys.toList().forEach { group ->
            runCatching { syncGroup(group) }
        }
        CapsuleHostManager.sessionsSnapshot().forEach { session ->
            runCatching { syncGroup(session.iconContainer) }
        }
    }

    fun onSessionChanged(session: CapsuleHostSession) {
        val group = session.iconContainer
        if (session.isTakeoverActive()) {
            runCatching { syncGroup(group) }
                .onFailure { HookHelper.log("$TAG sync session ${session.location} failed", it) }
        } else {
            // 停用/回滚/宿主卸载时显式恢复：此时宿主管列表可能已移除，不再依赖 sessionForView。
            runCatching { restoreSuppressedRoots(group, "session-inactive") }
                .onFailure { HookHelper.log("$TAG restore suppressed roots ${session.location} failed", it) }
            runCatching { restoreGroupSlotsAfterDeactivate(group) }
                .onFailure { HookHelper.log("$TAG restore ignoredSlots ${session.location} failed", it) }
            runCatching { group.requestLayout() }
        }
        runCatching { refreshBlockLists() }
    }

    /**
     * `MiuiStatusIconContainer.onLayout` 之后调用（仅布局阶段，非逐帧）：
     * 胶囊接管槽位的 `ModernStatusBarMobileView` 等根 View 会被原生跳过测量/布局成 0×0，
     * 但仍保持 VISIBLE，且 onLayout 会把状态 alpha 重置为 1，导致 MobileTypeDrawable 越界绘制。
     * 这里仅对已激活会话、胶囊目标槽位且属于 `ModernStatusBarView` 层级的根 View 强制 GONE，
     * 使 `MiuiStatusBarFolmeViewState.applyToView` 的 gone 分支直接跳过并隐藏整棵子树。
     */
    fun onContainerLayout(group: ViewGroup?) {
        if (group == null) return
        val session = CapsuleHostManager.sessionForView(group)
        if (session != null) {
            runCatching { session.syncExternalIconOffset() }
                .onFailure { HookHelper.log("$TAG sync external icon offset failed", it) }
        }
        if (session == null || !session.isTakeoverActive()) {
            restoreSuppressedRoots(group, "layout-inactive")
            return
        }
        val tracked = suppressedRoots[group] ?: LinkedHashMap<View, SuppressedRoot>()
        val iterator = tracked.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key.parent !== group) {
                iterator.remove()
                entry.key.visibility = resolveRootVisibility(entry.key, entry.value.originalVisibility)
            }
        }
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i) ?: continue
            if (CapsuleBarSlots.isCapsuleView(child)) continue
            if (!isModernStatusBarRoot(child)) continue
            val slot = readSlot(child) ?: continue
            if (!CapsuleBarSlots.isTargetHiddenSlot(slot)) continue
            if (!shouldHideSlotInGroup(group, slot)) continue
            val existing = tracked[child]
            if (existing != null) {
                if (child.visibility != View.GONE) child.visibility = View.GONE
                continue
            }
            if (child.visibility == View.GONE) continue
            tracked[child] = SuppressedRoot(child, slot, child.visibility, session.location)
            child.visibility = View.GONE
            HookHelper.log(
                "$TAG suppressed modern root slot=$slot class=${child.javaClass.simpleName} @ ${session.location}"
            )
        }
        if (tracked.isEmpty()) suppressedRoots.remove(group) else suppressedRoots[group] = tracked
    }

    /** `MiuiStatusIconContainer.onViewRemoved` 之后调用：清理被抑制根，并移除其移除动画临时副本。 */
    fun onContainerViewRemoved(group: ViewGroup?, child: View?) {
        if (group == null || child == null) return
        val tracked = suppressedRoots[group] ?: return
        val removed = tracked.remove(child) ?: return
        if (tracked.isEmpty()) suppressedRoots.remove(group)
        runCatching { Reflect.callMethod(group, "removeTransientView", child) }
            .onFailure { HookHelper.log("$TAG removeTransientView failed for slot=${removed.slot}", it) }
        // 先移除原生 removeView 的临时动画副本，再恢复子 View 自身的原生可见性；
        // 若该根之后重新加入容器，激活状态下会由 onLayout 重新抑制并重新登记。
        val targetVisibility = resolveRootVisibility(child, removed.originalVisibility)
        if (child.visibility != targetVisibility) child.visibility = targetVisibility
        HookHelper.log(
            "$TAG dropped suppressed root slot=${removed.slot} class=${child.javaClass.simpleName} @ ${removed.location}"
        )
    }

    private fun restoreSuppressedRoots(group: ViewGroup?, reason: String) {
        if (group == null) return
        val tracked = suppressedRoots.remove(group) ?: return
        if (tracked.isEmpty()) return
        for ((view, info) in tracked) {
            val target = resolveRootVisibility(view, info.originalVisibility)
            view.visibility = target
            HookHelper.log(
                "$TAG restored modern root slot=${info.slot} class=${view.javaClass.simpleName} " +
                    "visibility=${if (target == View.VISIBLE) "VISIBLE" else "GONE"} " +
                    "reason=$reason @ ${info.location}"
            )
        }
        runCatching { group.requestLayout() }
    }

    private fun resolveRootVisibility(view: View, fallbackVisibility: Int): Int {
        val nativeVisible = runCatching {
            Reflect.callMethod(view, "isIconVisible") as? Boolean
        }.getOrNull() ?: (fallbackVisibility == View.VISIBLE)
        return if (nativeVisible) View.VISIBLE else View.GONE
    }

    private fun restoreGroupSlotsAfterDeactivate(group: ViewGroup) {
        val tracker = groupTrackers[group] ?: return
        val raw = rawIgnoredSlots(group)
        if (!tracker.initialized || raw != tracker.lastReturned) {
            tracker.nativeIgnored = LinkedHashSet(raw.filterNot { it in tracker.capsuleAdded })
            tracker.initialized = true
        }
        val wanted = tracker.nativeIgnored.toList()
        val removed = tracker.capsuleAdded.toList()
        tracker.capsuleAdded.clear()
        tracker.lastReturned = wanted
        if (raw != wanted) {
            writeIgnoredSlots(group, wanted)
            HookHelper.log(
                "$TAG restored native ignoredSlots removed=${removed.joinToString()} remaining=${wanted.joinToString()}"
            )
        }
    }

    private fun isModernStatusBarRoot(view: View): Boolean {
        val cls = view.javaClass
        modernRootCache[cls]?.let { return it }
        var current: Class<*>? = cls
        var modern = false
        while (current != null) {
            if (current.name == CapsuleResidualPolicy.MODERN_STATUS_BAR_VIEW) {
                modern = true
                break
            }
            current = current.superclass
        }
        modernRootCache[cls] = modern
        return modern
    }

    private fun mergeSlots(base: Collection<String>, session: CapsuleHostSession): List<String> {
        val merged = LinkedHashSet(base)
        merged += CapsuleBarSlots.FIXED_BLOCK_SLOTS
        merged += discoverTargetSlots(session.iconContainer)
        return merged.toList()
    }

    private fun rawIgnoredSlots(group: ViewGroup): List<String> =
        runCatching {
            @Suppress("UNCHECKED_CAST")
            (Reflect.getObjectField(group, "ignoredSlots") as? List<String>).orEmpty()
        }.getOrDefault(emptyList())

    private fun writeIgnoredSlots(group: ViewGroup, wanted: List<String>) {
        val list = runCatching {
            @Suppress("UNCHECKED_CAST")
            Reflect.getObjectField(group, "ignoredSlots") as? MutableList<String>
        }.getOrNull() ?: return
        runCatching {
            list.clear()
            list.addAll(wanted)
            group.requestLayout()
        }.onFailure { HookHelper.log("$TAG write ignoredSlots failed", it) }
    }

    private fun readSlot(view: View): String? =
        runCatching { Reflect.callMethod(view, "getSlot") as? String }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() }

    private fun discoverTargetSlots(group: ViewGroup): List<String> {
        var result: MutableList<String>? = null
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i) ?: continue
            if (CapsuleBarSlots.isCapsuleView(child)) continue
            val slot = readSlot(child) ?: continue
            if (!CapsuleBarSlots.isTargetHiddenSlot(slot)) continue
            if (result == null) result = ArrayList(4)
            if (slot !in result) result += slot
        }
        return result ?: emptyList()
    }

    // ---------------- battery ----------------

    /**
     * 胶囊会话的电池锚点只由真实会话决定；胶囊本身就是电池子 View，
     * 不再隐藏原生电池，因此这里只告知 StatusBarIconRuntime 不要重复处理该电池。
     */
    fun isBatteryControlled(view: View?): Boolean {
        if (view == null) return false
        val session = CapsuleHostManager.sessionForView(view) ?: return false
        return session.isTakeoverActive() && session.battery === view
    }

    /** 恢复原生状态栏 runtime 全面还原后，重新叠加胶囊接管项。 */
    fun onRuntimeRestored() {
        suppressedRoots.keys.toList().forEach { group ->
            val session = CapsuleHostManager.sessionForView(group)
            if (session == null || !session.isTakeoverActive()) {
                runCatching { restoreSuppressedRoots(group, "runtime-restored") }
            }
        }
        runCatching { syncAll() }
    }

    fun syncAll() {
        runCatching { refreshBlockLists() }
        runCatching { syncAllGroups() }
    }

    fun clearRecords() {
        suppressedRoots.keys.toList().forEach { group ->
            runCatching { restoreSuppressedRoots(group, "clear-records") }
        }
        suppressedRoots.clear()
        groupTrackers.keys.toList().forEach { group -> runCatching { restoreGroupNative(group) } }
        blockTrackers.clear()
        groupTrackers.clear()
    }

    private fun restoreGroupNative(group: ViewGroup) {
        val tracker = groupTrackers[group] ?: return
        val list = runCatching {
            @Suppress("UNCHECKED_CAST")
            Reflect.getObjectField(group, "ignoredSlots") as? MutableList<String>
        }.getOrNull() ?: return
        val changed = list.removeAll(tracker.capsuleAdded)
        if (changed) runCatching { group.requestLayout() }
    }
}
