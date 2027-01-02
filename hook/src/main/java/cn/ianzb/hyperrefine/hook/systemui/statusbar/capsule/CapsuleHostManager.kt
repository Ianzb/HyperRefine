package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.ViewParent
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * 四类已验证原生宿主的会话注册表。
 *
 * 只接受同时满足以下条件的宿主：类名精确命中、包含 `MiuiBatteryMeterView` 的 `battery`
 * 与 `MiuiStatusIconContainer` 的 `statusIcons`，且两者都在宿主子树内。
 * 任一条件不满足时返回 null，不创建会话、不改动原生视图。
 */
object CapsuleHostManager {

    private const val TAG = "CapsuleBar host"

    private val mainHandler = Handler(Looper.getMainLooper())

    private val hostSessions = WeakHashMap<View, CapsuleHostSession>()
    private val pluginSessions = WeakHashMap<View, CapsulePluginHeaderSession>()
    private val batterySessions = WeakHashMap<View, CapsuleHostSession>()
    private val sessionCache = WeakHashMap<View, CapsuleHostSession>()
    private val idCache = ConcurrentHashMap<String, Int>()

    fun onHostReady(host: View?) {
        if (host == null) return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            attachLocked(host)
        } else {
            mainHandler.post { attachLocked(host) }
        }
    }

    fun onHostDetached(host: View?) {
        if (host == null) return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            detachLocked(host)
        } else {
            mainHandler.post { detachLocked(host) }
        }
    }

    fun onBatteryMeasure(battery: View?) {
        val session = battery?.let { batterySessions[it] } ?: return
        runCatching { session.afterMeasure(0, 0) }
            .onFailure { HookHelper.log("$TAG measure callback failed", it) }
    }

    fun onBatteryLayout(battery: View?) {
        val session = battery?.let { batterySessions[it] } ?: return
        runCatching { session.afterLayout() }
            .onFailure { HookHelper.log("$TAG layout callback failed", it) }
    }

    fun onBatteryTintChanged(battery: View?) {
        val session = battery?.let { batterySessions[it] } ?: return
        runCatching { session.syncTintFromFields() }
            .onFailure { HookHelper.log("$TAG tint callback failed", it) }
    }

    fun onBatteryContainerMeasure(container: View?) {
        val session = container?.let { sessionForView(it) } ?: return
        runCatching { session.prepareBatteryMeasure() }
            .onFailure { HookHelper.log("$TAG container measure callback failed", it) }
    }

    fun requestLayoutForBattery(battery: View?) {
        val session = battery?.let { batterySessions[it] } ?: return
        session.requestLayout()
    }

    // ---------------- control center plugin header ----------------

    fun onPluginHeaderReady(target: ViewGroup?) {
        if (target == null) return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            attachPluginLocked(target)
        } else {
            mainHandler.post { attachPluginLocked(target) }
        }
    }

    fun onPluginHeaderDetachedUnder(root: View?) {
        if (root == null) return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            detachPluginUnderLocked(root)
        } else {
            mainHandler.post { detachPluginUnderLocked(root) }
        }
    }

    fun pluginSessionsSnapshot(): List<CapsulePluginHeaderSession> {
        if (pluginSessions.isEmpty()) return emptyList()
        val result = ArrayList<CapsulePluginHeaderSession>(pluginSessions.size)
        for (session in pluginSessions.values) {
            if (!session.isDestroyed()) result.add(session)
        }
        return result
    }

    fun pluginHeaderContainersSnapshot(): List<ViewGroup> =
        pluginSessionsSnapshot().filter { it.isMounted() }.map { it.target }

    /** 控制中心原生宿主（QS / QS_FAKE）是否已经接管胶囊。 */
    fun hasActiveQsCapsule(): Boolean = sessionsSnapshot().any { session ->
        (session.location == CapsuleLocation.QS || session.location == CapsuleLocation.QS_FAKE) &&
            session.isTakeoverActive()
    }

    fun hasMountedPluginSessionExcept(session: CapsulePluginHeaderSession): Boolean =
        pluginSessions.values.any { it !== session && it.isMounted() }

    private fun attachPluginLocked(target: ViewGroup) {
        pluginSessions[target]?.let { existing ->
            if (!existing.isDestroyed()) {
                CapsuleBarRuntime.onPluginHeaderAttached(existing)
                return
            }
            pluginSessions.remove(target)
        }
        if (!target.isAttachedToWindow) return
        val session = CapsulePluginHeaderSession(target)
        pluginSessions[target] = session
        HookHelper.log("$TAG plugin header registered: " + target.javaClass.simpleName)
        CapsuleBarRuntime.onPluginHeaderAttached(session)
    }

    private fun detachPluginUnderLocked(root: View) {
        val doomed = ArrayList<CapsulePluginHeaderSession>()
        for (session in pluginSessions.values) {
            if (session.target === root || isDescendant(root, session.target)) doomed.add(session)
        }
        for (session in doomed) removePluginLocked(session)
    }

    private fun removePluginLocked(session: CapsulePluginHeaderSession) {
        if (pluginSessions[session.target] === session) pluginSessions.remove(session.target)
        session.destroy()
        HookHelper.log("$TAG plugin header detached: " + session.target.javaClass.simpleName)
        CapsuleBarRuntime.onPluginHeadersChanged()
    }

    fun sessionsSnapshot(): List<CapsuleHostSession> {
        if (hostSessions.isEmpty()) return emptyList()
        val result = ArrayList<CapsuleHostSession>(hostSessions.size)
        for (session in hostSessions.values) {
            if (!session.isDestroyed()) result.add(session)
        }
        return result
    }

    fun sessionsForLocation(location: CapsuleLocation): List<CapsuleHostSession> =
        sessionsSnapshot().filter { it.location == location }

    /** 沿祖先链查找胶囊会话；被胶囊涉及的容器 / 管理器 / 图标都能落到同一会话。 */
    fun sessionForView(view: View?): CapsuleHostSession? {
        if (view == null) return null
        sessionCache[view]?.let { cached ->
            if (!cached.isDestroyed()) return cached
            sessionCache.remove(view)
        }
        batterySessions[view]?.let { cached ->
            if (!cached.isDestroyed()) {
                sessionCache[view] = cached
                return cached
            }
        }
        hostSessions[view]?.let { cached ->
            if (!cached.isDestroyed()) {
                sessionCache[view] = cached
                return cached
            }
        }
        var current: View? = view.parent as? View
        var depth = 0
        while (current != null && depth < 32) {
            val session = hostSessions[current] ?: batterySessions[current]
            if (session != null && !session.isDestroyed()) {
                sessionCache[view] = session
                return session
            }
            current = current.parent as? View
            depth++
        }
        return null
    }

    private fun attachLocked(host: View) {
        hostSessions[host]?.let { existing ->
            if (!existing.isDestroyed()) {
                CapsuleBarRuntime.onSessionAttached(existing)
            }
            return
        }
        val location = CapsuleBarSlots.locationOfHost(host) ?: return
        val battery = findById(host, "battery")
        if (battery == null || !CapsuleBarSlots.isMiuiBatteryView(battery) || battery !is ViewGroup) {
            HookHelper.log(
                "$TAG skip $location host=${host.javaClass.simpleName}: " +
                    "battery=${battery?.javaClass?.simpleName ?: "missing"}"
            )
            return
        }
        val icons = findById(host, "statusIcons")
        if (icons == null || !CapsuleBarSlots.isStatusIconContainer(icons) || icons !is ViewGroup) {
            HookHelper.log(
                "$TAG skip $location host=${host.javaClass.simpleName}: " +
                    "statusIcons=${icons?.javaClass?.simpleName ?: "missing"}"
            )
            return
        }
        if (!isDescendant(host, battery) || !isDescendant(host, icons) || battery === icons) {
            HookHelper.log("$TAG skip $location: battery/statusIcons outside host subtree")
            return
        }
        batterySessions[battery]?.let { stale ->
            HookHelper.log("$TAG replacing stale session for battery ${battery.javaClass.simpleName}")
            removeSessionLocked(stale)
        }
        val session = CapsuleHostSession(host, location, battery, icons)
        hostSessions[host] = session
        batterySessions[battery] = session
        sessionCache.clear()
        HookHelper.log(
            "$TAG attached @ $location host=${host.javaClass.simpleName} " +
                "battery=${battery.javaClass.simpleName} icons=${icons.javaClass.simpleName}"
        )
        CapsuleBarRuntime.onSessionAttached(session)
    }

    private fun detachLocked(host: View) {
        val session = hostSessions[host] ?: return
        removeSessionLocked(session)
    }

    private fun removeSessionLocked(session: CapsuleHostSession) {
        if (hostSessions[session.host] === session) hostSessions.remove(session.host)
        if (batterySessions[session.battery] === session) batterySessions.remove(session.battery)
        sessionCache.clear()
        session.destroy()
        HookHelper.log("$TAG detached @ ${session.location}")
        CapsuleBarRuntime.onSessionDetached(session)
    }

    private fun findById(host: View, idName: String): View? {
        val id = idCache.getOrPut(idName) {
            runCatching {
                host.resources.getIdentifier(idName, "id", host.context.packageName)
            }.getOrDefault(0)
        }
        if (id == 0) return null
        return runCatching { host.findViewById<View>(id) }.getOrNull()
    }

    private fun isDescendant(ancestor: View, view: View): Boolean {
        var current: View? = view.parent as? View
        var depth = 0
        while (current != null && depth < 64) {
            if (current === ancestor) return true
            current = current.parent as? View
            depth++
        }
        return false
    }
}
