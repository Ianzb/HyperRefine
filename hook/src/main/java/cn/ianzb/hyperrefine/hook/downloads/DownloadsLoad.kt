package cn.ianzb.hyperrefine.hook.downloads

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class DownloadsLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(DownloadsKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            BlockXlDownloadHook(),
            HookPrefs.getBoolean(DownloadsKeys.BLOCK_XL_DOWNLOAD, false),
        )
    }
}
