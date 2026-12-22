package cn.ianzb.hyperrefine.hook.assistant

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/**
 * 负一屏（`com.miui.personalassistant`）B3 扩展功能的加载入口。
 */
class AssistantB3Load : BaseLoad() {

    override val targetPackages: List<String> = listOf(AssistantB3Keys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != AssistantB3Keys.TARGET_PACKAGE) return
        initHook(
            AssistantB3WidgetLimitHook(),
            HookPrefs.getBoolean(AssistantB3Keys.UNLOCK_WIDGET_LIMIT, false),
        )
    }
}
