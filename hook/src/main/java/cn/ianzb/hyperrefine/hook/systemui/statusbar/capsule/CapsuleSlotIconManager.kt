/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 7b8a0b8f779f585f10773902127f5c60f2e1ed93.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: container-scoped native slot icon folding with full state restore on
 * deactivation / config release (no global View.setVisibility hook).
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewParent
import android.widget.ImageView
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * 把已纳入胶囊显示项的原生状态栏图标折叠隐藏，释放后完整恢复。
 *
 * 只处理已验证宿主会话的 `MiuiStatusIconContainer`（及插件顶栏容器）内的图标：
 * 通过 `getSlot()` / `mSlot` 读取槽位名，通知图标（槽位含包名或存在 `mNotification`）绝不触碰。
 */
object CapsuleSlotIconManager {

    private const val TAG = "CapsuleBar slots"

    private class SavedState(
        val view: View,
        val visibility: Int,
        val padL: Int,
        val padT: Int,
        val padR: Int,
        val padB: Int,
        val width: Int,
        val height: Int,
        val hasMarginLp: Boolean,
        val leftMargin: Int,
        val topMargin: Int,
        val rightMargin: Int,
        val bottomMargin: Int,
        val marginStart: Int,
        val marginEnd: Int,
        val drawable: Drawable?,
        val owned: Boolean,
    )

    private val tracked = WeakHashMap<View, SavedState>()
    private val slotGetters = ConcurrentHashMap<Class<*>, Any>()
    private val slotFields = ConcurrentHashMap<Class<*>, Any>()
    private val notifGetters = ConcurrentHashMap<Class<*>, Any>()
    private val notifFields = ConcurrentHashMap<Class<*>, Any>()
    private val reflectMiss = Any()

    /** 同步单个图标容器：覆盖项折叠隐藏，已释放项恢复原状。 */
    fun syncContainer(container: ViewGroup?, cfg: CapsuleConfig) {
        if (container == null) return
        if (!cfg.enabled) {
            restoreContainer(container)
            return
        }
        val views = ArrayList<View>()
        collectCandidates(container, views)
        for (view in views) {
            val slot = readSlot(view) ?: continue
            val shouldHide = CapsuleSlotPolicy.shouldHideSlot(slot, cfg) && !isNotificationIcon(view)
            if (shouldHide) {
                hideView(view)
            } else {
                restoreView(view)
            }
        }
    }

    /** 同步全部活动宿主会话的图标容器。 */
    fun syncAll(cfg: CapsuleConfig) {
        if (!cfg.enabled) {
            restoreAll()
            return
        }
        for (session in CapsuleHostManager.sessionsSnapshot()) {
            syncContainer(session.iconContainer, cfg)
        }
        // 插件顶栏会话由 HostManager 单独管理，避免宿主会话接口耦合
        for (container in CapsuleHostManager.pluginHeaderContainersSnapshot()) {
            syncContainer(container, cfg)
        }
    }

    fun restoreContainer(container: ViewGroup?) {
        if (container == null) return
        val selected = ArrayList<SavedState>()
        for (entry in tracked.entries) {
            var cur: ViewParent? = entry.key?.parent
            var inside = entry.key === container
            var depth = 0
            while (!inside && cur is View && depth < 64) {
                if (cur === container) inside = true
                cur = cur.parent
                depth++
            }
            if (inside) selected.add(entry.value)
        }
        for (saved in selected) {
            tracked.remove(saved.view)
            restoreState(saved)
        }
    }

    fun restoreAll() {
        val snapshot = ArrayList(tracked.values)
        tracked.clear()
        for (saved in snapshot) {
            runCatching { restoreState(saved) }
                .onFailure { HookHelper.log("$TAG restore all failed", it) }
        }
    }

    /** 供插件顶栏/辅助容器直接折叠一个确认应由胶囊接管的视图。 */
    fun hideView(view: View) {
        if (view is ViewGroup && CapsuleBarSlots.isCapsuleView(view)) return
        val existing = tracked[view]
        val saved = existing ?: capture(view).also { tracked[view] = it }
        applyHidden(saved)
    }

    fun restoreView(view: View) {
        val saved = tracked.remove(view) ?: return
        runCatching { restoreState(saved) }
            .onFailure { HookHelper.log("$TAG restore view failed", it) }
    }

    fun isTracked(view: View): Boolean = tracked.containsKey(view)

