package cn.ianzb.hyperrefine.hook.fileexplorer

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class FileExplorerLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(FileExplorerKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        val selectable = HookPrefs.getBoolean(FileExplorerKeys.NAME_SELECTABLE, false)
        val singleLine = HookPrefs.getBoolean(FileExplorerKeys.NAME_SINGLE_LINE, false)
        if (selectable || singleLine) {
            initHook(SelectFileNameHook(selectable, singleLine), true)
        }
    }
}
