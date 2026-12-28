package cn.ianzb.hyperrefine.hook.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthKeysTest {

    @Test
    fun keysUseHealthPrefixAndAreUnique() {
        assertEquals("com.mi.health", HealthKeys.TARGET_PACKAGE)
        assertEquals("b3_health_disable_splash_ad", HealthKeys.DISABLE_SPLASH_AD)
        assertEquals("b3_health_focus_notify_all_apps", HealthKeys.FOCUS_NOTIFY_ALL_APPS)
        assertEquals("b3_health_remove_watch_face_trial", HealthKeys.REMOVE_WATCH_FACE_TRIAL)
        assertEquals(
            listOf(
                HealthKeys.DISABLE_SPLASH_AD,
                HealthKeys.FOCUS_NOTIFY_ALL_APPS,
                HealthKeys.REMOVE_WATCH_FACE_TRIAL,
            ),
            HealthKeys.ALL,
        )
        assertTrue(HealthKeys.ALL.all { it.startsWith(HealthKeys.PREFIX) })
        assertEquals(HealthKeys.ALL.size, HealthKeys.ALL.toSet().size)
    }
}
