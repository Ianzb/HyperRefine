package cn.ianzb.hyperrefine.hook.securitycenter

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/**
 * 手机管家设置页晕车缓解入口解锁 Load（仅手机管家侧；控制中心磁贴侧见 `systemui.plugin`）。
 * 主进程同步 DexKit 解析挂载，UI `showStatus=true`。
 */
class CarSicknessSettingsExtraLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(SecurityCenterExtraKeys.TARGET)

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.processName != target.packageName) return
        initHook(
            CarSicknessSettingsUnlockHook(),
            HookPrefs.getBoolean(SecurityCenterExtraKeys.CAR_SICKNESS_SETTINGS, false),
        )
    }
}
