package cn.ianzb.hyperrefine.hook.browser

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

/**
 * 小米浏览器（`com.android.browser`）B3 扩展功能的加载入口。
 */
class BrowserB3Load : BaseLoad() {

    override val targetPackages: List<String> = listOf(BrowserB3Keys.TARGET_PACKAGE)

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != BrowserB3Keys.TARGET_PACKAGE) return
        initHook(
            BrowserB3UnlockDeveloperOptionsHook(),
            HookPrefs.getBoolean(BrowserB3Keys.UNLOCK_DEVELOPER_OPTIONS, false),
        )
        initHook(
            BrowserB3EnableStagingHook(),
            HookPrefs.getBoolean(BrowserB3Keys.ENABLE_STAGING, false),
        )
        initHook(
            BrowserB3DisableUrlBlacklistHook(),
            HookPrefs.getBoolean(BrowserB3Keys.DISABLE_URL_BLACKLIST, false),
        )
    }
}
