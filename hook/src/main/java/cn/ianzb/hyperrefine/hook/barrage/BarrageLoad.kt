package cn.ianzb.hyperrefine.hook.barrage

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class BarrageLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(BarrageKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            AnyBarrageHook(),
            HookPrefs.getBoolean(BarrageKeys.ALLOW_ALL_APPS, false),
        )
        initHook(
            GlobalBarrageHook(),
            HookPrefs.getBoolean(BarrageKeys.GLOBAL_ENABLE, false),
        )
        initHook(
            BarrageNotTouchableHook(),
            HookPrefs.getBoolean(BarrageKeys.NOT_TOUCHABLE, false),
        )
        val customLength = HookPrefs.getIntFlexible(
            BarrageKeys.CUSTOM_LENGTH,
            BarrageKeys.DEFAULT_LENGTH,
        )
        initHook(
            CustomBarrageLengthHook(customLength),
            BarragePolicy.isCustomLengthEnabled(customLength),
        )
    }
}
