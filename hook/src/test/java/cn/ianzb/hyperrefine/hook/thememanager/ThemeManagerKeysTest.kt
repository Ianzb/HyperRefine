package cn.ianzb.hyperrefine.hook.thememanager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeManagerKeysTest {

    @Test
    fun keysArePrefixedUniqueAndStable() {
        assertEquals("com.android.thememanager", ThemeManagerKeys.TARGET_PACKAGE)
        assertEquals(5, ThemeManagerKeys.ALL.size)
        assertEquals(ThemeManagerKeys.ALL.size, ThemeManagerKeys.ALL.toSet().size)
        assertTrue(ThemeManagerKeys.ALL.all { it.startsWith("b3_thememanager_") })
        assertEquals("b3_thememanager_disable_ads", ThemeManagerKeys.DISABLE_ADS)
        assertEquals("b3_thememanager_allow_download_more", ThemeManagerKeys.ALLOW_DOWNLOAD_MORE)
        assertEquals("b3_thememanager_unlock_ai_wallpaper", ThemeManagerKeys.UNLOCK_AI_WALLPAPER)
        assertEquals(
            "b3_thememanager_force_video_wallpaper_loop",
            ThemeManagerKeys.FORCE_VIDEO_WALLPAPER_LOOP,
        )
        assertEquals("b3_thememanager_skip_splash", ThemeManagerKeys.SKIP_SPLASH)
    }
}
