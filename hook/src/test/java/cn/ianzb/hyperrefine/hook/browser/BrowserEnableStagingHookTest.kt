package cn.ianzb.hyperrefine.hook.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class BrowserEnableStagingHookTest {

    @Test
    fun keyAndTargetPackageMatchApprovedItem() {
        assertEquals("b3_browser_enable_staging", BrowserEnhancementKeys.ENABLE_STAGING)
        assertEquals("com.android.browser", BrowserEnhancementKeys.TARGET_PACKAGE)
        assertEquals(BrowserEnhancementKeys.ENABLE_STAGING, BrowserEnableStagingHook().key)
    }

    @Test
    fun promotesOnlyDefaultProductionEnvironmentWhenEnabled() {
        assertEquals("1", BrowserEnableStagingHook.resolveEnvironmentFlag("0", true))
        assertEquals("1", BrowserEnableStagingHook.resolveEnvironmentFlag(null, true))
        assertEquals("1", BrowserEnableStagingHook.resolveEnvironmentFlag("", true))
    }

    @Test
    fun preservesExplicitEnvironmentValuesWhenEnabled() {
        assertEquals("1", BrowserEnableStagingHook.resolveEnvironmentFlag("1", true))
        assertEquals("2", BrowserEnableStagingHook.resolveEnvironmentFlag("2", true))
        assertEquals("3", BrowserEnableStagingHook.resolveEnvironmentFlag("3", true))
        assertEquals("4", BrowserEnableStagingHook.resolveEnvironmentFlag("4", true))
    }

    @Test
    fun leavesOriginalValueWhenDisabled() {
        assertEquals("0", BrowserEnableStagingHook.resolveEnvironmentFlag("0", false))
        assertEquals("2", BrowserEnableStagingHook.resolveEnvironmentFlag("2", false))
        assertNull(BrowserEnableStagingHook.resolveEnvironmentFlag(null, false))
    }

    @Test
    fun acceptsPublicStaticStringNoArgGetter() {
        val method = FakeEnvironment::class.java.getDeclaredMethod("flag")
        BrowserEnableStagingHook.verifyEnvironmentGetter(method)
    }

    @Test
    fun rejectsInvalidGetterShapes() {
        val fake = FakeEnvironment::class.java
        assertThrows(IllegalArgumentException::class.java) {
            BrowserEnableStagingHook.verifyEnvironmentGetter(fake.getDeclaredMethod("instanceFlag"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BrowserEnableStagingHook.verifyEnvironmentGetter(fake.getDeclaredMethod("withParam", String::class.java))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BrowserEnableStagingHook.verifyEnvironmentGetter(fake.getDeclaredMethod("intFlag"))
        }
    }

    private class FakeEnvironment {
        fun instanceFlag(): String = "0"

        companion object {
            @JvmStatic
            fun flag(): String = "0"

            @JvmStatic
            fun withParam(key: String): String = key

            @JvmStatic
            fun intFlag(): Int = 0
        }
    }
}
