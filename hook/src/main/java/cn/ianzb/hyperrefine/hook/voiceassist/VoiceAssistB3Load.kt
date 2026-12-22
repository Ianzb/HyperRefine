package cn.ianzb.hyperrefine.hook.voiceassist

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/**
 * 超级小爱（`com.miui.voiceassist`）B3 扩展功能的加载入口。
 */
class VoiceAssistB3Load : BaseLoad() {

    override val targetPackages: List<String> = listOf(VoiceAssistB3Keys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != VoiceAssistB3Keys.TARGET_PACKAGE) return
        initHook(
            VoiceAssistB3RemoveScreenTranslationAiMarkHook(),
            HookPrefs.getBoolean(VoiceAssistB3Keys.REMOVE_SCREEN_TRANSLATION_AI_MARK, false),
        )
        initHook(
            VoiceAssistB3UnlockScreenTranslationBlacklistHook(),
            HookPrefs.getBoolean(VoiceAssistB3Keys.UNLOCK_SCREEN_TRANSLATION_BLACKLIST, false),
        )
    }
}
