package cn.ianzb.hyperrefine.hook.voiceassist

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/**
 * 超级小爱（`com.miui.voiceassist`）扩展功能的加载入口。
 */
class VoiceAssistScreenTranslationLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(VoiceAssistScreenTranslationKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != VoiceAssistScreenTranslationKeys.TARGET_PACKAGE) return
        initHook(
            VoiceAssistRemoveScreenTranslationAiMarkHook(),
            HookPrefs.getBoolean(VoiceAssistScreenTranslationKeys.REMOVE_SCREEN_TRANSLATION_AI_MARK, false),
        )
        initHook(
            VoiceAssistUnlockScreenTranslationBlacklistHook(),
            HookPrefs.getBoolean(VoiceAssistScreenTranslationKeys.UNLOCK_SCREEN_TRANSLATION_BLACKLIST, false),
        )
    }
}
