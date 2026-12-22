package cn.ianzb.hyperrefine.hook.aod

import cn.ianzb.hyperrefine.hook.miwallpaper.MiWallpaperKeys
import cn.ianzb.hyperrefine.hook.thememanager.ThemeManagerKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AodKeysTest {

    @Test
    fun keysArePrefixedAndGloballyUnique() {
        assertEquals("com.miui.aod", AodKeys.TARGET_PACKAGE)
        assertEquals(listOf(AodKeys.UNLOCK_AI_WALLPAPER), AodKeys.ALL)
        assertTrue(AodKeys.ALL.all { it.startsWith("b3_aod_") })
        assertEquals("b3_aod_unlock_ai_wallpaper", AodKeys.UNLOCK_AI_WALLPAPER)

        val all = ThemeManagerKeys.ALL + MiWallpaperKeys.ALL + AodKeys.ALL
        assertEquals(all.size, all.toSet().size)
        assertTrue(ThemeManagerKeys.ALL.all { it.startsWith(ThemeManagerKeys.PREFIX) })
        assertTrue(MiWallpaperKeys.ALL.all { it.startsWith(MiWallpaperKeys.PREFIX) })
        assertTrue(AodKeys.ALL.all { it.startsWith(AodKeys.PREFIX) })
    }
}
