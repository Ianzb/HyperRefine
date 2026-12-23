package cn.ianzb.hyperrefine.ui.screen.features

import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogHomePolicyTest {

    @Test
    fun hideUninstalledOnlyHidesLoadedUnavailableEntries() {
        assertTrue(shouldShowHomeEntry(entryAvailable = true, loading = false, hideUninstalled = true))
        assertTrue(shouldShowHomeEntry(entryAvailable = false, loading = true, hideUninstalled = true))
        assertFalse(shouldShowHomeEntry(entryAvailable = false, loading = false, hideUninstalled = true))
        assertTrue(shouldShowHomeEntry(entryAvailable = false, loading = false, hideUninstalled = false))
    }

    @Test
    fun summaryPrioritizesAnomaliesAndUsesCustomSubtitleWhenHealthy() {
        fun summary(
            loading: Boolean = false,
            hostInstalled: Boolean = true,
            entryAvailable: Boolean = true,
            scopeMissing: Boolean = false,
            featureCount: Int = 5,
            custom: String? = "包管理、窗口、权限与系统行为",
        ) = resolveHomeEntrySummary(
            loading = loading,
            hostInstalled = hostInstalled,
            entryAvailable = entryAvailable,
            scopeMissing = scopeMissing,
            featureCount = featureCount,
            summaryText = custom,
            checkingText = "正在检查",
            installedText = "已安装",
            partialText = "部分功能可用",
            notInstalledText = "未安装",
            scopeMissingText = "必要作用域未勾选",
            featureCountText = "$featureCount 项功能",
        )

        assertEquals("正在检查", summary(loading = true))
        assertEquals("未安装 · 5 项功能", summary(hostInstalled = false, entryAvailable = false))
        assertEquals("部分功能可用 · 5 项功能", summary(hostInstalled = false, entryAvailable = true))
        assertEquals("必要作用域未勾选", summary(scopeMissing = true))
        assertEquals("包管理、窗口、权限与系统行为", summary())

        assertEquals("已安装 · 5 项功能", summary(custom = null))
        assertEquals("已安装", summary(custom = null, featureCount = 0))
        assertEquals("未安装", summary(hostInstalled = false, entryAvailable = false, featureCount = 0))
    }

    private fun leaf(key: String, targets: List<String>, type: OptionType = OptionType.SWITCH) = OptionSpec(
        key = key,
        type = type,
        titleRes = 1,
        targetPackages = targets,
    )

    @Test
    fun requiredScopePackagesNeverUnionMultipleAppsIntoRequiredSet() {
        assertEquals(
            listOf("com.miui.home"),
            pageRequiredScopePackages(
                explicitRowScopes = listOf("com.miui.home"),
                appPackages = emptyList(),
                sections = listOf(CatalogSection(1, listOf(leaf("a", listOf("system"))))),
            ),
        )
        assertEquals(
            listOf("system"),
            pageRequiredScopePackages(
                explicitRowScopes = emptyList(),
                appPackages = listOf("android", "*", ""),
                sections = emptyList(),
            ),
        )
        assertEquals(
            emptyList<String>(),
            pageRequiredScopePackages(
                explicitRowScopes = emptyList(),
                appPackages = listOf("com.android.providers.downloads", "com.android.providers.downloads.ui"),
                sections = listOf(
                    CatalogSection(
                        1,
                        listOf(
                            leaf("a", listOf("com.android.providers.downloads")),
                            leaf("b", listOf("com.android.providers.downloads.ui")),
                        ),
                    ),
                ),
            ),
        )
        assertEquals(
            listOf("system"),
            pageRequiredScopePackages(
                explicitRowScopes = emptyList(),
                appPackages = emptyList(),
                sections = listOf(
                    CatalogSection(1, listOf(leaf("a", listOf("android")), leaf("b", listOf("system")))),
                ),
            ),
        )
        val crossAppSections = listOf(
            CatalogSection(1, listOf(leaf("a", listOf("system")), leaf("b", listOf("com.miui.aod")))),
            CatalogSection(2, listOf(leaf("c", listOf("com.android.settings"))), isRelatedJump = true),
        )
        assertEquals(
            emptyList<String>(),
            pageRequiredScopePackages(
                explicitRowScopes = emptyList(),
                appPackages = emptyList(),
                sections = crossAppSections,
            ),
        )
        assertEquals(
            listOf("com.miui.home"),
            pageRequiredScopePackages(
                explicitRowScopes = emptyList(),
                appPackages = emptyList(),
                sections = listOf(CatalogSection(1, listOf(leaf("nav", emptyList(), OptionType.ARROW)))),
                childRequiredScopes = listOf(listOf("com.miui.home"), listOf("com.miui.home")),
            ),
        )
        assertEquals(
            emptyList<String>(),
            pageRequiredScopePackages(
                explicitRowScopes = emptyList(),
                appPackages = emptyList(),
                sections = emptyList(),
                childRequiredScopes = listOf(listOf("com.miui.home"), listOf("system")),
            ),
        )
    }
}
