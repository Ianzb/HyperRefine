package cn.ianzb.hyperrefine.hook.downloadsui

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class DownloadsUiLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(DownloadsUiKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            AlwaysShowFullLinkHook(),
            HookPrefs.getBoolean(DownloadsUiKeys.SHOW_FULL_LINK, false),
        )
        initHook(
            HideXlHook(),
            HookPrefs.getBoolean(DownloadsUiKeys.HIDE_XL, false),
        )
    }
}
