package cn.ianzb.hyperrefine.hook.huanji

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class HuanjiLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(HuanjiKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            AllowMoveAllAppsHook(),
            HookPrefs.getBoolean(HuanjiKeys.ALLOW_MOVE_ALL_APPS, false),
        )
    }
}
