package cn.ianzb.hyperrefine.hook.fido

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/** 通行密钥服务进程 hook 注册入口。 */
class FidoLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(FidoKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            FidoUnlockPasskeysHook(),
            HookPrefs.getBoolean(FidoKeys.UNLOCK_PASSKEYS, false),
        )
    }
}
