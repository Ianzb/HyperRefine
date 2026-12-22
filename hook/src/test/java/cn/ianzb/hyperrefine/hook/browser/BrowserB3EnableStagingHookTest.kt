package cn.ianzb.hyperrefine.hook.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class BrowserB3EnableStagingHookTest {

    @Test
    fun keyAndTargetPackageMatchApprovedItem() {
        assertEquals("b3_browser_enable_staging", BrowserB3Keys.ENABLE_STAGING)
        assertEquals("com.android.browser", BrowserB3Keys.TARGET_PACKAGE)
        assertEquals(BrowserB3Keys.ENABLE_STAGING, BrowserB3EnableStagingHook().key)
    }

    @Test
    fun promotesOnlyDefaultProductionEnvironmentWhenEnabled() {
        assertEquals("1", BrowserB3EnableStagingHook.resolveEnvironmentFlag("0", true))
        assertEquals("1", BrowserB3EnableStagingHook.resolveEnvironmentFlag(null, true))
        assertEquals("1", BrowserB3EnableStagingHook.resolveEnvironmentFlag("", true))
    }

    @Test
    fun preservesExplicitEnvironmentValuesWhenEnabled() {
        assertEquals("1", BrowserB3EnableStagingHook.resolveEnvironmentFlag("1", true))
        assertEquals("2", BrowserB3EnableStagingHook.resolveEnvironmentFlag("2", true))
        assertEquals("3", BrowserB3EnableStagingHook.resolveEnvironmentFlag("3", true))
        assertEquals("4", BrowserB3EnableStagingHook.resolveEnvironmentFlag("4", true))
    }

    @Test
    fun leavesOriginalValueWhenDisabled() {
        assertEquals("0", BrowserB3EnableStagingHook.resolveEnvironmentFlag("0", false))
        assertEquals("2", BrowserB3EnableStagingHook.resolveEnvironmentFlag("2", false))
        assertNull(BrowserB3EnableStagingHook.resolveEnvironmentFlag(null, false))
    }

    @Test
    fun acceptsPublicStaticStringNoArgGetter() {
        val method = FakeEnvironment::class.java.getDeclaredMethod("flag")
        BrowserB3EnableStagingHook.verifyEnvironmentGetter(method)
    }

    @Test
    fun rejectsInvalidGetterShapes() {
        val fake = FakeEnvironment::class.java
        assertThrows(IllegalArgumentException::class.java) {
            BrowserB3EnableStagingHook.verifyEnvironmentGetter(fake.getDeclaredMethod("instanceFlag"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BrowserB3EnableStagingHook.verifyEnvironmentGetter(fake.getDeclaredMethod("withParam", String::class.java))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BrowserB3EnableStagingHook.verifyEnvironmentGetter(fake.getDeclaredMethod("intFlag"))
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
