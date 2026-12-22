package cn.ianzb.hyperrefine.hook.miwallpaper

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SuperWallpaperPolicyTest {

    @Test
    fun unlocksOnlyWhenSuperWallpaperServiceIsInstalled() {
        assertFalse(SuperWallpaperPolicy.shouldUnlock(0))
        assertFalse(SuperWallpaperPolicy.shouldUnlock(-1))
        assertTrue(SuperWallpaperPolicy.shouldUnlock(1))
        assertTrue(SuperWallpaperPolicy.shouldUnlock(3))
    }
}
