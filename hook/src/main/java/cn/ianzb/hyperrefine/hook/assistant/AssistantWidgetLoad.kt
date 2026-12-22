package cn.ianzb.hyperrefine.hook.assistant

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/**
 * 负一屏（`com.miui.personalassistant`）扩展功能的加载入口。
 */
class AssistantWidgetLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(AssistantWidgetKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != AssistantWidgetKeys.TARGET_PACKAGE) return
        initHook(
            AssistantWidgetLimitHook(),
            HookPrefs.getBoolean(AssistantWidgetKeys.UNLOCK_WIDGET_LIMIT, false),
        )
    }
}
