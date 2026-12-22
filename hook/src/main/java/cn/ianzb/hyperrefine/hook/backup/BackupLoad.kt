package cn.ianzb.hyperrefine.hook.backup

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class BackupLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(BackupKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            UnlockBrokenScreenBackupHook(),
            HookPrefs.getBoolean(BackupKeys.UNLOCK_BROKEN_SCREEN_BACKUP, false),
        )
    }
}
