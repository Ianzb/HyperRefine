package cn.ianzb.hyperrefine.hook.miwallpaper

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class MiWallpaperLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(MiWallpaperKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            UnlockSuperWallpaperHook(),
            HookPrefs.getBoolean(MiWallpaperKeys.UNLOCK_SUPER_WALLPAPER, false),
        )
    }
}
