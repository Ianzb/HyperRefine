/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 126828eb62ae2d790998d7edfafb99d06b9943c6.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: identity-deduplicated weak tile cache; reflection and WeakReference allocation only
 * happen for new tiles or explicit spec refreshes (setTileSpec), and can be gated off entirely.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import java.lang.ref.WeakReference

/**
 * 快捷磁贴在弱引用缓存：
 * - [recordTile] 用身份比较去重，重复的 `getState`/`refreshState` 等高频 Hook 不再反射读取 Spec；
 * - `needed=false` 时在加锁/反射/分配弱引用前直接返回；
 * - 只有显式刷新（如 `setTileSpec`）或新磁贴才调用 [readSpec] 并创建 [WeakReference]。
 */
internal class CapsuleTileCapture(
    private val readSpec: (Any) -> String,
) {
    private val lock = Any()
    private val hostRefs = ArrayList<WeakReference<Any>>()
    private val discovered = LinkedHashMap<String, WeakReference<Any>>()

    fun recordHost(host: Any?): Boolean {
        if (host == null) return false
        synchronized(lock) {
            pruneDeadHostsLocked()
            for (ref in hostRefs) {
                if (ref.get() === host) return false
            }
            hostRefs.add(WeakReference(host))
            return true
        }
    }

    fun recordHost(host: Any?, enabled: Boolean): Boolean = if (enabled) recordHost(host) else false

    /**
     * 记录一个活体磁贴。
     * @return true 表示新增或刷新了缓存条目；false 表示被门控跳过、已存在且无需刷新、或规格为空。
     */
    fun recordTile(tile: Any?, needed: Boolean, refreshSpec: Boolean = false): Boolean {
        if (tile == null || !needed) return false
        synchronized(lock) {
            val iterator = discovered.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                val existing = entry.value.get()
                if (existing == null) {
                    iterator.remove()
                    continue
                }
                if (existing === tile) {
                    if (!refreshSpec) return false
                    val spec = readSpec(tile)
                    if (spec.isEmpty()) {
                        iterator.remove()
                        return false
                    }
                    if (entry.key == spec) return false
                    iterator.remove()
                    discovered[spec] = WeakReference(tile)
                    return true
                }
            }
            val spec = readSpec(tile)
            if (spec.isEmpty()) return false
            discovered[spec] = WeakReference(tile)
            return true
        }
    }

    fun hostsSnapshot(): List<Any> = synchronized(lock) {
        pruneDeadHostsLocked()
        hostRefs.mapNotNull { it.get() }
    }

    fun tilesSnapshot(): List<Pair<String, Any>> = synchronized(lock) {
        val iterator = discovered.entries.iterator()
        val out = ArrayList<Pair<String, Any>>(discovered.size)
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val tile = entry.value.get()
            if (tile == null) {
                iterator.remove()
            } else {
                out.add(entry.key to tile)
            }
        }
        out
    }

    fun hasTile(tile: Any?): Boolean = if (tile == null) false else synchronized(lock) {
        discovered.values.any { it.get() === tile }
    }

    fun clearTiles() = synchronized(lock) { discovered.clear() }

    fun clearAll() = synchronized(lock) {
        hostRefs.clear()
        discovered.clear()
    }

    private fun pruneDeadHostsLocked() {
        val iterator = hostRefs.iterator()
        while (iterator.hasNext()) {
            if (iterator.next().get() == null) iterator.remove()
        }
    }
}
