package cn.ianzb.hyperrefine.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardRecommendedAppsTest {
    @Test
    fun labelNormalizationIgnoresCaseSpacesAndPunctuation() {
        assertEquals("anydeskremotedesktop", KeyboardRecommendedApps.normalizeLabel("AnyDesk Remote Desktop"))
        assertEquals("网易uu远程", KeyboardRecommendedApps.normalizeLabel(" 网易UU远程 "))
    }

    @Test
    fun labelAliasesMatchInstalledRemoteAndStreamingApps() {
        assertTrue(KeyboardRecommendedApps.matchesLabel("Steam Link"))
        assertTrue(KeyboardRecommendedApps.matchesLabel("网易UU远程"))
        assertTrue(KeyboardRecommendedApps.matchesLabel("AnyDesk Remote Desktop"))
        assertTrue(KeyboardRecommendedApps.matchesLabel("Moonlight Game Streaming"))
        assertTrue(KeyboardRecommendedApps.matchesLabel("Chrome Remote Desktop"))
        assertTrue(KeyboardRecommendedApps.matchesLabel("RayLink远程控制"))
        assertTrue(KeyboardRecommendedApps.matchesLabel("ToDesk"))
        assertFalse(KeyboardRecommendedApps.matchesLabel(""))
        assertFalse(KeyboardRecommendedApps.matchesLabel("   "))
        assertFalse(KeyboardRecommendedApps.matchesLabel("Unrelated Notes"))
    }

    @Test
    fun recommendedCatalogKeepsOriginalPackages() {
        val packages = KeyboardRecommendedApps.recommendedPackages()
        assertTrue(packages.contains("com.valvesoftware.steamlink"))
        assertTrue(packages.contains("com.netease.uuremote"))
        assertTrue(packages.contains("youqu.android.todesk"))
        assertTrue(packages.contains("com.oray.sunlogin"))
        assertTrue(packages.contains("com.microsoft.rdc.androidx"))
        assertTrue(packages.contains("com.limelight"))
        assertTrue(packages.contains("com.carriez.flutter_hbb"))
        assertTrue(packages.all { it.isNotBlank() && it.contains('.') })
    }
}
