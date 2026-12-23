package cn.ianzb.hyperrefine.hook.systemui.plugin

import android.content.ComponentName
import android.content.Context
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

internal class PluginDispatchGate {
    private val lock = Any()
    private val claimed = WeakHashMap<Any, MutableSet<String>>()

    fun tryClaim(key: String, loader: Any, oncePerLoader: Boolean): Boolean {
        if (!oncePerLoader) return true
        synchronized(lock) {
            val set = claimed.getOrPut(loader) { mutableSetOf() }
            return if (key in set) false else {
                set.add(key)
                true
            }
        }
    }

    fun release(key: String, loader: Any) {
        synchronized(lock) {
            claimed[loader]?.remove(key)
        }
    }
}

object SystemUiPluginBridge {

    private const val FACTORY_CLASS = "com.android.systemui.shared.plugins.PluginInstance\$PluginFactory"
    private const val CREATE_METHOD = "createPluginContext"

    private val installed = AtomicBoolean(false)
    private val lock = Any()
    private val gate = PluginDispatchGate()
    private val listeners = mutableListOf<Listener>()

    private data class Listener(
        val key: String,
        val oncePerLoader: Boolean,
        val matcher: (componentClassName: String) -> Boolean,
        val action: (Context, ClassLoader) -> Unit,
    )

    fun ensureInstalled(loader: ClassLoader?): Boolean {
        if (installed.get()) return true
        val factoryClass = findClassOrNull(FACTORY_CLASS, loader)
            ?: findClassOrNull(FACTORY_CLASS, null)
            ?: return false
        val method = factoryClass.methodOrNull(CREATE_METHOD) ?: return false
        return synchronized(lock) {
            if (installed.get()) return@synchronized true
            val ok = runCatching {
                safeAfter(method, "SystemUiPluginBridge.createPluginContext") { param ->
                    val ctx = param.result as? Context ?: return@safeAfter
                    val factory = param.thisObject ?: return@safeAfter
                    val comp = try {
                        factoryClass.fieldOrNull("componentName")?.get(factory) as? ComponentName
                    } catch (_: Throwable) { null } ?: return@safeAfter
                    val clsName = comp.className
                    val snapshot: List<Listener> = synchronized(lock) { listeners.toList() }
                    val cl = ctx.classLoader ?: return@safeAfter
                    for (l in snapshot) {
                        val matched = try { l.matcher(clsName) } catch (_: Throwable) { false }
                        if (!matched) continue
                        if (!gate.tryClaim(l.key, cl, l.oncePerLoader)) continue
                        try {
                            l.action(ctx, cl)
                        } catch (t: Throwable) {
                            gate.release(l.key, cl)
                            try {
                                cn.ianzb.hyperrefine.hook.xposed.HookHelper.log("PluginBridge listener failed: ${l.key}", t)
                            } catch (_: Throwable) {}
                        }
                    }
                }
                true
            }.getOrDefault(false)
            if (ok) installed.set(true)
            ok
        }
    }

    @Synchronized
    fun register(
        loader: ClassLoader?,
        key: String,
        componentMatcher: (componentClassName: String) -> Boolean,
        oncePerLoader: Boolean = true,
        action: (pluginContext: Context, pluginClassLoader: ClassLoader) -> Unit,
    ): Boolean {
        if (!ensureInstalled(loader)) return false
        synchronized(lock) {
            if (listeners.any { it.key == key }) return true
            listeners.add(Listener(key, oncePerLoader, componentMatcher, action))
        }
        return true
    }

    internal fun resetForTest() {
        synchronized(lock) {
            listeners.clear()
            installed.set(false)
        }
    }
}
