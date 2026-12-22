package cn.ianzb.hyperrefine.hook.aod

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class AodLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(AodKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            UnlockAiWallpaperHook(),
            HookPrefs.getBoolean(AodKeys.UNLOCK_AI_WALLPAPER, false),
        )
    }
}
