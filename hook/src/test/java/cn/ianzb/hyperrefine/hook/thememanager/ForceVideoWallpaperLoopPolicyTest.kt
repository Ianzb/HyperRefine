package cn.ianzb.hyperrefine.hook.thememanager

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForceVideoWallpaperLoopPolicyTest {

    @Test
    fun forcesLoopOnlyForNonEmptyVideoPath() {
        assertTrue(ForceVideoWallpaperLoopPolicy.shouldForceLoop("clip_&_demo.mp4"))
        assertTrue(ForceVideoWallpaperLoopPolicy.shouldForceLoop("plain.mp4"))
        assertFalse(ForceVideoWallpaperLoopPolicy.shouldForceLoop(null))
        assertFalse(ForceVideoWallpaperLoopPolicy.shouldForceLoop(""))
        assertFalse(ForceVideoWallpaperLoopPolicy.shouldForceLoop(Unit))
        assertFalse(ForceVideoWallpaperLoopPolicy.shouldForceLoop(123))
    }
}
