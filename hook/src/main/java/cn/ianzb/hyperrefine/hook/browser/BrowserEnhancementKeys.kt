package cn.ianzb.hyperrefine.hook.browser

/**
 * 小米浏览器（`com.android.browser`）扩展功能的配置键。
 *
 * Hook 侧 [cn.ianzb.hyperrefine.hook.base.BaseHook.key] 与 App 侧 `OptionSpec.key` 共用本常量。
 */
object BrowserEnhancementKeys {

    /** 浏览器宿主应用。 */
    const val TARGET_PACKAGE = "com.android.browser"

    /** 解锁开发者选项：让开发者选项入口可见，并允许调试相关判定通过。 */
    const val UNLOCK_DEVELOPER_OPTIONS = "b3_browser_unlock_developer_options"

    /** 启用预发环境：把默认生产环境切换到预发环境。 */
    const val ENABLE_STAGING = "b3_browser_enable_staging"

    /** 禁用网址黑名单：不向 WebView 提供云端下发的网址黑名单规则文件。 */
    const val DISABLE_URL_BLACKLIST = "b3_browser_disable_url_blacklist"

    const val AD_BLOCKER = "b3_browser_ad_blocker"
    const val SKIP_SPLASH = "b3_browser_skip_splash"
    const val SYNC_USER_AGENT_METADATA = "b3_browser_sync_user_agent_metadata"
    const val SHOW_SUG_SWITCH_ENTRY = "b3_browser_show_sug_switch_entry"
    const val HIDE_HOMEPAGE_TOP_BAR = "b3_browser_hide_homepage_top_bar"
    const val HIDE_VOICE_BUTTON = "b3_browser_hide_voice_button"
    const val BLOCK_DIALOG = "b3_browser_block_dialog"
    const val BLOCK_UPDATE = "b3_browser_block_update"
}
