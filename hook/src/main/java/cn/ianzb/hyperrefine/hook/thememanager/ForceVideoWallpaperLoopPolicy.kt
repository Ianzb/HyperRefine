package cn.ianzb.hyperrefine.hook.thememanager

object ForceVideoWallpaperLoopPolicy {
    fun shouldForceLoop(videoPath: Any?): Boolean = videoPath is String && videoPath.isNotEmpty()
}
