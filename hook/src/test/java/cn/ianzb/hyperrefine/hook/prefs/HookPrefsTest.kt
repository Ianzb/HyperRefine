package cn.ianzb.hyperrefine.hook.prefs

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HookPrefsTest {

    private class FakePrefs(
        private val failOnRegister: (callIndex: Int) -> Boolean = { false },
    ) {
        val registered = LinkedHashSet<SharedPreferences.OnSharedPreferenceChangeListener>()
        var registerCalls = 0
        var unregisterCalls = 0

        val proxy: SharedPreferences = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "registerOnSharedPreferenceChangeListener" -> {
                    registerCalls++
                    val index = registerCalls
                    if (failOnRegister(index)) throw IllegalStateException("register unsupported")
                    @Suppress("UNCHECKED_CAST")
                    registered.add(args!![0] as SharedPreferences.OnSharedPreferenceChangeListener)
                    null
                }
                "unregisterOnSharedPreferenceChangeListener" -> {
                    unregisterCalls++
                    @Suppress("UNCHECKED_CAST")
                    registered.remove(args!![0] as SharedPreferences.OnSharedPreferenceChangeListener)
                    null
                }
                "getBoolean" -> args?.get(1) ?: false
                "contains" -> false
                else -> null
            }
        } as SharedPreferences

        fun notifyListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
            listener.onSharedPreferenceChanged(proxy, "prefs_key_demo")
        }
    }

    private fun withHookPrefs(
        block: (
            setPrefs: (SharedPreferences?) -> Unit,
            listeners: MutableList<SharedPreferences.OnSharedPreferenceChangeListener>,
        ) -> Unit,
    ) {
        val field = HookPrefs::class.java.getDeclaredField("prefs").apply { isAccessible = true }
        val listenersField = HookPrefs::class.java.getDeclaredField("changeListeners").apply { isAccessible = true }
        val previousPrefs = field.get(HookPrefs)
        @Suppress("UNCHECKED_CAST")
        val listeners = listenersField.get(HookPrefs) as MutableList<SharedPreferences.OnSharedPreferenceChangeListener>
        val snapshot = synchronized(listeners) {
            val copy = listeners.toList()
            listeners.clear()
            copy
        }
        field.set(HookPrefs, null)
        try {
            block({ value -> field.set(HookPrefs, value) }, listeners)
        } finally {
            synchronized(listeners) {
                listeners.clear()
                listeners.addAll(snapshot)
            }
            field.set(HookPrefs, previousPrefs)
        }
    }

    @Test
    fun registerFailureReturnsNullAndRetainsNoStrongReference() = withHookPrefs { setPrefs, listeners ->
        val failing = FakePrefs(failOnRegister = { true })
        setPrefs(failing.proxy)
        val before = synchronized(listeners) { listeners.size }
        var callbacks = 0

        val handle = HookPrefs.registerListenerHandle { callbacks++ }
        assertNull(handle)
        HookPrefs.registerListener { callbacks++ }
        assertEquals(before, synchronized(listeners) { listeners.size })
        assertTrue(failing.registered.isEmpty())
        assertEquals(0, callbacks)
    }

    @Test
    fun uninitializedPrefsReturnsNullHandle() = withHookPrefs { setPrefs, listeners ->
        setPrefs(null)
        val before = synchronized(listeners) { listeners.size }
        assertNull(HookPrefs.registerListenerHandle { })
        assertEquals(before, synchronized(listeners) { listeners.size })
    }

    @Test
    fun initWithNewInstanceMigratesListenersAndDropsFailedRegistrations() = withHookPrefs { _, listeners ->
        val first = FakePrefs()
        val second = FakePrefs(failOnRegister = { index -> index == 2 })
        HookPrefs.init(first.proxy)
        var firstCallbacks = 0
        var secondCallbacks = 0
        val h1 = HookPrefs.registerListenerHandle { firstCallbacks++ }
        val h2 = HookPrefs.registerListenerHandle { secondCallbacks++ }
        assertNotNull(h1)
        assertNotNull(h2)
        assertTrue(first.registered.contains(h1))
        assertTrue(first.registered.contains(h2))
        val sizeAfterTwo = synchronized(listeners) { listeners.size }

        HookPrefs.init(second.proxy)

        assertTrue("old prefs must be unregistered after migration", first.registered.isEmpty())
        assertEquals(2, first.unregisterCalls)
        assertTrue(second.registered.contains(h1))
        assertFalse(second.registered.contains(h2))
        assertEquals(sizeAfterTwo - 1, synchronized(listeners) { listeners.size })
        assertTrue(synchronized(listeners) { listeners.contains(h1) })
        assertFalse(synchronized(listeners) { listeners.contains(h2) })

        second.notifyListener(h1!!)
        assertEquals(1, firstCallbacks)
        assertEquals(0, secondCallbacks)

        HookPrefs.init(second.proxy)
        assertEquals("same instance must not re-register listeners", 2, second.registerCalls)
        assertEquals(0, second.unregisterCalls)

        HookPrefs.unregisterListener(h1)
        HookPrefs.unregisterListener(h1)
        HookPrefs.unregisterListener(null)
        assertFalse(second.registered.contains(h1))
        assertEquals(sizeAfterTwo - 2, synchronized(listeners) { listeners.size })
    }

    @Test
    fun sameInstanceInitIsIdempotentAndKeepsListenerRegistered() = withHookPrefs { _, _ ->
        val prefs = FakePrefs()
        HookPrefs.init(prefs.proxy)
        var calls = 0
        val handle = HookPrefs.registerListenerHandle { calls++ }
        assertNotNull(handle)
        HookPrefs.init(prefs.proxy)
        assertEquals(1, prefs.registerCalls)
        assertEquals(0, prefs.unregisterCalls)
        assertTrue(prefs.registered.contains(handle))
        HookPrefs.unregisterListener(handle)
        assertFalse(prefs.registered.contains(handle))
    }
}
