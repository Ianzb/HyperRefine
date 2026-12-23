package cn.ianzb.hyperrefine.hook.contentextension

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/** 内容扩展目标 Load。 */
class ContentExtensionLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(ContentExtensionKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != ContentExtensionKeys.TARGET_PACKAGE) return
        initHook(
            DoublePressHook(),
            HookPrefs.getBoolean(ContentExtensionKeys.DOUBLE_PRESS, false),
        )
        initHook(PortalFreeformJumpHook(), true)
    }
}
