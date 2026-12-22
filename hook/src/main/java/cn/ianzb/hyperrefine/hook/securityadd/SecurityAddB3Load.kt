package cn.ianzb.hyperrefine.hook.securityadd

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/**
 * 游戏服务 B3 扩展功能的加载入口。
 */
class SecurityAddB3Load : BaseLoad() {

    override val targetPackages: List<String> = listOf(SecurityAddKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != SecurityAddKeys.TARGET_PACKAGE) return
        initHook(
            DisableGameAdsHook(),
            HookPrefs.getBoolean(SecurityAddKeys.DISABLE_GAME_ADS, false),
        )
    }
}
