package cn.ianzb.hyperrefine.hook.passwords

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/** 密码管理进程 hook 注册入口。 */
class PasswordsLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(PasswordsKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            PasswordsTotpSyncHook(),
            HookPrefs.getBoolean(PasswordsKeys.TOTP_SYNC, false),
        )
    }
}
