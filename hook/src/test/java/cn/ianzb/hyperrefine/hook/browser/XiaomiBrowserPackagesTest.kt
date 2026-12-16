package cn.ianzb.hyperrefine.hook.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XiaomiBrowserPackagesTest {

    @Test
    fun fakeInstalledBroadXiaomiRuleExcludesOnlyXiaomiAccount() {
        assertTrue(XiaomiBrowserPackages.isXiaomiSystemApp("com.xiaomi.account"))
        assertFalse(XiaomiBrowserPackages.isFakeInstalledTarget("com.xiaomi.account"))
        assertTrue(XiaomiBrowserPackages.isFakeInstalledTarget("com.miui.securitycenter"))
        assertTrue(XiaomiBrowserPackages.isFakeInstalledTarget("com.xiaomi.smarthome"))
        assertTrue(XiaomiBrowserPackages.isFakeInstalledTarget("com.milink.service"))
        assertFalse(XiaomiBrowserPackages.isFakeInstalledTarget("com.example.browser"))
        assertFalse(XiaomiBrowserPackages.isFakeInstalledTarget(null))
    }

    @Test
    fun pendingIntentTargetsUseExplicitXiaomiSystemApps() {
        assertTrue(XiaomiBrowserPackages.XIAOMI_SYSTEM_APPS.contains(BrowserKeys.PKG_MISHARE))
        assertFalse(XiaomiBrowserPackages.XIAOMI_SYSTEM_APPS.contains("com.xiaomi.account"))
    }
}
