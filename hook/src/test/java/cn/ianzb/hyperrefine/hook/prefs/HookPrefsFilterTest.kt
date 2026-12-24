package cn.ianzb.hyperrefine.hook.prefs

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HookPrefsFilterTest {

    private class RecordingPrefs {
        val registered = LinkedHashSet<SharedPreferences.OnSharedPreferenceChangeListener>()
        var failRegister = false

        val proxy: SharedPreferences = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "registerOnSharedPreferenceChangeListener" -> {
                    if (failRegister) throw IllegalStateException("register unsupported")
                    @Suppress("UNCHECKED_CAST")
                    registered.add(args!![0] as SharedPreferences.OnSharedPreferenceChangeListener)
                    null
                }
                "unregisterOnSharedPreferenceChangeListener" -> {
                    @Suppress("UNCHECKED_CAST")
                    registered.remove(args!![0] as SharedPreferences.OnSharedPreferenceChangeListener)
                    null
                }
                "getBoolean" -> args?.get(1) ?: false
                "contains" -> false
                else -> null
            }
        } as SharedPreferences

        fun notifyKey(key: String?) {
            registered.toList().forEach { it.onSharedPreferenceChanged(proxy, key) }
        }
    }

    private fun withHookPrefs(block: (RecordingPrefs) -> Unit) {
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
            val prefs = RecordingPrefs()
            HookPrefs.init(prefs.proxy)
            block(prefs)
        } finally {
            synchronized(listeners) {
                listeners.clear()
                listeners.addAll(snapshot)
            }
            field.set(HookPrefs, previousPrefs)
        }
    }

    @Test
    fun prefixListenerIgnoresUnrelatedKeysAndAdvancesRevisionOnlyWhenMatched() = withHookPrefs { prefs ->
        var calls = 0
        val handle = HookPrefs.registerForPrefixes(setOf("statusbar_icon_", "statusbar_mobile_")) {
            calls++
        }
        assertNotNull(handle)
        val startRevision = HookPrefs.revision()

        prefs.notifyKey("prefs_key_other_feature")
        prefs.notifyKey("other_feature")
        assertEquals(0, calls)
        assertEquals(startRevision, HookPrefs.revision())

        prefs.notifyKey("prefs_key_statusbar_icon_custom")
        assertEquals(1, calls)
        assertEquals(startRevision + 1, HookPrefs.revision())

        prefs.notifyKey("statusbar_mobile_mode")
        assertEquals(2, calls)
        assertEquals(startRevision + 2, HookPrefs.revision())

        prefs.notifyKey("prefs_key_statusbar_icon_")
        assertEquals(3, calls)
        assertEquals(startRevision + 3, HookPrefs.revision())

        prefs.notifyKey(null)
        assertEquals(4, calls)
        assertEquals(startRevision + 4, HookPrefs.revision())

        HookPrefs.unregisterListener(handle)
        prefs.notifyKey("prefs_key_statusbar_icon_custom")
        assertEquals(4, calls)
        assertFalse(prefs.registered.contains(handle))
    }

    @Test
    fun keyListenerAcceptsLogicalAndPrefixedKeysOnly() = withHookPrefs { prefs ->
        var calls = 0
        val handle = HookPrefs.registerForKeys(setOf("demo_key")) { calls++ }
        assertNotNull(handle)
        prefs.notifyKey("prefs_key_other")
        prefs.notifyKey("prefs_key_demo_key_extra")
        assertEquals(0, calls)
        prefs.notifyKey("prefs_key_demo_key")
        assertEquals(1, calls)
        prefs.notifyKey("demo_key")
        assertEquals(2, calls)
        prefs.notifyKey(null)
        assertEquals(3, calls)
        HookPrefs.unregisterListener(handle)
    }

    @Test
    fun emptyKeyFilterAcceptsAllChanges() = withHookPrefs { prefs ->
        var calls = 0
        val handle = HookPrefs.registerListenerHandle { calls++ }
        assertNotNull(handle)
        val startRevision = HookPrefs.revision()
        prefs.notifyKey("prefs_key_anything")
        prefs.notifyKey(null)
        assertEquals(2, calls)
        assertEquals(startRevision + 2, HookPrefs.revision())
        HookPrefs.unregisterListener(handle)
    }

    @Test
    fun failedRegistrationReturnsNullAndDoesNotAdvanceRevision() = withHookPrefs { prefs ->
        prefs.failRegister = true
        val startRevision = HookPrefs.revision()
        var calls = 0
        val handle = HookPrefs.registerForPrefixes(setOf("statusbar_icon_")) { calls++ }
        assertNull(handle)
        assertTrue(prefs.registered.isEmpty())
        assertEquals(startRevision, HookPrefs.revision())
        prefs.notifyKey("prefs_key_statusbar_icon_custom")
        assertEquals(0, calls)
    }

    @Test
    fun scopedRevisionIgnoresOtherFeatureChangesEvenWithBroadListener() = withHookPrefs { prefs ->
        val iconScope = HookPrefs.revisionScope(prefixes = setOf("statusbar_icon_"))
        val batteryScope = HookPrefs.revisionScope(
            keys = setOf("battery_detail_hide_icon", "battery_detail_hide_digital"),
        )
        var broadCalls = 0
        val broad = HookPrefs.registerListenerHandle { broadCalls++ }
        assertNotNull(broad)
        val iconStart = iconScope.get()
        val batteryStart = batteryScope.get()
        val globalStart = HookPrefs.revision()

        prefs.notifyKey("prefs_key_unrelated_feature")
        assertEquals(1, broadCalls)
        assertEquals(globalStart + 1, HookPrefs.revision())
        assertEquals(iconStart, iconScope.get())
        assertEquals(batteryStart, batteryScope.get())

        prefs.notifyKey("prefs_key_statusbar_icon_wifi_display")
        assertEquals(iconStart + 1, iconScope.get())
        assertEquals(batteryStart, batteryScope.get())

        prefs.notifyKey("battery_detail_hide_digital")
        assertEquals(iconStart + 1, iconScope.get())
        assertEquals(batteryStart + 1, batteryScope.get())

        prefs.notifyKey("prefs_key_battery_detail_hide_icon")
        assertEquals(iconStart + 1, iconScope.get())
        assertEquals(batteryStart + 2, batteryScope.get())

        prefs.notifyKey(null)
        assertEquals(iconStart + 2, iconScope.get())
        assertEquals(batteryStart + 3, batteryScope.get())
        HookPrefs.unregisterListener(broad)
    }

    @Test
    fun multipleListenersShareOneRevisionAdvancePerPreferenceEvent() = withHookPrefs { prefs ->
        val iconScopeA = HookPrefs.revisionScope(prefixes = setOf("statusbar_icon_"))
        val iconScopeB = HookPrefs.revisionScope(prefixes = setOf("statusbar_icon_"))
        val broadScope = HookPrefs.revisionScope(keys = setOf("other_feature"))
        var iconCallsA = 0
        var iconCallsB = 0
        var broadCalls = 0
        val iconA = HookPrefs.registerForPrefixes(setOf("statusbar_icon_")) { iconCallsA++ }
        val iconB = HookPrefs.registerForPrefixes(setOf("statusbar_icon_")) { iconCallsB++ }
        val broad = HookPrefs.registerListenerHandle { broadCalls++ }
        assertNotNull(iconA)
        assertNotNull(iconB)
        assertNotNull(broad)
        assertEquals(1, prefs.registered.size)

        val iconStartA = iconScopeA.get()
        val iconStartB = iconScopeB.get()
        val broadStart = broadScope.get()
        val globalStart = HookPrefs.revision()

        prefs.notifyKey("prefs_key_statusbar_icon_custom")
        assertEquals(1, iconCallsA)
        assertEquals(1, iconCallsB)
        assertEquals(1, broadCalls)
        assertEquals(iconStartA + 1, iconScopeA.get())
        assertEquals(iconStartB + 1, iconScopeB.get())
        assertEquals(broadStart, broadScope.get())
        assertEquals(globalStart + 1, HookPrefs.revision())

        prefs.notifyKey("prefs_key_other_feature")
        assertEquals(1, iconCallsA)
        assertEquals(1, iconCallsB)
        assertEquals(2, broadCalls)
        assertEquals(iconStartA + 1, iconScopeA.get())
        assertEquals(broadStart + 1, broadScope.get())
        assertEquals(globalStart + 2, HookPrefs.revision())

        prefs.notifyKey("prefs_key_unrelated_feature")
        assertEquals(1, iconCallsA)
        assertEquals(1, iconCallsB)
        assertEquals(3, broadCalls)
        assertEquals(iconStartA + 1, iconScopeA.get())
        assertEquals(broadStart + 1, broadScope.get())
        assertEquals(globalStart + 3, HookPrefs.revision())

        HookPrefs.unregisterListener(iconA)
        HookPrefs.unregisterListener(iconB)
        HookPrefs.unregisterListener(broad)
        assertTrue(prefs.registered.isEmpty())
    }

    @Test
    fun scopedRevisionInvalidatesWhenRemotePreferencesRebind() = withHookPrefs { prefs ->
        val prefixScope = HookPrefs.revisionScope(prefixes = setOf("statusbar_icon_"))
        val keyScope = HookPrefs.revisionScope(keys = setOf("statusbar_mobile_hide_type"))
        val prefixStart = prefixScope.get()
        val keyStart = keyScope.get()
        val broad = HookPrefs.registerListenerHandle {}
        assertNotNull(broad)

        val replacement = RecordingPrefs()
        HookPrefs.init(replacement.proxy)
        assertEquals(prefixStart + 1, prefixScope.get())
        assertEquals(keyStart + 1, keyScope.get())

        prefs.notifyKey("prefs_key_statusbar_icon_custom")
        assertEquals(prefixStart + 1, prefixScope.get())
        replacement.notifyKey("prefs_key_statusbar_icon_custom")
        assertEquals(prefixStart + 2, prefixScope.get())
        replacement.notifyKey("prefs_key_statusbar_mobile_hide_type")
        assertEquals(keyStart + 2, keyScope.get())
    }
}
