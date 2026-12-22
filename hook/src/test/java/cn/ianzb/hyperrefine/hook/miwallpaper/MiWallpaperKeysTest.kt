package cn.ianzb.hyperrefine.hook.miwallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MiWallpaperKeysTest {

    @Test
    fun keysArePrefixedUniqueAndStable() {
        assertEquals("com.miui.miwallpaper", MiWallpaperKeys.TARGET_PACKAGE)
        assertEquals(listOf(MiWallpaperKeys.UNLOCK_SUPER_WALLPAPER), MiWallpaperKeys.ALL)
        assertTrue(MiWallpaperKeys.ALL.all { it.startsWith("b3_miwallpaper_") })
        assertEquals("b3_miwallpaper_unlock_super_wallpaper", MiWallpaperKeys.UNLOCK_SUPER_WALLPAPER)
    }
}
