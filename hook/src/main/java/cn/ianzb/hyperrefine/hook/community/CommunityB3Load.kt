package cn.ianzb.hyperrefine.hook.community

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/**
 * 小米社区 B3 扩展功能的加载入口。
 */
class CommunityB3Load : BaseLoad() {

    override val targetPackages: List<String> = listOf(CommunityKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != CommunityKeys.TARGET_PACKAGE) return
        val enabled = CommunitySpoofPolicy.hasAnyOverride(
            HookPrefs.getString(CommunityKeys.SPOOF_MODEL, ""),
            HookPrefs.getString(CommunityKeys.SPOOF_DEVICE, ""),
            HookPrefs.getString(CommunityKeys.SPOOF_MANUFACTURER, ""),
        )
        initHook(CommunitySpoofHook(), enabled)
    }
}
