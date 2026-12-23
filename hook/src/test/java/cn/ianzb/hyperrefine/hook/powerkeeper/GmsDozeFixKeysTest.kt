package cn.ianzb.hyperrefine.hook.powerkeeper

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GmsDozeFixKeysTest {

    private fun withPrefs(entries: Map<String, Any?>, block: () -> Unit) {
        val field = HookPrefsField()
        val proxy = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getBoolean" -> {
                    val key = args?.get(0) as String
                    if (entries.containsKey(key)) entries[key] as Boolean else args[1] as Boolean
                }
                "contains" -> entries.containsKey(args?.get(0) as String)
                else -> null
            }
        } as SharedPreferences
        val previous = field.get()
        try {
            field.set(proxy)
            block()
        } finally {
            field.set(previous)
        }
    }

    private class HookPrefsField {
        private val f = Class.forName("cn.ianzb.hyperrefine.hook.prefs.HookPrefs")
            .getDeclaredField("prefs")
            .apply { isAccessible = true }

        fun get(): Any? = f.get(null)
        fun set(value: Any?) = f.set(null, value)
    }

    @Test
    fun masterOffKeepsBothDisabledEvenWithDefaultTrueSubSwitches() = withPrefs(
        mapOf(
            "prefs_key_${GmsDozeFixKeys.SERVER}" to true,
            "prefs_key_${GmsDozeFixKeys.POWERKEEPER}" to true,
        ),
    ) {
        assertFalse(GmsDozeFixKeys.isServerEnabled())
        assertFalse(GmsDozeFixKeys.isPowerKeeperEnabled())
    }

    @Test
    fun masterOnDefaultsUnpersistedSubSwitchesToTrueMatchingOptionSpec() = withPrefs(
        mapOf("prefs_key_${GmsDozeFixKeys.MASTER}" to true),
    ) {
        assertTrue(GmsDozeFixKeys.isServerEnabled())
        assertTrue(GmsDozeFixKeys.isPowerKeeperEnabled())
    }

    @Test
    fun explicitSubSwitchOffOverridesDefaultTrueIndependently() = withPrefs(
        mapOf(
            "prefs_key_${GmsDozeFixKeys.MASTER}" to true,
            "prefs_key_${GmsDozeFixKeys.SERVER}" to false,
        ),
    ) {
        assertFalse(GmsDozeFixKeys.isServerEnabled())
        assertTrue(GmsDozeFixKeys.isPowerKeeperEnabled())
    }
}
