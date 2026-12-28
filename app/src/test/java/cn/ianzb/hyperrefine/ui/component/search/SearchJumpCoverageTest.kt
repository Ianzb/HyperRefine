package cn.ianzb.hyperrefine.ui.component.search

import cn.ianzb.hyperrefine.hook.systemui.notification.NotificationExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType
import cn.ianzb.hyperrefine.ui.component.pref.HookSection
import cn.ianzb.hyperrefine.ui.component.pref.SEARCH_TARGET_FIRST_CARD
import cn.ianzb.hyperrefine.ui.component.pref.buildSearchTargets
import cn.ianzb.hyperrefine.ui.component.pref.resolveSearchLandingTarget
import cn.ianzb.hyperrefine.ui.screen.features.CatalogDestination
import cn.ianzb.hyperrefine.ui.screen.features.CatalogPageKind
import cn.ianzb.hyperrefine.ui.screen.features.FeatureCatalog
import cn.ianzb.hyperrefine.ui.screen.features.featureSpecs
import cn.ianzb.hyperrefine.ui.screen.features.iconMobileSectionSpecs
import cn.ianzb.hyperrefine.ui.screen.features.iconWifiSectionSpecs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchJumpCoverageTest {

    private fun testSpec(key: String) = OptionSpec(
        key = key,
        type = OptionType.SWITCH,
        titleRes = 0,
    )

    @Test
    fun searchJumpDestinationAddsFirstCardOnlyWhenTargetIsMissing() {
        assertNull(searchJumpDestination(null))
        assertEquals(
            CatalogDestination("page", SEARCH_TARGET_FIRST_CARD, null),
            searchJumpDestination(CatalogDestination("page")),
        )
        assertEquals(
            CatalogDestination("page", SEARCH_TARGET_FIRST_CARD, "wifi"),
            searchJumpDestination(CatalogDestination("page", null, "wifi")),
        )
        val keyed = CatalogDestination("page", "concrete_key", null)
        assertEquals(keyed, searchJumpDestination(keyed))
    }

    @Test
    fun appEntryAndPageEntryResultsSharePageFirstDestination() {
        assertEquals(
            searchJumpDestination(CatalogDestination("feature_demo")),
            searchJumpDestination(CatalogDestination("feature_demo")),
        )
        val destination = searchJumpDestination(CatalogDestination("feature_demo"))
        val app = AppSearchCandidate(
            pageId = "feature_demo",
            title = "示例页面",
            packageNames = emptyList(),
            aliases = emptyList(),
            iconPackage = "",
            summary = "",
            featureCount = 0,
            destination = destination,
        )
        val feature = FeatureSearchCandidate(
            key = "feature_demo",
            title = "示例页面",
            breadcrumb = "",
            destination = destination,
        )

        val results = AppSearchRanking.rank("示例", listOf(app), listOf(feature))

        assertEquals(1, results.size)
        assertEquals(SearchResultKind.APP, results.single().kind)
        assertEquals(destination, results.single().destination)
    }

    @Test
    fun everyFeatureSearchResultHasAKnownDestinationAcrossCatalogOrPageIds() {
        val missing = featureSpecs()
            .map { it.key }
            .filter { key -> FeatureCatalog.destinationFor(key) == null }
        assertTrue("missing destinations: $missing", missing.isEmpty())
    }

    @Test
    fun everyFeatureSearchResultResolvesOnItsRenderedGenericPage() {
        val failures = mutableListOf<String>()
        var checked = 0
        featureSpecs().forEach { spec ->
            val destination = searchJumpDestination(FeatureCatalog.destinationFor(spec.key))
                ?: return@forEach
            val page = FeatureCatalog[destination.pageId]
            if (page == null) {
                failures += "${spec.key}: page ${destination.pageId} missing"
                return@forEach
            }
            if (page.kind != CatalogPageKind.GENERIC) return@forEach
            val sections = page.sections.map { section ->
                HookSection(
                    titleRes = section.titleRes,
                    specs = section.specs,
                    isRelatedJump = section.isRelatedJump,
                )
            }
            val resolved = resolveSearchLandingTarget(
                rawKey = destination.searchTarget,
                searchTargets = buildSearchTargets(sections, emptyList()),
                sections = sections,
            )
            checked++
            if (resolved == null) {
                failures += "${spec.key} -> ${destination.pageId}/${destination.searchTarget}: unresolved"
            }
        }
        if (failures.isNotEmpty()) {
            throw AssertionError("${failures.size} failures:\n" + failures.take(40).joinToString("\n"))
        }
        assertTrue("expected to check some specs", checked > 0)
    }

    @Test
    fun everyConcreteFeatureDestinationResolvesOnItsRenderedSpecialPage() {
        // 非 GENERIC 页面的实际渲染分区：IME / 百分比页直接复用目录分区；
        // 图标详情按组件参数只渲染对应分区；置顶通知规则页拆成开关与列表两个分区。
        val batteryHideKeys = setOf(
            StatusBarExtraKeys.BATTERY_HIDE_ICON,
            StatusBarExtraKeys.BATTERY_HIDE_DIGITAL,
            StatusBarExtraKeys.BATTERY_HIDE_PERCENT_MARK,
            StatusBarExtraKeys.BATTERY_HIDE_CHARGE,
        )
        val iconSections: Map<String, List<HookSection>> = mapOf(
            StatusBarIconRegistry.WIFI to listOf(
                HookSection(titleRes = 0, specs = iconWifiSectionSpecs(StatusBarIconRegistry.WIFI)),
            ),
            StatusBarIconRegistry.MOBILE to listOf(
                HookSection(titleRes = 0, specs = iconMobileSectionSpecs(StatusBarIconRegistry.MOBILE)),
            ),
            StatusBarIconRegistry.BATTERY to listOf(
                HookSection(
                    titleRes = 0,
                    specs = featureSpecs().filter { it.key in batteryHideKeys },
                ),
            ),
        )
        val pinnedSections = listOf(
            HookSection(
                titleRes = 0,
                specs = listOf(testSpec(NotificationExtraKeys.PINNED_APPS_ENABLED)),
            ),
            HookSection(
                titleRes = 0,
                specs = listOf(testSpec(NotificationExtraKeys.PINNED_APPS_RULES)),
            ),
        )
        val failures = mutableListOf<String>()
        val verifiedKinds = mutableSetOf<CatalogPageKind>()
        var checked = 0
        featureSpecs().forEach { spec ->
            val destination = FeatureCatalog.destinationFor(spec.key) ?: return@forEach
            val target = destination.searchTarget ?: return@forEach
            val page = FeatureCatalog[destination.pageId]
            if (page == null) {
                failures += "${spec.key}: page ${destination.pageId} missing"
                return@forEach
            }
            if (page.kind == CatalogPageKind.GENERIC) return@forEach
            val sections: List<HookSection> = when (page.kind) {
                CatalogPageKind.ICON_SETTINGS -> {
                    val rendered = destination.argument?.let { iconSections[it] }
                    if (rendered == null) {
                        failures += "${spec.key}: icon detail destination has invalid argument ${destination.argument}"
                        return@forEach
                    }
                    rendered
                }
                CatalogPageKind.PINNED_NOTIFICATION_RULES -> pinnedSections
                CatalogPageKind.APP_FONT -> return@forEach
                else -> page.sections.map { section ->
                    HookSection(
                        titleRes = section.titleRes,
                        specs = section.specs,
                        isRelatedJump = section.isRelatedJump,
                    )
                }
            }
            val resolved = resolveSearchLandingTarget(
                rawKey = target,
                searchTargets = buildSearchTargets(sections, emptyList()),
                sections = sections,
            )
            checked++
            verifiedKinds += page.kind
            if (resolved == null) {
                failures += "${spec.key} -> ${destination.pageId}/${target}: unresolved"
            }
        }
        val expectedKinds = setOf(
            CatalogPageKind.NETWORK_ICONS,
            CatalogPageKind.ICON_SETTINGS,
            CatalogPageKind.CAPSULE,
            CatalogPageKind.IME,
            CatalogPageKind.PERCENT_CC_VOLUME,
            CatalogPageKind.PERCENT_CC_BRIGHTNESS,
            CatalogPageKind.PERCENT_SIDE_VOLUME,
            CatalogPageKind.SHARE_TARGET_RULES,
            CatalogPageKind.PINNED_NOTIFICATION_RULES,
        )
        val missingKinds = expectedKinds - verifiedKinds
        if (missingKinds.isNotEmpty()) {
            failures += "no concrete destinations verified for kinds: $missingKinds"
        }
        if (failures.isNotEmpty()) {
            throw AssertionError("${failures.size} failures:\n" + failures.take(40).joinToString("\n"))
        }
        assertTrue("expected to check some non-generic specs", checked > 0)
    }

    @Test
    fun everyPageLevelSearchDestinationResolvesToFirstCardOnItsPage() {
        val pageLevelDestinations = buildList {
            addAll(FeatureCatalog.appSearchEntries.map { it.destination })
            featureSpecs().forEach { spec ->
                FeatureCatalog.destinationFor(spec.key)?.let { destination ->
                    if (destination.searchTarget == null) add(destination)
                }
            }
        }
        assertTrue(pageLevelDestinations.isNotEmpty())
        val failures = mutableListOf<String>()
        pageLevelDestinations.distinct().forEach { destination ->
            val searchDest = searchJumpDestination(destination)
            assertEquals(SEARCH_TARGET_FIRST_CARD, searchDest?.searchTarget)
            val page = FeatureCatalog[destination.pageId]
            if (page == null) {
                failures += "${destination.pageId}: page missing"
                return@forEach
            }
            if (page.kind == CatalogPageKind.ICON_SETTINGS) {
                failures += "${destination.pageId}: page-level destination must not target icon detail"
                return@forEach
            }
            val sections = if (page.kind == CatalogPageKind.APP_FONT) {
                // 与 AppFontContent 实际渲染一致：仅有一个无配置项的分区，首个卡片是「添加」行。
                listOf(HookSection(titleRes = 0, specs = emptyList()))
            } else {
                page.sections.map { section ->
                    HookSection(
                        titleRes = section.titleRes,
                        specs = section.specs,
                        isRelatedJump = section.isRelatedJump,
                    )
                }
            }
            val resolved = resolveSearchLandingTarget(
                rawKey = SEARCH_TARGET_FIRST_CARD,
                searchTargets = buildSearchTargets(sections, emptyList()),
                sections = sections,
            )
            val firstSpec = page.sections.firstNotNullOfOrNull { it.specs.firstOrNull() }
            if (resolved == null) {
                failures += "${destination.pageId}: sentinel did not resolve"
            } else if (firstSpec != null && resolved.specKey != firstSpec.key) {
                failures += "${destination.pageId}: expected first card ${firstSpec.key}, got ${resolved.specKey}"
            } else if (firstSpec == null) {
                if (resolved.specKey != SEARCH_TARGET_FIRST_CARD) {
                    failures += "${destination.pageId}: expected synthetic first-card target, got $resolved"
                }
            }
        }
        if (failures.isNotEmpty()) {
            throw AssertionError(failures.joinToString("\n"))
        }
        assertTrue(pageLevelDestinations.distinct().any { it.pageId == "feature_app_font" })
        assertEquals(
            CatalogPageKind.APP_FONT,
            FeatureCatalog["feature_app_font"]?.kind,
        )
        assertNotNull(FeatureCatalog.appSearchEntry("feature_app_font"))
    }
}