    /** 递归查找容器内的胶囊视图。 */
    fun findExistingCapsule(root: View?): View? {
        if (root == null) return null
        if (CapsuleBarSlots.isCapsuleView(root)) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findExistingCapsule(root.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun capture(view: View): SavedState {
        val lp = view.layoutParams
        val mlp = lp as? ViewGroup.MarginLayoutParams
        val drawable = (view as? ImageView)?.let { runCatching { it.drawable }.getOrNull() }
        return SavedState(
            view = view,
            visibility = view.visibility,
            padL = view.paddingLeft,
            padT = view.paddingTop,
            padR = view.paddingRight,
            padB = view.paddingBottom,
            width = lp?.width ?: ViewGroup.LayoutParams.WRAP_CONTENT,
            height = lp?.height ?: ViewGroup.LayoutParams.WRAP_CONTENT,
            hasMarginLp = mlp != null,
            leftMargin = mlp?.leftMargin ?: 0,
            topMargin = mlp?.topMargin ?: 0,
            rightMargin = mlp?.rightMargin ?: 0,
            bottomMargin = mlp?.bottomMargin ?: 0,
            marginStart = mlp?.marginStart ?: 0,
            marginEnd = mlp?.marginEnd ?: 0,
            drawable = drawable,
            owned = false,
        )
    }

    private fun applyHidden(saved: SavedState) {
        val view = saved.view
        runCatching { view.visibility = View.GONE }
        runCatching {
            if (view.paddingLeft != 0 || view.paddingTop != 0 || view.paddingRight != 0 || view.paddingBottom != 0) {
                view.setPadding(0, 0, 0, 0)
            }
        }
        runCatching {
            val lp = view.layoutParams
            if (lp != null && !lp.javaClass.name.contains("ConstraintLayout")) {
                var changed = false
                if (lp.width != 0 || lp.height != 0) {
                    lp.width = 0
                    lp.height = 0
                    changed = true
                }
                if (lp is ViewGroup.MarginLayoutParams) {
                    if (lp.leftMargin != 0 || lp.rightMargin != 0 ||
                        lp.marginStart != 0 || lp.marginEnd != 0
                    ) {
                        lp.leftMargin = 0
                        lp.rightMargin = 0
                        lp.marginStart = 0
                        lp.marginEnd = 0
                        changed = true
                    }
                }
                if (changed) view.layoutParams = lp
            }
        }
        (view as? ImageView)?.let { image ->
            runCatching {
                if (image.drawable != null) image.setImageDrawable(null)
            }
        }
    }

    private fun restoreState(saved: SavedState) {
        val view = saved.view
        runCatching { view.setPadding(saved.padL, saved.padT, saved.padR, saved.padB) }
        runCatching {
            val lp = view.layoutParams
            if (lp != null && !lp.javaClass.name.contains("ConstraintLayout")) {
                lp.width = saved.width
                lp.height = saved.height
                if (saved.hasMarginLp && lp is ViewGroup.MarginLayoutParams) {
                    lp.leftMargin = saved.leftMargin
                    lp.topMargin = saved.topMargin
                    lp.rightMargin = saved.rightMargin
                    lp.bottomMargin = saved.bottomMargin
                    lp.marginStart = saved.marginStart
                    lp.marginEnd = saved.marginEnd
                }
                view.layoutParams = lp
            }
        }
        (view as? ImageView)?.let { image ->
            if (saved.drawable != null && image.drawable == null) {
                runCatching { image.setImageDrawable(saved.drawable) }
            }
        }
        runCatching {
            view.visibility = saved.visibility
            view.requestLayout()
            view.parent?.requestLayout()
        }
    }

    private fun collectCandidates(group: ViewGroup, out: MutableList<View>) {
        val count = group.childCount
        for (i in 0 until count) {
            val child = group.getChildAt(i) ?: continue
            if (CapsuleBarSlots.isCapsuleView(child)) continue
            if (child is ViewGroup) {
                collectCandidates(child, out)
            } else {
                out.add(child)
            }
        }
    }

    private fun readSlot(view: View): String? {
        val cls = view.javaClass
        getter(cls)?.let { getter ->
            val res = runCatching { (getter as Method).invoke(view) }.getOrNull()
            if (res is String) return res
        }
        field(cls)?.let { field ->
            val res = runCatching { (field as Field).get(view) }.getOrNull()
            if (res is String) return res
        }
        return null
    }

    private fun isNotificationIcon(view: View): Boolean {
        val cls = view.javaClass
        val getter = notifGetters.getOrPut(cls) {
            runCatching {
                val m = cls.getMethod("getNotification")
                m.isAccessible = true
                m
            }.getOrDefault(reflectMiss)
        }
        if (getter !== reflectMiss) {
            val notif = runCatching { (getter as Method).invoke(view) }.getOrNull()
            if (notif != null) return true
        }
        val field = notifFields.getOrPut(cls) {
            var c: Class<*>? = cls
            var found: Any = reflectMiss
            var depth = 0
            while (c != null && c != Any::class.java && depth < 8) {
                val f = runCatching { c.getDeclaredField("mNotification") }.getOrNull()
                if (f != null) {
                    f.isAccessible = true
                    found = f
                    break
                }
                c = c.superclass
                depth++
            }
            found
        }
        if (field !== reflectMiss) {
            val notif = runCatching { (field as Field).get(view) }.getOrNull()
            if (notif != null) return true
        }
        return false
    }

    private fun getter(cls: Class<*>): Method? {
        val cached = slotGetters.getOrPut(cls) {
            runCatching {
                val m = cls.getMethod("getSlot")
                m.isAccessible = true
                m
            }.getOrDefault(reflectMiss)
        }
        return cached as? Method
    }

    private fun field(cls: Class<*>): Field? {
        val cached = slotFields.getOrPut(cls) {
            var c: Class<*>? = cls
            var found: Any = reflectMiss
            var depth = 0
            while (c != null && c != Any::class.java && depth < 6) {
                for (f in c.declaredFields) {
                    val name = f.name
                    if ((name == "mSlot" || name == "slot") && f.type == String::class.java) {
                        f.isAccessible = true
                        found = f
                        break
                    }
                }
                if (found !== reflectMiss) break
                c = c.superclass
                depth++
            }
            found
        }
        return cached as? Field
    }
}
