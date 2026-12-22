package cn.ianzb.hyperrefine.hook.voiceassist

/**
 * 超级小爱（`com.miui.voiceassist`）扩展功能的配置键。
 *
 * Hook 侧 [cn.ianzb.hyperrefine.hook.base.BaseHook.key] 与 App 侧 `OptionSpec.key` 共用本常量。
 */
object VoiceAssistScreenTranslationKeys {

    /** 超级小爱宿主应用。 */
    const val TARGET_PACKAGE = "com.miui.voiceassist"

    /** 移除屏幕翻译结果中的“AI 生成”水印。 */
    const val REMOVE_SCREEN_TRANSLATION_AI_MARK = "b3_voiceassist_remove_screen_translation_ai_mark"

    /** 解除屏幕翻译的应用黑名单限制。 */
    const val UNLOCK_SCREEN_TRANSLATION_BLACKLIST = "b3_voiceassist_unlock_screen_translation_blacklist"
}
