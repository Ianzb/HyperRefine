package cn.ianzb.hyperrefine.hook.incallui

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

class InCallLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(InCallKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(
            HideVideoCrbtHook(),
            HookPrefs.getBoolean(InCallKeys.HIDE_VIDEO_CRBT, false),
        )
        initHook(
            AnswerInHeadUpHook(),
            HookPrefs.getBoolean(InCallKeys.ANSWER_IN_HEAD_UP, false),
        )
    }
}
