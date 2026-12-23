package cn.ianzb.hyperrefine.hook.systemui.controlcenter

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/**
 * 控制中心主进程磁贴功能（同步挂载在 SystemUI 主 ClassLoader，UI `showStatus=true`）。
 */
class ControlCenterTileExtraLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(ControlCenterExtraKeys.TARGET)

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.processName != target.packageName) return
        initHook(
            GmsTileHook(),
            HookPrefs.getBoolean(ControlCenterExtraKeys.GMS_TILE, false),
        )
        initHook(
            StockTilesCompleteHook(),
            HookPrefs.getBoolean(ControlCenterExtraKeys.STOCK_TILES_COMPLETE, false),
        )
        initHook(
            ExtraDimIconFixHook(),
            HookPrefs.getBoolean(ControlCenterExtraKeys.EXTRA_DIM_ICON_FIX, false),
        )
    }
}
