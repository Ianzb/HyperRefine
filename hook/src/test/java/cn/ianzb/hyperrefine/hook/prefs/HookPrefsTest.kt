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
    fun initWithNewInstanceMigratesSingleDispatcherAndKeepsListeners() = withHookPrefs { _, listeners ->
        val first = FakePrefs()
        HookPrefs.init(first.proxy)
        var firstCallbacks = 0
        var secondCallbacks = 0
        val h1 = HookPrefs.registerListenerHandle { firstCallbacks++ }
        val h2 = HookPrefs.registerListenerHandle { secondCallbacks++ }
        assertNotNull(h1)
        assertNotNull(h2)
        assertEquals(1, first.registerCalls)
        assertEquals(1, first.registered.size)
        assertFalse(first.registered.contains(h1))
        assertFalse(first.registered.contains(h2))
        assertEquals(2, synchronized(listeners) { listeners.size })
        first.notifyListener(first.registered.single())
        assertEquals(1, firstCallbacks)
        assertEquals(1, secondCallbacks)

        val second = FakePrefs()
        HookPrefs.init(second.proxy)

        assertTrue("old prefs must be unregistered after migration", first.registered.isEmpty())
        assertEquals(1, first.unregisterCalls)
        assertEquals(1, second.registerCalls)
        assertEquals(1, second.registered.size)
        assertEquals(2, synchronized(listeners) { listeners.size })
        second.notifyListener(second.registered.single())
        assertEquals(2, firstCallbacks)
        assertEquals(2, secondCallbacks)

        HookPrefs.init(second.proxy)
        assertEquals("same instance must not re-register listeners", 1, second.registerCalls)
        assertEquals(0, second.unregisterCalls)

        HookPrefs.unregisterListener(h1)
        assertEquals(1, synchronized(listeners) { listeners.size })
        assertEquals(1, second.registered.size)
        second.notifyListener(second.registered.single())
        assertEquals(2, firstCallbacks)
        assertEquals(3, secondCallbacks)

        HookPrefs.unregisterListener(h2)
        HookPrefs.unregisterListener(h2)
        HookPrefs.unregisterListener(null)
        assertTrue(second.registered.isEmpty())
        assertEquals(0, synchronized(listeners) { listeners.size })
    }

    @Test
    fun failedMigrationRetainsListenersAndRecoversOnNextInit() = withHookPrefs { _, listeners ->
        val first = FakePrefs()
        HookPrefs.init(first.proxy)
        var calls = 0
        val handle = HookPrefs.registerListenerHandle { calls++ }
        assertNotNull(handle)
        val failing = FakePrefs(failOnRegister = { true })
        HookPrefs.init(failing.proxy)
        assertTrue(first.registered.isEmpty())
        assertEquals(1, first.unregisterCalls)
        assertTrue(failing.registered.isEmpty())
        assertEquals(1, synchronized(listeners) { listeners.size })
        assertEquals(0, calls)

        val recovered = FakePrefs()
        HookPrefs.init(recovered.proxy)
        assertEquals(1, recovered.registered.size)
        assertEquals(1, synchronized(listeners) { listeners.size })
        recovered.notifyListener(recovered.registered.single())
        assertEquals(1, calls)

        HookPrefs.unregisterListener(handle)
        assertTrue(recovered.registered.isEmpty())
        assertEquals(0, synchronized(listeners) { listeners.size })
    }

    @Test
    fun sameInstanceInitRetriesFailedMigration() = withHookPrefs { _, listeners ->
        var allowRegister = false
        val failing = FakePrefs(failOnRegister = { !allowRegister })
        val first = FakePrefs()
        HookPrefs.init(first.proxy)
        var calls = 0
        val handle = HookPrefs.registerListenerHandle { calls++ }
        assertNotNull(handle)
        HookPrefs.init(failing.proxy)
        assertEquals(1, synchronized(listeners) { listeners.size })
        assertTrue(failing.registered.isEmpty())

        allowRegister = true
        HookPrefs.init(failing.proxy)
        assertEquals(1, failing.registered.size)
        failing.notifyListener(failing.registered.single())
        assertEquals(1, calls)

        HookPrefs.unregisterListener(handle)
        assertTrue(failing.registered.isEmpty())
        assertEquals(0, synchronized(listeners) { listeners.size })
    }

    @Test
    fun newRegistrationRetriesFailedMigrationAndRestoresPendingListeners() = withHookPrefs { _, listeners ->
        var allowRegister = false
        val failing = FakePrefs(failOnRegister = { !allowRegister })
        val first = FakePrefs()
        HookPrefs.init(first.proxy)
        var firstCalls = 0
        val firstHandle = HookPrefs.registerListenerHandle { firstCalls++ }
        assertNotNull(firstHandle)
        HookPrefs.init(failing.proxy)
        assertEquals(1, synchronized(listeners) { listeners.size })

        allowRegister = true
        var addedCalls = 0
        val added = HookPrefs.registerListenerHandle { addedCalls++ }
        assertNotNull(added)
        assertEquals(1, failing.registered.size)
        assertEquals(2, synchronized(listeners) { listeners.size })
        failing.notifyListener(failing.registered.single())
        assertEquals(1, firstCalls)
        assertEquals(1, addedCalls)

        HookPrefs.unregisterListener(firstHandle)
        HookPrefs.unregisterListener(added)
        assertTrue(failing.registered.isEmpty())
        assertEquals(0, synchronized(listeners) { listeners.size })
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
        assertEquals(1, prefs.registered.size)
        assertFalse(prefs.registered.contains(handle))
        HookPrefs.unregisterListener(handle)
        assertTrue(prefs.registered.isEmpty())
        assertEquals(1, prefs.unregisterCalls)
    }
}
