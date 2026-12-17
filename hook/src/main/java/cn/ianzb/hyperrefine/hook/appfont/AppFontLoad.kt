package cn.ianzb.hyperrefine.hook.appfont

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.HookEntryRegistry
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

/**
 * 按应用字体大小 / 字重的全局 Load。
 *
 * 仅当目标包在 `app_font_configs` 中存在配置且不为默认值时安装对应 Hook；
 * 大小与字重各自独立安装，恢复默认不安装任何 Hook。
 */
class AppFontLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(HookEntryRegistry.GLOBAL)

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.isSystemServer) return
        val packageName = target.packageName
        if (packageName.isBlank() || packageName in AppFontKeys.EXCLUDED_PACKAGES) return
        val raw = HookPrefs.getString(AppFontKeys.CONFIGS, null) ?: return
        val entry = AppFontConfig.entryFor(raw, packageName) ?: return
        if (AppFontConfig.isDefault(entry)) return

        if (entry.scale != AppFontKeys.DEFAULT_SCALE) {
            initHook(AppFontScaleHook(entry.scale), true)
        }
        if (entry.weight != AppFontKeys.DEFAULT_WEIGHT) {
            initHook(AppFontWeightHook(entry.weight), true)
        }
        HookHelper.log("AppFontLoad: $packageName scale=${entry.scale} weight=${entry.weight}")
    }
}
