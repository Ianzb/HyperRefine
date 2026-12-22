package cn.ianzb.hyperrefine.hook.xmsf

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/** 小米服务框架进程 hook 注册入口。 */
class XmsfLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(XmsfKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            XmsfUnlockFocusAuthHook(),
            HookPrefs.getBoolean(XmsfKeys.UNLOCK_FOCUS_AUTH_WHITELIST, false),
        )
    }
}
