package cn.ianzb.hyperrefine.hook.miwallpaper

object SuperWallpaperPolicy {
    /** 仅在设备已安装至少一个超级壁纸服务组件时解锁，避免暴露空入口。 */
    fun shouldUnlock(installedServiceCount: Int): Boolean = installedServiceCount > 0
}
