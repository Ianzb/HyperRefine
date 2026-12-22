package cn.ianzb.hyperrefine.ui.screen.features

import cn.ianzb.hyperrefine.prefs.OptionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureCatalogTest {

    private val specs = featureSpecs()
    private val specsByKey = specs.associateBy { it.key }
    private val catalogSections = FeatureCatalog.pages.flatMap { page ->
        page.sections.flatMap { section -> section.specs.map { page to it } }
    }

    @Test
    fun featureSpecsHaveUniqueKeys() {
        val duplicates = specs.groupBy { it.key }.filterValues { it.size > 1 }.keys
        assertTrue("duplicate featureSpecs keys: $duplicates", duplicates.isEmpty())
    }

    @Test
    fun everyCatalogKeyExistsInFeatureSpecsAndIsOwnedOnce() {
        val unknown = catalogSections.map { it.second.key }.filter { it !in specsByKey }.distinct()
        assertTrue("catalog keys missing from featureSpecs: $unknown", unknown.isEmpty())

        val duplicates = catalogSections.groupBy { it.second.key }
            .filterValues { it.size > 1 }
            .map { (key, owners) -> "$key -> ${owners.map { it.first.id }}" }
        assertTrue("catalog duplicate entries: $duplicates", duplicates.isEmpty())
    }

    @Test
    fun everyFeatureSpecIsOwnedOrDynamic() {
        val owned = catalogSections.map { it.second.key }.toSet() +
            FeatureCatalog.rootGroups.flatMap { it.entryKeys }.toSet()
        val dynamicKeys = specs.filter { spec ->
            spec.key.startsWith("statusbar_icon_") &&
                spec.key != cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconKeys.ENABLED
        }.map { it.key }.toSet()
        val unowned = specs.map { it.key }.filter { it !in owned && it !in dynamicKeys }
        assertTrue("featureSpecs keys missing from catalog: $unowned", unowned.isEmpty())
    }

    @Test
    fun pagesHaveUniqueIdsValidParentsAndAreReachable() {
        val ids = FeatureCatalog.pages.map { it.id }
        assertEquals(ids.size, ids.toSet().size)

        val missingParents = FeatureCatalog.pages.filter { page ->
            page.parentId != null && FeatureCatalog[page.parentId] == null
        }.map { it.id to it.parentId }
        assertTrue("pages with missing parent: $missingParents", missingParents.isEmpty())

        val rootEntries = FeatureCatalog.rootGroups.flatMap { it.entryKeys }
        val rootEntrySet = rootEntries.toSet()
        assertEquals(rootEntries.size, rootEntrySet.size)

        val missingRoots = rootEntrySet.filter { FeatureCatalog[it] == null }
        assertTrue("root entries missing pages: $missingRoots", missingRoots.isEmpty())

        val childrenByParent = FeatureCatalog.pages.filter { it.parentId != null }.groupBy { it.parentId!! }
        val reachable = mutableSetOf<String>()
        fun visit(id: String) {
            if (!reachable.add(id)) return
            childrenByParent[id].orEmpty().forEach { visit(it.id) }
        }
        rootEntrySet.forEach(::visit)
        val unreachable = ids.filter { it !in reachable }
        assertTrue("unreachable pages: $unreachable", unreachable.isEmpty())
    }

    @Test
    fun hierarchyDepthIsAtMostFourLevels() {
        val tooDeep = FeatureCatalog.pages.map { it.id to FeatureCatalog.pageTitlePath(it.id).size }
            .filter { it.second > 4 }
        assertTrue("pages deeper than 4 levels: $tooDeep", tooDeep.isEmpty())
    }

    @Test
    fun searchLabelsMatchNavigationAndStayWithinFourLevels() {
        val missing = specs.map { it.key }.filter { FeatureCatalog.searchLabels[it].isNullOrEmpty() }
        assertTrue("featureSpecs keys without search labels: $missing", missing.isEmpty())

        val tooDeep = FeatureCatalog.searchLabels.filterValues { it.size > 4 }.keys
        assertTrue("search labels deeper than 4 levels: $tooDeep", tooDeep.isEmpty())

        val pageKeyMismatches = FeatureCatalog.pages.filter { page ->
            specsByKey.containsKey(page.id) &&
                FeatureCatalog.searchLabels[page.id] != FeatureCatalog.pageTitlePath(page.id)
        }.map { it.id }
        assertTrue("page key labels differ from navigation: $pageKeyMismatches", pageKeyMismatches.isEmpty())
    }

    @Test
    fun destinationForResolvesEverySpecToExistingPage() {
        val unresolved = specs.map { it.key }.filter { FeatureCatalog.destinationFor(it) == null }
        assertTrue("unresolved destinations: $unresolved", unresolved.isEmpty())

        val badPage = specs.mapNotNull { spec ->
            val destination = FeatureCatalog.destinationFor(spec.key) ?: return@mapNotNull null
            spec.key.takeIf { FeatureCatalog[destination.pageId] == null }
        }
        assertTrue("destinations pointing to missing pages: $badPage", badPage.isEmpty())

        FeatureCatalog.rootGroups.flatMap { it.entryKeys }.forEach { key ->
            val destination = FeatureCatalog.destinationFor(key)
            assertNotNull(key, destination)
            assertEquals(key, key, destination!!.pageId)
            assertEquals(key, FeatureCatalog.FIRST_SECTION, destination.searchTarget)
        }

        listOf(
            cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarKeys.WIFI_ACTIVITY to
                cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry.WIFI,
            cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarKeys.HIDE_TYPE to
                cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry.MOBILE,
        ).forEach { (key, component) ->
            val destination = FeatureCatalog.destinationFor(key)
            assertNotNull(key, destination)
            assertEquals(FeatureCatalog.SB_ICON_DETAIL_ID, destination!!.pageId)
            assertEquals(key, destination.searchTarget)
            assertEquals(component, destination.argument)
        }
    }

    @Test
    fun restartPackagesOnlyListsRealDirectTargets() {
        FeatureCatalog.pages.forEach { page ->
            val packages = FeatureCatalog.restartPackages(page.id)
            assertTrue("${page.id} contains blank/star/system target: $packages",
                packages.none { it.isBlank() || it == "*" || it == "system" })
            assertEquals("${page.id} has duplicate targets: $packages", packages.size, packages.toSet().size)
            val directKeys = page.sections.flatMap { it.specs }
                .filter { it.type != OptionType.ARROW }
                .flatMap { it.targetPackages }
                .filter { it.isNotBlank() && it != "*" && it != "system" }
                .toSet()
            assertEquals(
                "${page.id} restart packages do not match direct leaf targets",
                directKeys,
                packages.toSet(),
            )
        }
    }

    @Test
    fun rootGroupsMatchSpecificationOrder() {
        assertEquals(
            listOf(
                KEY_STATUS_NOTIFICATIONS,
                KEY_VOLUME_SOUND,
                KEY_LOCK_DISPLAY,
                KEY_MULTITASK_HOME,
                KEY_SYSTEM_PERFORMANCE,
                KEY_NETWORK_COMMUNICATION,
                KEY_SECURITY_PRIVACY,
                KEY_DEVICE_CONNECT,
                KEY_APP_ENHANCEMENTS,
                KEY_SYSTEM_APPS,
                KEY_ASSISTANT,
            ),
            FeatureCatalog.rootGroups.flatMap { it.entryKeys },
        )
        assertEquals(4, FeatureCatalog.rootGroups.size)
    }

    @Test
    fun systemAppsGroupsMatchSpecificationOrder() {
        val page = FeatureCatalog[KEY_SYSTEM_APPS]
        assertNotNull(page)
        val groups = page!!.appGroups
        assertEquals(8, groups.size)

        val actual = groups.map { group ->
            group.rows.map { row ->
                val child = FeatureCatalog[row.pageId]
                assertNotNull("missing app page ${row.pageId}", child)
                assertEquals(KEY_SYSTEM_APPS, child!!.parentId)
                assertTrue("app page ${row.pageId} has no sections", child.sections.isNotEmpty())
                row.iconPackage
            }
        }
        assertEquals(
            listOf(
                listOf("com.android.camera", "com.miui.mediaeditor", "com.miui.creation", "com.miui.screenshot", "com.miui.screenrecorder"),
                listOf("com.android.fileexplorer", "com.android.providers.downloads.ui", "com.android.soundrecorder", "com.android.calendar", "com.duokan.phone.remotecontroller", "com.miui.contentextension"),
                listOf("com.android.phone", "com.android.contacts", "com.android.mms"),
                listOf("com.miui.voiceassist", "com.xiaomi.aiasst.vision", "com.android.quicksearchbox"),
                listOf("com.android.browser", "com.android.thememanager", "com.mipay.wallet", "com.mi.health", "com.xiaomi.vipaccount"),
                listOf("com.xiaomi.market", "com.miui.securityadd", "com.xiaomi.barrage"),
                listOf("com.miui.backup", "com.miui.cloudservice", "com.miui.huanji"),
                listOf("com.miui.securitycenter", "com.miui.guardprovider", "com.xiaomi.trustservice", "com.miui.analytics"),
            ),
            actual,
        )
        assertEquals(32, groups.sumOf { it.rows.size })
        val appPages = FeatureCatalog.pages.filter { it.parentId == KEY_SYSTEM_APPS }.map { it.id }.toSet()
        val listedPages = groups.flatMap { it.rows }.map { it.pageId }.toSet()
        assertEquals(appPages, listedPages)
    }

    @Test
    fun everyPageHasSectionsOrGroups() {
        val empty = FeatureCatalog.pages.filter { page ->
            page.sections.isEmpty() && page.appGroups.isEmpty() &&
                page.kind !in setOf(CatalogPageKind.APP_FONT)
        }.map { it.id }
        assertTrue("empty pages: $empty", empty.isEmpty())
        assertFalse(FeatureCatalog.pages.any { it.id.isBlank() })
    }
}
