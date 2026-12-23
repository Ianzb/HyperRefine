package cn.ianzb.hyperrefine.hook.systemui.freeform

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/**
 * 小窗装饰相关开关入口（`com.android.systemui` 主进程，`wm-shell` 由 SystemUI `<uses-library>` 提供，
 * 同步挂载，UI `showStatus=true`）。三个子开关各自独立 `BaseHook`，锚点解析失败互不影响。
 */
class FreeformUiExtraLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(FreeformExtraKeys.TARGET)

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.processName != target.packageName) return
        initHook(
            FreeformDotHideHook(),
            HookPrefs.getBoolean(FreeformExtraKeys.DOT_HIDE, false),
        )
        initHook(
            FreeformDotDisableHook(),
            HookPrefs.getBoolean(FreeformExtraKeys.DOT_DISABLE, false),
        )
        initHook(
            FreeformBottomBarHideHook(),
            HookPrefs.getBoolean(FreeformExtraKeys.BOTTOM_BAR_HIDE, false),
        )
    }
}
