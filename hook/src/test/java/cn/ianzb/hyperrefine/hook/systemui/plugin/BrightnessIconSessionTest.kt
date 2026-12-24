package cn.ianzb.hyperrefine.hook.systemui.plugin

import android.content.SharedPreferences
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import java.lang.reflect.Proxy
import java.util.ArrayDeque
import java.util.Collections
import java.util.IdentityHashMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BrightnessIconSessionTest {

    private class FakeView(initialClickable: Boolean) {
        var clickable: Boolean = initialClickable
        var listener: (() -> Unit)? = null
    }

    private class ListenerHandle(val callback: () -> Unit)

    private class Harness {
        var enabled = true
        val mainQueue = ArrayDeque<Runnable>()
        val activeListeners = IdentityHashMap<() -> Unit, Boolean>()
        var registerCount = 0
        var unregisterCount = 0
        var hooksInstalled = 0

        fun makeBinder() = BrightnessIconPolicy.ClickListenerBinder<FakeView>(
            setListener = { view, action ->
                view.clickable = true
                view.listener = action
            },
            getClickable = { it.clickable },
            setClickable = { view, value -> view.clickable = value },
        )

        val controller = BrightnessIconPolicy.PluginSessionController(
            createBinder = { makeBinder() },
            registerPrefListener = { onChange ->
                activeListeners[onChange] = true
                registerCount++
                ListenerHandle(onChange)
            },
            unregisterPrefListener = { handle ->
                val typed = handle as? ListenerHandle
                if (typed != null) {
                    activeListeners.remove(typed.callback)
                    unregisterCount++
                }
            },
            readEnabled = { enabled },
            postToMain = { action -> mainQueue.add(Runnable { action() }) },
        )
    }

    @Test
    fun sameLoaderInstallIsDeduplicated() {
        val h = Harness()
        val loader = Any()
        assertTrue(h.controller.install(loader) { h.hooksInstalled++ })
        assertFalse(h.controller.install(loader) { h.hooksInstalled++ })
        assertFalse(h.controller.install(loader) { h.hooksInstalled++ })
        assertEquals(1, h.hooksInstalled)
        assertEquals(1, h.registerCount)
        assertEquals(0, h.unregisterCount)
        assertEquals(1, h.activeListeners.size)
        assertTrue(h.controller.activeScope()!!.isActive())
        h.controller.releaseCurrent()
    }

    @Test
    fun pluginReloadKeepsSingleListenerAndRestoresOldViewClickable() {
        val h = Harness()
        val loaderA = Any()
        val viewA = FakeView(false)
        var oldScope: BrightnessIconPolicy.SessionScope<FakeView>? = null

        assertTrue(
            h.controller.install(loaderA) { scope ->
                oldScope = scope
                scope.binder.bind(viewA) {}
            },
        )
        assertTrue(viewA.clickable)
        assertNotNull(viewA.listener)
        assertEquals(1, h.activeListeners.size)

        val loaderB = Any()
        val viewB = FakeView(false)
        var newScope: BrightnessIconPolicy.SessionScope<FakeView>? = null
        assertTrue(
            h.controller.install(loaderB) { scope ->
                newScope = scope
                scope.binder.bind(viewB) {}
            },
        )

        assertFalse("old session must become inactive after reload", oldScope!!.isActive())
        assertTrue(newScope!!.isActive())
        assertNull("old view click listener must be removed", viewA.listener)
        assertFalse("old view original clickable=false must be restored", viewA.clickable)
        assertEquals("only one active preference listener may remain", 1, h.activeListeners.size)
        assertEquals(1, h.unregisterCount)
        assertEquals(1, h.registerCount - h.unregisterCount)
        assertTrue(viewB.clickable)
        assertNotNull(viewB.listener)
        assertSame(newScope, h.controller.activeScope())

        for (i in 0 until 10) {
            h.controller.install(Any()) { }
            assertEquals(1, h.activeListeners.size)
        }
        assertEquals(12, h.registerCount)
        assertEquals(11, h.unregisterCount)
        assertNull(viewB.listener)
        assertFalse(viewB.clickable)
        h.controller.releaseCurrent()
        assertEquals(0, h.activeListeners.size)
    }

    @Test
    fun pendingAsyncDetachIsSkippedOnReenableOrSessionSwitch() {
        val h = Harness()
        val loaderA = Any()
        val viewA = FakeView(false)
        h.controller.install(loaderA) { scope -> scope.binder.bind(viewA) {} }

        h.enabled = false
        val listenerA = h.activeListeners.keys.single()
        listenerA.invoke()
        assertEquals(1, h.mainQueue.size)

        h.enabled = true
        h.mainQueue.removeFirst().run()
        assertTrue("reenabled before async detach runs -> keep binding", viewA.clickable)
        assertNotNull(viewA.listener)

        h.enabled = false
        listenerA.invoke()
        assertEquals(1, h.mainQueue.size)
        val loaderB = Any()
        val viewB = FakeView(false)
        h.controller.install(loaderB) { scope -> scope.binder.bind(viewB) {} }
        h.enabled = false
        h.mainQueue.removeFirst().run()
        assertFalse(viewA.clickable)
        assertNull(viewA.listener)
        assertTrue(viewB.clickable)
        assertNotNull(viewB.listener)
        assertTrue(h.controller.activeScope()!!.isActive())
        h.controller.releaseCurrent()
    }

    @Test
    fun releaseCurrentUnregistersAndRestoresIdempotently() {
        val h = Harness()
        val scopeRef = arrayOfNulls<BrightnessIconPolicy.SessionScope<FakeView>>(1)
        val view = FakeView(true)
        h.controller.install(Any()) { scope ->
            scopeRef[0] = scope
            scope.binder.bind(view) {}
        }
        h.controller.releaseCurrent()
        assertNull(h.controller.activeScope())
        assertFalse(scopeRef[0]!!.isActive())
        assertNull(view.listener)
        assertTrue(view.clickable)
        assertEquals(0, h.activeListeners.size)
        assertEquals(1, h.unregisterCount)

        h.controller.releaseCurrent()
        assertEquals(1, h.unregisterCount)
    }

    @Test
    fun setupFailureRollsBackWithoutLeakingListenerOrKillingOldSession() {
        val h = Harness()
        val loaderA = Any()
        val viewA = FakeView(false)
        h.controller.install(loaderA) { scope -> scope.binder.bind(viewA) {} }
        val oldScope = h.controller.activeScope()

        val candidateView = FakeView(false)
        try {
            h.controller.install(Any()) { scope ->
                scope.binder.bind(candidateView) {}
                throw IllegalStateException("simulated anchor failure")
            }
            fail("expected install to rethrow setup failure")
        } catch (_: IllegalStateException) {
        }

        assertSame(oldScope, h.controller.activeScope())
        assertTrue(oldScope!!.isActive())
        assertNotNull("old session view binding must remain intact", viewA.listener)
        assertNull(candidateView.listener)
        assertFalse(candidateView.clickable)
        assertEquals("no preference listener was registered for failed candidate", 1, h.activeListeners.size)
        assertEquals(1, h.registerCount)
        assertEquals(0, h.unregisterCount)
        h.controller.releaseCurrent()
        assertEquals(0, h.activeListeners.size)
        assertNull(viewA.listener)
    }

    @Test
    fun registerListenerFailureAlsoRollsBackToPreviousSession() {
        var attempts = 0
        var activeCount = 0
        var unregisterCount = 0
        val firstBinder = BrightnessIconPolicy.ClickListenerBinder<FakeView>(
            setListener = { view, action -> view.clickable = true; view.listener = action },
            getClickable = { it.clickable },
            setClickable = { view, value -> view.clickable = value },
        )
        val controller = BrightnessIconPolicy.PluginSessionController(
            createBinder = { firstBinder },
            registerPrefListener = {
                attempts++
                if (attempts > 1) throw IllegalStateException("prefs unavailable")
                activeCount++
                Any()
            },
            unregisterPrefListener = { handle ->
                if (handle != null) {
                    activeCount--
                    unregisterCount++
                }
            },
            readEnabled = { true },
            postToMain = { },
        )
        val loaderA = Any()
        assertTrue(controller.install(loaderA) { })
        val firstScope = controller.activeScope()

        try {
            controller.install(Any()) { }
            fail("expected registerPrefListener failure to propagate")
        } catch (_: IllegalStateException) {
        }

        assertSame(firstScope, controller.activeScope())
        assertTrue(firstScope!!.isActive())
        assertEquals(1, activeCount)
        assertEquals(0, unregisterCount)
        controller.releaseCurrent()
        assertEquals(0, activeCount)
        assertEquals(1, unregisterCount)
    }

    @Test
    fun nullPrefListenerHandleKeepsSessionUsableAndReleasesWithoutUnregister() {
        val h = Harness()
        val controller = BrightnessIconPolicy.PluginSessionController<FakeView>(
            createBinder = { h.makeBinder() },
            registerPrefListener = { null },
            unregisterPrefListener = { handle ->
                if (handle != null) h.unregisterCount++
            },
            readEnabled = { h.enabled },
            postToMain = { action -> h.mainQueue.add(Runnable { action() }) },
        )
        val loader = Any()
        val view = FakeView(false)
        var scope: BrightnessIconPolicy.SessionScope<FakeView>? = null
        assertTrue(controller.install(loader) { s ->
            scope = s
            s.binder.bind(view) {}
        })
        assertTrue(scope!!.isActive())
        assertNotNull(view.listener)
        assertFalse(controller.install(loader) { })
        controller.releaseCurrent()
        assertNull(controller.activeScope())
        assertEquals(0, h.unregisterCount)
        assertEquals(null, view.listener)
    }

    @Test
    fun hookPrefsListenerHandleUnregistersAndDropsStrongReference() {
        val field = HookPrefs::class.java.getDeclaredField("prefs").apply { isAccessible = true }
        val listenersField = HookPrefs::class.java.getDeclaredField("changeListeners").apply { isAccessible = true }
        val previousPrefs = field.get(HookPrefs)
        @Suppress("UNCHECKED_CAST")
        val listeners = listenersField.get(HookPrefs) as MutableList<SharedPreferences.OnSharedPreferenceChangeListener>
        val beforeSize = synchronized(listeners) { listeners.size }

        val registered = Collections.newSetFromMap(
            IdentityHashMap<SharedPreferences.OnSharedPreferenceChangeListener, Boolean>(),
        )
        val proxy = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "registerOnSharedPreferenceChangeListener" -> {
                    registered.add(args!![0] as SharedPreferences.OnSharedPreferenceChangeListener)
                    null
                }
                "unregisterOnSharedPreferenceChangeListener" -> {
                    registered.remove(args!![0])
                    null
                }
                "getBoolean" -> args?.get(1) ?: false
                "contains" -> false
                else -> null
            }
        } as SharedPreferences

        try {
            field.set(HookPrefs, proxy)
            var callbacks = 0
            val handle = HookPrefs.registerListenerHandle { callbacks++ }
            assertNotNull(handle)
            assertEquals(beforeSize + 1, synchronized(listeners) { listeners.size })
            assertEquals(1, registered.size)
            assertFalse(registered.contains(handle))

            val dispatcher = registered.single()
            val onChanged = SharedPreferences.OnSharedPreferenceChangeListener::class.java
                .getMethod("onSharedPreferenceChanged", SharedPreferences::class.java, String::class.java)
            onChanged.invoke(dispatcher, proxy, "prefs_key_demo")
            assertEquals(1, callbacks)

            HookPrefs.unregisterListener(handle)
            assertEquals(beforeSize, synchronized(listeners) { listeners.size })
            assertTrue("dispatcher must be removed from SharedPreferences", registered.isEmpty())
            HookPrefs.unregisterListener(handle)
            HookPrefs.unregisterListener(null)
            assertEquals(beforeSize, synchronized(listeners) { listeners.size })
        } finally {
            synchronized(listeners) {
                while (listeners.size > beforeSize) {
                    listeners.removeAt(listeners.size - 1)
                }
            }
            field.set(HookPrefs, previousPrefs)
        }
    }
}
