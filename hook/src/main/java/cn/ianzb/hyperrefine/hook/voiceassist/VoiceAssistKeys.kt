package cn.ianzb.hyperrefine.hook.voiceassist

/** 超级小爱（`com.miui.voiceassist`）功能配置键。 */
object VoiceAssistKeys {

    /** 目标包：超级小爱。 */
    const val PKG_VOICE_ASSIST = "com.miui.voiceassist"

    /** 识屏开启动画圆角适配。 */
    const val SR_ANIMATION_RADIUS = ScreenRecognitionRadiusHook.KEY

    /** 长按底部小白条打开超级小爱灵感球（替代原生长按识屏）。 */
    const val LONG_PRESS_HOME_INTENT_BALL = "voice_assist_long_press_home_intent_ball"

    /** 双击底部小白条打开聊天时，补上与长按电源键相同的满血光效。 */
    const val DOUBLE_CLICK_CHAT_FULL_EFFECT = "voice_assist_double_click_chat_full_effect"

    /** 识屏搜索改用浏览器。 */
    const val BROWSER_SEARCH = "voice_assist_browser_search"

    /** 识屏搜索使用的搜索引擎。 */
    const val BROWSER_SEARCH_ENGINE = "voice_assist_browser_search_engine"

    /** 识屏搜索自定义地址。 */
    const val BROWSER_SEARCH_CUSTOM_URL = "voice_assist_browser_search_custom_url"

    /** 将 AIVS 蓝牙 SDK 在存储根目录生成的文件夹重定向到 MIUI/AIVS。 */
    const val AIVS_REDIRECT = "voice_assist_aivs_redirect"
}
