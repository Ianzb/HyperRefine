package cn.ianzb.hyperrefine.hook.browser

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/**
 * 小米浏览器（`com.android.browser`）扩展功能的加载入口。
 */
class BrowserEnhancementLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(BrowserEnhancementKeys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != BrowserEnhancementKeys.TARGET_PACKAGE) return
        initHook(
            BrowserUnlockDeveloperOptionsHook(),
            HookPrefs.getBoolean(BrowserEnhancementKeys.UNLOCK_DEVELOPER_OPTIONS, false),
        )
        initHook(
            BrowserEnableStagingHook(),
            HookPrefs.getBoolean(BrowserEnhancementKeys.ENABLE_STAGING, false),
        )
        initHook(
            BrowserDisableUrlBlacklistHook(),
            HookPrefs.getBoolean(BrowserEnhancementKeys.DISABLE_URL_BLACKLIST, false),
        )
        initHook(
            BrowserAdBlockHook(),
            HookPrefs.getBoolean(BrowserEnhancementKeys.AD_BLOCKER, false),
        )
        initHook(
            BrowserBlockDialogHook(),
            HookPrefs.getBoolean(BrowserEnhancementKeys.BLOCK_DIALOG, false),
        )
        initHook(
            BrowserShowSugSwitchHook(),
            HookPrefs.getBoolean(BrowserEnhancementKeys.SHOW_SUG_SWITCH_ENTRY, false),
        )
        initHook(
            BrowserSkipSplashHook(),
            HookPrefs.getBoolean(BrowserEnhancementKeys.SKIP_SPLASH, false),
        )
        initHook(
            BrowserSyncUserAgentMetadataHook(),
            HookPrefs.getBoolean(BrowserEnhancementKeys.SYNC_USER_AGENT_METADATA, false),
        )
        initHook(
            BrowserHideHomepageTopBarHook(),
            HookPrefs.getBoolean(BrowserEnhancementKeys.HIDE_HOMEPAGE_TOP_BAR, false),
        )
        initHook(
            BrowserHideVoiceButtonHook(),
            HookPrefs.getBoolean(BrowserEnhancementKeys.HIDE_VOICE_BUTTON, false),
        )
        initHook(
            BrowserBlockUpdateHook(),
            HookPrefs.getBoolean(BrowserEnhancementKeys.BLOCK_UPDATE, false),
        )
    }
}
