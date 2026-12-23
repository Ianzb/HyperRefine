package cn.ianzb.hyperrefine.ui.component.search

import cn.ianzb.hyperrefine.hook.device.DeviceType
import cn.ianzb.hyperrefine.ui.screen.features.CatalogDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRankingTest {

    private fun app(
        title: String,
        pageId: String = "app.$title",
        packageNames: List<String> = emptyList(),
        aliases: List<String> = emptyList(),
        summary: String = "",
        featureCount: Int = 0,
        destination: CatalogDestination? = null,
        availabilityPackages: List<String> = packageNames,
    ) = AppSearchCandidate(
        pageId = pageId,
        title = title,
        packageNames = packageNames,
        aliases = aliases,
        iconPackage = packageNames.firstOrNull().orEmpty(),
        summary = summary,
        featureCount = featureCount,
        destination = destination,
        availabilityPackages = availabilityPackages,
    )

    @Test
    fun appTitleExactMatchRanksBeforeFeatureExactAndAliasMatches() {
        val apps = listOf(
            app("设置", pageId = "app.settings", packageNames = listOf("com.android.settings"), aliases = listOf("settings")),
            app("小米设置", pageId = "app.settings_prefix", packageNames = listOf("com.miui.settings"), aliases = listOf("设置")),
            app("其他应用", pageId = "app.other", aliases = listOf("设置")),
        )
        val features = listOf(
            FeatureSearchCandidate("feature.settings", "设置", "系统界面 / 设置"),
        )

        val results = AppSearchRanking.rank("设置", apps, features)

        assertEquals("app.settings", results.first().key)
        assertEquals(SearchResultKind.APP, results.first().kind)
        val titleExactIndex = results.indexOfFirst { it.key == "app.settings" }
        val featureExactIndex = results.indexOfFirst { it.key == "feature.settings" }
        val aliasExactIndex = results.indexOfFirst { it.key == "app.settings_prefix" }
        assertTrue(titleExactIndex < featureExactIndex)
        assertTrue(featureExactIndex < aliasExactIndex)
        assertTrue(results.first { it.key == "app.settings_prefix" }.summary.contains("设置"))
    }

    @Test
    fun appMatchesAliasAndPackageWithSummaryContext() {
        val app = app(
            "设置",
            pageId = "app.settings",
            packageNames = listOf("com.android.settings"),
            aliases = listOf("系统设置", "settings"),
            summary = "系统应用 · 3 项功能",
            featureCount = 3,
        )

        val aliasHit = AppSearchRanking.rank("系统设置", listOf(app), emptyList()).single()
        assertEquals("app.settings", aliasHit.key)
        assertTrue(aliasHit.summary.contains("系统应用 · 3 项功能"))
        assertTrue(aliasHit.summary.contains("系统设置"))
        assertEquals(3, aliasHit.featureCount)

        val packageHit = AppSearchRanking.rank("com.android.settings", listOf(app), emptyList()).single()
        assertEquals("app.settings", packageHit.key)
        assertTrue(packageHit.summary.contains("com.android.settings"))
        assertTrue(packageHit.summary.contains("系统应用 · 3 项功能"))

        val packagePrefixHit = AppSearchRanking.rank("com.android", listOf(app), emptyList()).single()
        assertEquals("app.settings", packagePrefixHit.key)
        assertTrue(packagePrefixHit.summary.contains("com.android.settings"))
    }

    @Test
    fun appGateAvailabilityPackagesPropagateToRankedItems() {
        val normal = app(
            "相机",
            pageId = "app.camera",
            packageNames = listOf("com.android.camera"),
            availabilityPackages = listOf("com.android.camera"),
        )
        val screenshot = AppSearchCandidate(
            pageId = "app.screenshot",
            title = "截屏",
            packageNames = listOf("com.miui.screenshot"),
            aliases = emptyList(),
            iconPackage = "com.miui.screenshot",
            summary = "",
            featureCount = 7,
            availabilityPackages = listOf("com.miui.screenshot"),
            gateAvailabilityPackages = emptyList(),
        )

        val results = AppSearchRanking.rank("截屏", listOf(normal, screenshot), emptyList())
        val screenshotHit = results.single { it.key == "app.screenshot" }
        assertEquals(listOf("com.miui.screenshot"), screenshotHit.availabilityPackages)
        assertTrue(screenshotHit.gateAvailabilityPackages.isEmpty())

        val cameraHit = AppSearchRanking.rank("相机", listOf(normal), emptyList()).single()
        assertEquals(cameraHit.availabilityPackages, cameraHit.gateAvailabilityPackages)
    }

    @Test
    fun appAliasesOutrankPackageContainsAndTitleContains() {
        val apps = listOf(
            app("无线WiFi工具", pageId = "title_contains", packageNames = listOf("com.example.tools")),
            app("连接", pageId = "alias_exact", aliases = listOf("wifi")),
            app("无线", pageId = "alias_prefix", aliases = listOf("wifi设置")),
            app("其他", pageId = "package_contains", packageNames = listOf("com.example.wifi")),
        )

        val results = AppSearchRanking.rank("wifi", apps, emptyList())
        val keys = results.map { it.key }
        assertTrue("$keys", keys.indexOf("alias_exact") < keys.indexOf("title_contains"))
        assertTrue(keys.indexOf("alias_exact") < keys.indexOf("alias_prefix"))
        assertTrue(keys.indexOf("alias_prefix") < keys.indexOf("package_contains"))
        assertTrue(keys.indexOf("title_contains") < keys.indexOf("package_contains"))
        assertTrue(results.first { it.key == "alias_prefix" }.summary.contains("wifi设置"))
    }

    @Test
    fun featureMatchesTitleBreadcrumbAndDescription() {
        val features = listOf(
            FeatureSearchCandidate("feature.exact", "图标", "状态栏 / 图标与布局", "描述"),
            FeatureSearchCandidate("feature.prefix", "图标样式", "状态栏 / 图标与布局", "描述"),
            FeatureSearchCandidate("feature.contains", "状态栏图标", "状态栏 / 图标与布局", "描述"),
            FeatureSearchCandidate("feature.path", "自定义项目", "状态栏 / 图标与布局", "描述"),
            FeatureSearchCandidate("feature.desc", "其他设置", "状态栏 / 其他", "调整图标显示"),
        )

        val results = AppSearchRanking.rank("图标", emptyList(), features)

        assertEquals(
            listOf(
                "feature.exact",
                "feature.prefix",
                "feature.contains",
                "feature.path",
                "feature.desc",
            ),
            results.map { it.key },
        )
        assertEquals("状态栏 / 图标与布局", results[0].summary.lines().first())
        assertTrue(results.last().summary.contains("调整图标显示"))
        assertTrue(results.all { it.kind == SearchResultKind.FEATURE && it.iconPackage == null })
    }

    @Test
    fun rankingIsStableAcrossInputOrder() {
        val apps = listOf(
            app("文件管理", pageId = "app.files", packageNames = listOf("com.android.fileexplorer")),
            app("浏览器", pageId = "app.browser", aliases = listOf("files"), packageNames = listOf("com.android.browser")),
            app("下载管理", pageId = "app.downloads", packageNames = listOf("com.android.providers.downloads")),
        )
        val features = listOf(
            FeatureSearchCandidate("f.b", "下载", "系统应用 / 下载管理"),
            FeatureSearchCandidate("f.a", "下载管理", "系统应用 / 下载管理", "下载相关设置"),
            FeatureSearchCandidate("f.c", "其他", "系统应用 / 其他", "下载功能"),
        )

        val forward = AppSearchRanking.rank("下载", apps, features)
        val reversed = AppSearchRanking.rank("下载", apps.reversed(), features.reversed())

        assertEquals(forward, reversed)
    }

    @Test
    fun blankQueryAndUnmatchedQueryReturnEmpty() {
        val apps = listOf(app("设置", packageNames = listOf("com.android.settings")))
        val features = listOf(FeatureSearchCandidate("f", "显示", "系统界面 / 显示"))
        assertTrue(AppSearchRanking.rank("", apps, features).isEmpty())
        assertTrue(AppSearchRanking.rank("   ", apps, features).isEmpty())
        assertTrue(AppSearchRanking.rank("no-such-entry", apps, features).isEmpty())
    }

    @Test
    fun sameDestinationKeepsAppEntryAndDropsDuplicateFeatureEntry() {
        val pageDestination = CatalogDestination("app.barrage")
        val app = app(
            title = "通知栏弹幕",
            pageId = "app.barrage",
            packageNames = listOf("com.xiaomi.barrage"),
            aliases = listOf("弹幕"),
            destination = pageDestination,
        )
        val duplicateFeature = FeatureSearchCandidate(
            key = "app.barrage",
            title = "弹幕",
            breadcrumb = "通知中心 / 弹幕通知",
            destination = pageDestination,
        )
        val specificFeature = FeatureSearchCandidate(
            key = "barrage_style",
            title = "弹幕样式",
            breadcrumb = "通知中心 / 弹幕通知",
            destination = CatalogDestination("app.barrage", "barrage_style"),
        )

        val results = AppSearchRanking.rank("弹幕", listOf(app), listOf(duplicateFeature, specificFeature))

        assertEquals(2, results.size)
        val pageResult = results.single { it.key == "app.barrage" }
        assertEquals(SearchResultKind.APP, pageResult.kind)
        assertTrue(results.any { it.key == "barrage_style" && it.kind == SearchResultKind.FEATURE })
        assertFalse(results.any { it.key == "app.barrage" && it.kind == SearchResultKind.FEATURE })
    }

    @Test
    fun samePageDifferentFeatureDestinationsArePreserved() {
        val features = listOf(
            FeatureSearchCandidate(
                key = "glass_master",
                title = "柔光玻璃",
                breadcrumb = "界面外观",
                destination = CatalogDestination("appearance", "glass_master"),
            ),
            FeatureSearchCandidate(
                key = "cc_glass_master",
                title = "更多场景启用柔光玻璃",
                breadcrumb = "控制中心 / 柔光玻璃",
                destination = CatalogDestination("control_center", "cc_glass_master"),
            ),
            FeatureSearchCandidate(
                key = "cc_glass_card_press_light",
                title = "大磁贴按压高光",
                breadcrumb = "控制中心 / 柔光玻璃",
                destination = CatalogDestination("control_center", "cc_glass_card_press_light"),
            ),
        )

        val results = AppSearchRanking.rank("玻璃", emptyList(), features)

        assertEquals(setOf("glass_master", "cc_glass_master", "cc_glass_card_press_light"), results.map { it.key }.toSet())
    }

    @Test
    fun rankingCarriesAvailabilityPackagesForPartialInstall() {
        val appPackages = listOf(
            "com.android.providers.downloads",
            "com.android.providers.downloads.ui",
        )
        val featurePackages = listOf("com.android.providers.downloads")
        val results = AppSearchRanking.rank(
            query = "下载",
            apps = listOf(
                app(
                    title = "下载管理",
                    pageId = "app.downloads",
                    packageNames = appPackages,
                    destination = CatalogDestination("app.downloads"),
                ),
            ),
            features = listOf(
                FeatureSearchCandidate(
                    key = "downloads_block_xldownload",
                    title = "下载加速",
                    breadcrumb = "系统应用 / 下载管理",
                    destination = CatalogDestination("app.downloads", "downloads_block_xldownload"),
                    availabilityPackages = featurePackages,
                ),
            ),
        )

        assertEquals(2, results.size)
        assertEquals(appPackages, results.single { it.kind == SearchResultKind.APP }.availabilityPackages)
        assertEquals(featurePackages, results.single { it.kind == SearchResultKind.FEATURE }.availabilityPackages)
    }

    @Test
    fun rankingCarriesDeviceScopeForFeatureAvailabilityFiltering() {
        val scope = setOf(DeviceType.PAD, DeviceType.FOLD)
        val results = AppSearchRanking.rank(
            query = "分屏",
            apps = listOf(app("分屏设置", pageId = "app.split", packageNames = listOf("com.android.settings"))),
            features = listOf(
                FeatureSearchCandidate(
                    key = "pad_split_ratio",
                    title = "分屏比例自定义",
                    breadcrumb = "系统界面 / 分屏与自由窗口",
                    deviceScope = scope,
                ),
                FeatureSearchCandidate(
                    key = "phone_split_general",
                    title = "分屏通用手势",
                    breadcrumb = "系统界面 / 分屏与自由窗口",
                ),
            ),
        )
        assertEquals(3, results.size)
        assertEquals(scope, results.single { it.key == "pad_split_ratio" }.deviceScope)
        assertEquals(null, results.single { it.key == "phone_split_general" }.deviceScope)
        assertEquals(null, results.single { it.kind == SearchResultKind.APP }.deviceScope)
    }

    @Test
    fun breadcrumbTrimsOnlyTrailingTitleRepeats() {
        assertEquals(
            listOf("系统界面"),
            breadcrumbWithoutTrailingTitle(
                listOf("系统界面", "界面外观", "界面外观"),
                "界面外观",
            ),
        )
        assertEquals(
            listOf("系统界面"),
            breadcrumbWithoutTrailingTitle(
                listOf("系统界面", "界面外观"),
                "界面外观",
            ),
        )
        assertEquals(
            listOf("系统界面", "锁屏与息屏"),
            breadcrumbWithoutTrailingTitle(
                listOf("系统界面", "锁屏与息屏", "壁纸"),
                "壁纸",
            ),
        )
        assertEquals(
            listOf("设置", "显示", "其他"),
            breadcrumbWithoutTrailingTitle(listOf("设置", "显示", "其他"), "设置"),
        )
        assertEquals(
            listOf("系统界面"),
            breadcrumbWithoutTrailingTitle(
                listOf("", " 系统界面 ", "界面外观", " "),
                "界面外观",
            ),
        )
        assertEquals(
            listOf("界面外观"),
            breadcrumbWithoutTrailingTitle(listOf("界面外观"), " "),
        )
        assertTrue(breadcrumbWithoutTrailingTitle(listOf("界面外观"), "界面外观").isEmpty())

        val trimmed = breadcrumbWithoutTrailingTitle(
            listOf("系统界面", "界面外观"),
            "界面外观",
        ).joinToString(" / ")
        val results = AppSearchRanking.rank(
            "界面外观",
            apps = emptyList(),
            features = listOf(
                FeatureSearchCandidate("feature_appearance", "界面外观", trimmed),
            ),
        )
        assertEquals(1, results.size)
        assertEquals("系统界面", results.single().summary)
    }

    @Test
    fun parseSearchAliasesSplitsOnBothCommaStyles() {
        assertEquals(
            listOf("系统设置", "settings", "设置"),
            parseSearchAliases(" 系统设置, settings，设置 ,, "),
        )
        assertTrue(parseSearchAliases(" , ， ").isEmpty())
        assertTrue(parseSearchAliases("").isEmpty())
    }

    @Test
    fun cacheReusesSnapshotAndDebouncesRepeatedRanking() {
        val cache = SearchCandidateCache()
        val key = SearchCacheKey(
            localeTag = "zh-CN",
            configurationVersion = 1,
            registryVersion = 1,
            indexVersion = 1,
            runtimeDestinationVersion = 1,
            catalogVersion = 1,
        )
        val snapshot = cache.snapshot(key) {
            SearchCandidateSnapshot(
                appCandidates = listOf(
                    app(
                        title = "设置",
                        packageNames = listOf("com.android.settings"),
                        destination = CatalogDestination("app.settings"),
                    ),
                ),
                featureCandidates = listOf(
                    FeatureSearchCandidate(
                        key = "feature_display",
                        title = "显示设置",
                        breadcrumb = "显示",
                        destination = CatalogDestination("display", "feature_display"),
                    ),
                ),
            )
        }
        assertSame(snapshot, cache.snapshot(key) { error("should reuse cached snapshot") })
        assertEquals(1, cache.snapshotBuilds)

        val first = cache.rank("设置", snapshot)
        val repeated = cache.rank("  设置  ", snapshot)
        assertEquals(first, repeated)
        assertSame(first, repeated)
        assertEquals(1, cache.rankComputations)
        assertTrue(cache.rank("   ", snapshot).isEmpty())
        assertEquals(1, cache.rankComputations)

        cache.rank("显示", snapshot)
        assertEquals(2, cache.rankComputations)
    }

    @Test
    fun cacheInvalidatesOnLocaleConfigurationOrVersionChanges() {
        val cache = SearchCandidateCache()
        val base = SearchCacheKey(
            localeTag = "zh-CN",
            configurationVersion = 1,
            registryVersion = 1,
            indexVersion = 1,
            runtimeDestinationVersion = 1,
            catalogVersion = 1,
        )
        var build = 0
        val first = cache.snapshot(base) {
            build++
            SearchCandidateSnapshot(listOf(app("设置", pageId = "app.$build")), emptyList())
        }
        cache.rank("设置", first)
        assertEquals(1, cache.snapshotBuilds)
        assertEquals(1, cache.rankComputations)

        val variants = listOf(
            base.copy(localeTag = "en"),
            base.copy(configurationVersion = 2),
            base.copy(registryVersion = 2),
            base.copy(indexVersion = 2),
            base.copy(runtimeDestinationVersion = 2),
            base.copy(catalogVersion = 2),
        )
        variants.forEachIndexed { index, variant ->
            val rebuilt = cache.snapshot(variant) {
                build++
                SearchCandidateSnapshot(listOf(app("设置", pageId = "app.$build")), emptyList())
            }
            assertEquals(index + 2, cache.snapshotBuilds)
            assertEquals("app.${index + 2}", rebuilt.appCandidates.single().pageId)
        }
        val last = cache.snapshot(variants.last()) { error("should reuse last snapshot") }
        assertNotSame(first, last)
        assertEquals(7, cache.snapshotBuilds)

        cache.rank("设置", last)
        assertEquals(2, cache.rankComputations)
    }

    @Test
    fun largeCandidateSetRanksWithinBudgetAndReusesCachedResult() {
        val cache = SearchCandidateCache()
        val appCount = 5_000
        val featureCount = 5_000
        val apps = (0 until appCount).map { index ->
            AppSearchCandidate(
                pageId = "app.$index",
                title = "系统应用 $index",
                packageNames = listOf("com.example.app$index"),
                aliases = listOf("应用$index"),
                iconPackage = "com.example.app$index",
                summary = "系统应用 · 1 项功能",
                featureCount = 1,
                destination = CatalogDestination("app.$index"),
                availabilityPackages = listOf("com.example.app$index"),
            )
        }
        val features = (0 until featureCount).map { index ->
            FeatureSearchCandidate(
                key = "feature_$index",
                title = "功能项目 $index",
                breadcrumb = "设置 / 分组 ${index % 50}",
                description = "调整第 $index 项显示行为",
                destination = CatalogDestination("page_${index % 50}", "feature_$index"),
            )
        }
        val snapshot = cache.snapshot(
            SearchCacheKey("zh-CN", 1, 1, 1, 1, 1),
        ) { SearchCandidateSnapshot(apps, features) }
        assertEquals(1, cache.snapshotBuilds)

        val startedAt = System.nanoTime()
        val results = cache.rank("功能项目 4999", snapshot)
        val firstRankMs = (System.nanoTime() - startedAt) / 1_000_000
        assertEquals(1, results.size)
        assertEquals("feature_4999", results.single().key)
        assertTrue("first ranking took ${firstRankMs}ms", firstRankMs < 3_000)

        val cachedStartedAt = System.nanoTime()
        repeat(200) {
            assertSame(results, cache.rank("功能项目 4999", snapshot))
        }
        val cachedRepeatMs = (System.nanoTime() - cachedStartedAt) / 1_000_000
        assertEquals(1, cache.rankComputations)
        assertTrue("cached ranking repeats took ${cachedRepeatMs}ms", cachedRepeatMs < 500)
    }
}
