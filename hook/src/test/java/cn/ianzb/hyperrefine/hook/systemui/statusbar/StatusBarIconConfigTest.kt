package cn.ianzb.hyperrefine.hook.systemui.statusbar

import android.content.SharedPreferences
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusBarIconConfigTest {

    private class MapPrefsSource(private val values: Map<String, Any?>) : StatusBarIconPrefsSource {
        override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
            values[key] as? Boolean ?: defaultValue

        override fun getString(key: String, defaultValue: String?): String? =
            values[key] as? String ?: defaultValue

        override fun getFloat(key: String, defaultValue: Float): Float = when (val value = values[key]) {
            is Float -> value
            is Number -> value.toFloat()
            is String -> value.toFloatOrNull() ?: defaultValue
            else -> defaultValue
        }

        override fun getIntFlexible(key: String, defaultValue: Int): Int = when (val value = values[key]) {
            is Int -> value
            is Long -> value.toInt()
            is Float -> value.toInt()
            is String -> value.toIntOrNull() ?: defaultValue
            else -> defaultValue
        }
    }

    private class MutablePrefs {
        val values = mutableMapOf<String, Any?>()
        private val listeners = LinkedHashSet<SharedPreferences.OnSharedPreferenceChangeListener>()

        val proxy: SharedPreferences = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            val key = args?.getOrNull(0) as? String
            when (method.name) {
                "getAll" -> HashMap(values)
                "contains" -> key != null && values.containsKey(key)
                "getBoolean" -> values[key] as? Boolean ?: (args[1] as Boolean)
                "getString" -> values[key] as? String ?: (args[1] as String?)
                "getFloat" -> values[key] as? Float ?: (args[1] as Float)
                "getInt" -> values[key] as? Int ?: (args[1] as Int)
                "getLong" -> values[key] as? Long ?: (args[1] as Long)
                "registerOnSharedPreferenceChangeListener" -> {
                    @Suppress("UNCHECKED_CAST")
                    listeners.add(args[0] as SharedPreferences.OnSharedPreferenceChangeListener)
                    true
                }
                "unregisterOnSharedPreferenceChangeListener" -> {
                    @Suppress("UNCHECKED_CAST")
                    listeners.remove(args[0] as SharedPreferences.OnSharedPreferenceChangeListener)
                    true
                }
                else -> null
            }
        } as SharedPreferences

        fun put(key: String, value: Any?) {
            values[key] = value
        }

        fun notifyChanged(key: String) {
            listeners.toList().forEach { it.onSharedPreferenceChanged(proxy, key) }
        }
    }

    private fun withHookPrefs(block: (MutablePrefs) -> Unit) {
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
        StatusBarIconConfigReader.clearCache()
        try {
            val fake = MutablePrefs()
            HookPrefs.init(fake.proxy)
            block(fake)
        } finally {
            synchronized(listeners) {
                listeners.clear()
                listeners.addAll(snapshot)
            }
            field.set(HookPrefs, previousPrefs)
            StatusBarIconConfigReader.clearCache()
        }
    }

    @Test
    fun defaultsMatchRegistryRecommendationsWithoutStoredValues() {
        val source = MapPrefsSource(emptyMap())
        val wifi = StatusBarIconConfigParser.parseComponent(StatusBarIconRegistry.WIFI, source)
        assertEquals("", wifi.display)
        assertEquals(StatusBarIconMode.SYSTEM, wifi.mode)
        assertEquals(StatusBarIconLogic.DEFAULT, wifi.logic)
        assertEquals(StatusBarIconCondition.NONE, wifi.condition)
        assertEquals(24, wifi.alarmWithin)
        assertFalse(wifi.fontWeightEnabled)
        assertFalse(wifi.fontSizeEnabled)
        assertEquals(400, wifi.fontWeight)
        assertEquals(12f, wifi.fontSize, 0f)
        assertEquals("system", wifi.align)
        assertEquals("system", wifi.speedStyle)
        assertEquals("kb_s", wifi.speedUnitStyle)
        assertEquals("arrow", wifi.speedDualArrowStyle)
        assertEquals("left", wifi.speedDualArrowPosition)
        assertTrue(wifi.speedDualUploadFirst)
        assertEquals(10, wifi.speedSlowThreshold)
        assertEquals(3, wifi.maxNotifications)
        assertEquals(0f, wifi.offsetY, 0f)
        assertEquals(1f, wifi.scale, 0f)
        assertEquals(1f, wifi.alpha, 0f)

        val clock = StatusBarIconConfigParser.parseComponent(StatusBarIconRegistry.CLOCK, source)
        assertEquals(500, clock.fontWeight)
        assertEquals(14f, clock.fontSize, 0f)

        val mobileType = StatusBarIconConfigParser.parseComponent(StatusBarIconRegistry.MOBILE_TYPE, source)
        assertEquals(13.5f, mobileType.fontSize, 0f)
        assertEquals(MobileTypePolicy.DEFAULT_SUBSCRIPT_SIZE, mobileType.subscriptSize, 0f)
        assertFalse(mobileType.standalone)
    }

    @Test
    fun parserMigratesLegacyKeysAndClampsRanges() {
        val source = MapPrefsSource(
            mapOf(
                StatusBarIconKeys.display(StatusBarIconRegistry.WIFI) to " cc_only_show ",
                StatusBarIconKeys.mode(StatusBarIconRegistry.WIFI) to "hidden",
                StatusBarIconKeys.display(StatusBarIconRegistry.CLOCK) to " cc_only_hide ",
                StatusBarIconKeys.mode(StatusBarIconRegistry.CLOCK) to "cc_only_hide",
                StatusBarIconKeys.display(StatusBarIconRegistry.MOBILE) to " always ",
                StatusBarIconKeys.mode(StatusBarIconRegistry.MOBILE) to "hidden",
                StatusBarIconKeys.logic(StatusBarIconRegistry.BLUETOOTH) to "custom",
                StatusBarIconKeys.condition(StatusBarIconRegistry.BLUETOOTH) to "connected",
                StatusBarIconKeys.mode(StatusBarIconRegistry.BLUETOOTH) to "hidden",
                StatusBarIconKeys.display(StatusBarIconRegistry.BATTERY) to " hidden ",
                StatusBarIconKeys.alarmWithin(StatusBarIconRegistry.ALARM) to 99,
                StatusBarIconKeys.offsetY(StatusBarIconRegistry.WIFI) to -99f,
                StatusBarIconKeys.gapStart(StatusBarIconRegistry.WIFI) to 99f,
                StatusBarIconKeys.gapEnd(StatusBarIconRegistry.WIFI) to -99f,
                StatusBarIconKeys.scale(StatusBarIconRegistry.WIFI) to 0.1f,
                StatusBarIconKeys.alpha(StatusBarIconRegistry.WIFI) to 2f,
                StatusBarIconKeys.align(StatusBarIconRegistry.WIFI) to "weird",
                StatusBarIconKeys.fontWeight(StatusBarIconRegistry.CLOCK) to 50,
                StatusBarIconKeys.fontSize(StatusBarIconRegistry.WIFI) to 99f,
                StatusBarIconKeys.fontSize(StatusBarIconRegistry.MOBILE_TYPE) to 99f,
                StatusBarIconKeys.speedStyle(StatusBarIconRegistry.NETWORK_SPEED) to "bad",
                StatusBarIconKeys.speedFontSize(StatusBarIconRegistry.NETWORK_SPEED) to 5f,
                StatusBarIconKeys.speedRowGap(StatusBarIconRegistry.NETWORK_SPEED) to -10f,
                StatusBarIconKeys.speedDualArrows(StatusBarIconRegistry.NETWORK_SPEED) to false,
                StatusBarIconKeys.speedShowUnit(StatusBarIconRegistry.NETWORK_SPEED) to false,
                StatusBarIconKeys.speedSlowThreshold(StatusBarIconRegistry.NETWORK_SPEED) to 99_999,
                StatusBarIconKeys.maxNotifications(StatusBarIconRegistry.NOTIFICATIONS) to 0,
                StatusBarIconKeys.subscriptSize(StatusBarIconRegistry.MOBILE_TYPE) to 99f,
                StatusBarIconKeys.subscriptDrop(StatusBarIconRegistry.MOBILE_TYPE) to -3f,
                StatusBarIconKeys.gaRightMargin(StatusBarIconRegistry.MOBILE_TYPE) to 99f,
            ),
        )

        val wifi = StatusBarIconConfigParser.parseComponent(StatusBarIconRegistry.WIFI, source)
        assertEquals("cc_only_show", wifi.display)
        assertEquals(StatusBarIconMode.CC_ONLY_SHOW, wifi.mode)
        assertEquals("cc_only_show", StatusBarIconDisplayPolicy.effectiveDisplay(wifi))
        assertEquals(-24f, wifi.offsetY, 0f)
        assertEquals(32f, wifi.gapStart, 0f)
        assertEquals(-16f, wifi.gapEnd, 0f)
        assertEquals(0.3f, wifi.scale, 0f)
        assertEquals(1f, wifi.alpha, 0f)
        assertEquals("system", wifi.align)
        assertEquals(32f, wifi.fontSize, 0f)

        val clock = StatusBarIconConfigParser.parseComponent(StatusBarIconRegistry.CLOCK, source)
        assertEquals("", clock.display)
        assertEquals(StatusBarIconMode.SYSTEM, clock.mode)
        assertEquals("system", StatusBarIconDisplayPolicy.effectiveDisplay(clock))
        assertEquals(500, clock.fontWeight)

        val mobile = StatusBarIconConfigParser.parseComponent(StatusBarIconRegistry.MOBILE, source)
        assertEquals("always", mobile.display)
        assertEquals(StatusBarIconMode.ALWAYS, mobile.mode)
        assertEquals("always", StatusBarIconDisplayPolicy.effectiveDisplay(mobile))

        val bluetooth = StatusBarIconConfigParser.parseComponent(StatusBarIconRegistry.BLUETOOTH, source)
        assertEquals("", bluetooth.display)
        assertEquals(StatusBarIconLogic.CUSTOM, bluetooth.logic)
        assertEquals(StatusBarIconCondition.CONNECTED, bluetooth.condition)
        assertEquals("condition:connected", StatusBarIconDisplayPolicy.effectiveDisplay(bluetooth))

        val battery = StatusBarIconConfigParser.parseComponent(StatusBarIconRegistry.BATTERY, source)
        assertEquals("hidden", battery.display)
        assertEquals(StatusBarIconMode.HIDDEN, battery.mode)

        val alarm = StatusBarIconConfigParser.parseComponent(StatusBarIconRegistry.ALARM, source)
        assertEquals(72, alarm.alarmWithin)

        val mobileType = StatusBarIconConfigParser.parseComponent(StatusBarIconRegistry.MOBILE_TYPE, source)
        assertEquals(20f, mobileType.fontSize, 0f)
        assertEquals(MobileTypePolicy.MAX_SUBSCRIPT_SIZE, mobileType.subscriptSize, 0f)
        assertEquals(MobileTypePolicy.MIN_SUBSCRIPT_DROP, mobileType.subscriptDrop, 0f)
        assertEquals(MobileTypePolicy.MAX_GA_RIGHT_MARGIN, mobileType.gaRightMargin, 0f)

        val speed = StatusBarIconConfigParser.parseComponent(StatusBarIconRegistry.NETWORK_SPEED, source)
        assertEquals("system", speed.speedStyle)
        assertTrue(speed.fontSizeEnabled)
        assertEquals(5f, speed.speedFontSize, 0f)
        assertEquals(-4f, speed.speedRowGap, 0f)
        assertEquals("none", speed.speedDualArrowStyle)
        assertEquals("none", speed.speedUnitStyle)
        assertEquals(10_240, speed.speedSlowThreshold)

        val notifications = StatusBarIconConfigParser.parseComponent(StatusBarIconRegistry.NOTIFICATIONS, source)
        assertEquals(1, notifications.maxNotifications)
    }

    @Test
    fun explicitNewStyleKeysOverrideLegacyToggles() {
        val source = MapPrefsSource(
            mapOf(
                StatusBarIconKeys.speedDualArrowStyle(StatusBarIconRegistry.NETWORK_SPEED) to "triangle",
                StatusBarIconKeys.speedDualArrows(StatusBarIconRegistry.NETWORK_SPEED) to false,
                StatusBarIconKeys.speedUnitStyle(StatusBarIconRegistry.NETWORK_SPEED) to "k",
                StatusBarIconKeys.speedShowUnit(StatusBarIconRegistry.NETWORK_SPEED) to false,
                StatusBarIconKeys.speedDualArrowPosition(StatusBarIconRegistry.NETWORK_SPEED) to "right",
                StatusBarIconKeys.speedDualArrowStyle(StatusBarIconRegistry.NETWORK_SPEED) to "bad",
            ),
        )
        val config = StatusBarIconConfigParser.parseComponent(StatusBarIconRegistry.NETWORK_SPEED, source)
        assertEquals("none", config.speedDualArrowStyle)
        assertEquals("k", config.speedUnitStyle)
        assertEquals("right", config.speedDualArrowPosition)
    }

    @Test
    fun parseOrderTrimsDropsUnknownAndKeepsValidOrder() {
        val source = MapPrefsSource(
            mapOf(
                StatusBarIconKeys.ORDER to " mobile , unknown, wifi,,mobile_type,mobile ",
            ),
        )
        assertEquals(
            listOf("mobile", "wifi", "mobile_type", "mobile"),
            StatusBarIconConfigParser.parseOrder(source),
        )
        assertEquals(emptyList<String>(), StatusBarIconConfigParser.parseOrder(MapPrefsSource(emptyMap())))
    }

    @Test
    fun readerCachesByRevisionAndRefreshesOnlyOnWatchedPreferenceChanges() = withHookPrefs { fake ->
        val handle = HookPrefs.registerForPrefixes(StatusBarIconKeys.LIVE_PREFIXES) {}
        assertNotNull(handle)
        fake.put("prefs_key_${StatusBarIconKeys.ENABLED}", true)
        fake.put("prefs_key_${StatusBarIconKeys.display(StatusBarIconRegistry.WIFI)}", "hidden")
        fake.notifyChanged("prefs_key_${StatusBarIconKeys.display(StatusBarIconRegistry.WIFI)}")

        val first = StatusBarIconConfigReader.load()
        assertTrue(first.enabled)
        assertEquals("hidden", first.display(StatusBarIconRegistry.WIFI))
        assertSame(first, StatusBarIconConfigReader.load())

        val revisionBefore = HookPrefs.revision()
        fake.put("prefs_key_unrelated_option", true)
        fake.notifyChanged("prefs_key_unrelated_option")
        assertEquals(revisionBefore, HookPrefs.revision())
        assertSame(first, StatusBarIconConfigReader.load())

        fake.put("prefs_key_${StatusBarIconKeys.display(StatusBarIconRegistry.WIFI)}", "always")
        fake.notifyChanged("prefs_key_${StatusBarIconKeys.display(StatusBarIconRegistry.WIFI)}")
        assertTrue(HookPrefs.revision() > revisionBefore)
        val second = StatusBarIconConfigReader.load()
        assertTrue(first !== second)
        assertEquals("always", second.display(StatusBarIconRegistry.WIFI))

        StatusBarIconConfigReader.clearCache()
        val third = StatusBarIconConfigReader.load()
        assertTrue(second !== third)
        assertEquals("always", third.display(StatusBarIconRegistry.WIFI))
        HookPrefs.unregisterListener(handle)
    }

    @Test
    fun readerCacheIsNotInvalidatedByOtherFeatureChangesEvenWithBroadListener() = withHookPrefs { fake ->
        val statusBar = HookPrefs.registerForPrefixes(StatusBarIconKeys.LIVE_PREFIXES) {}
        val broad = HookPrefs.registerListenerHandle {}
        assertNotNull(statusBar)
        assertNotNull(broad)
        fake.put("prefs_key_${StatusBarIconKeys.display(StatusBarIconRegistry.WIFI)}", "always")
        fake.put("prefs_key_${StatusBarIconKeys.ENABLED}", true)
        fake.notifyChanged("prefs_key_${StatusBarIconKeys.display(StatusBarIconRegistry.WIFI)}")
        val first = StatusBarIconConfigReader.load()
        assertEquals("always", first.display(StatusBarIconRegistry.WIFI))

        val globalBefore = HookPrefs.revision()
        fake.put("prefs_key_unrelated_feature", true)
        fake.notifyChanged("prefs_key_unrelated_feature")
        assertTrue(HookPrefs.revision() > globalBefore)
        assertSame(first, StatusBarIconConfigReader.load())

        fake.put("prefs_key_statusbar_mobile_dual_mode", "always")
        fake.notifyChanged("prefs_key_statusbar_mobile_dual_mode")
        assertSame(first, StatusBarIconConfigReader.load())

        fake.put("prefs_key_${StatusBarIconKeys.display(StatusBarIconRegistry.WIFI)}", "hidden")
        fake.notifyChanged("prefs_key_${StatusBarIconKeys.display(StatusBarIconRegistry.WIFI)}")
        val second = StatusBarIconConfigReader.load()
        assertTrue(first !== second)
        assertEquals("hidden", second.display(StatusBarIconRegistry.WIFI))
        HookPrefs.unregisterListener(statusBar)
        HookPrefs.unregisterListener(broad)
    }
}
