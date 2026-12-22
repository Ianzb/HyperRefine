package cn.ianzb.hyperrefine.ui.screen.features

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.aod.AodKeys
import cn.ianzb.hyperrefine.hook.downloads.DownloadsKeys
import cn.ianzb.hyperrefine.hook.downloadsui.DownloadsUiKeys
import cn.ianzb.hyperrefine.hook.home.HomeKeys
import cn.ianzb.hyperrefine.hook.mishare.MiShareKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarKeys
import cn.ianzb.hyperrefine.hook.voicetrigger.VoiceTriggerKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType
import cn.ianzb.hyperrefine.ui.component.pref.HookSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
    fun everyCatalogKeyExistsInFeatureSpecs() {
        val unknown = catalogSections.map { it.second.key }.filter { it !in specsByKey }.distinct()
        assertTrue("catalog keys missing from featureSpecs: $unknown", unknown.isEmpty())
    }

    @Test
    fun everyFeatureSpecIsOwnedOrRootEntryOrDynamic() {
        val owned = catalogSections.map { it.second.key }.toSet() +
            FeatureCatalog.rootGroups.flatMap { it.entryKeys }.toSet()
        val dynamicKeys = specs.filter { spec ->
            spec.key.startsWith("statusbar_icon_") && spec.key != StatusBarIconKeys.ENABLED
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
            assertEquals(key, destination!!.pageId)
            assertNull(key, destination.searchTarget)
        }

        listOf(
            StatusBarKeys.WIFI_ACTIVITY to StatusBarIconRegistry.WIFI,
            StatusBarKeys.HIDE_TYPE to StatusBarIconRegistry.MOBILE,
            StatusBarKeys.DUAL_MODE to StatusBarIconRegistry.MOBILE,
            StatusBarKeys.DUAL_SCALE to StatusBarIconRegistry.MOBILE,
            StatusBarKeys.DUAL_LEFT_GAP to StatusBarIconRegistry.MOBILE,
            StatusBarKeys.DUAL_RIGHT_GAP to StatusBarIconRegistry.MOBILE,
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
        assertTrue(FeatureCatalog.restartPackages(KEY_SYSTEM_APPS).isEmpty())
        assertTrue(FeatureCatalog.restartPackages(KEY_STATUS_BAR_ROOT).isEmpty())
        assertTrue(FeatureCatalog.restartPackages(KEY_APP_ENHANCEMENTS).isEmpty())
        assertEquals(
            setOf("com.android.phone", "com.android.incallui"),
            FeatureCatalog.restartPackages("app.phone").toSet(),
        )
    }

    @Test
    fun rootGroupsMatchSpecificationOrder() {
        assertEquals(
            listOf(
                listOf(
                    KEY_STATUS_BAR_ROOT,
                    KEY_CONTROL_CENTER,
                    KEY_NOTIFICATION_CENTER,
                    KEY_VOLUME_SOUND,
                    KEY_LOCK_DISPLAY,
                    KEY_MULTITASK_HOME,
                    KEY_APPEARANCE,
                ),
                listOf(
                    KEY_DISPLAY_SCREEN,
                    KEY_WINDOW_MANAGER,
                    KEY_SYSTEM_PERFORMANCE,
                    KEY_NETWORK_COMMUNICATION,
                    KEY_SECURITY_PRIVACY,
                    KEY_DEVICE_CONNECT,
                ),
                listOf(
                    KEY_APP_ENHANCEMENTS,
                    KEY_SYSTEM_APPS,
                ),
                listOf(KEY_ASSISTANT),
            ),
            FeatureCatalog.rootGroups.map { it.entryKeys },
        )
        assertEquals(16, FeatureCatalog.rootGroups.sumOf { it.entryKeys.size })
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
                val expectedParent = if (row.pageId == KEY_BARRAGE) KEY_NOTIFICATION_CENTER else KEY_SYSTEM_APPS
                assertEquals(expectedParent, child!!.parentId)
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
    }

    @Test
    fun appSearchEntriesReflectRowsAndAppPages() {
        val page = FeatureCatalog[KEY_SYSTEM_APPS]!!
        val rows = page.appGroups.flatMap { it.rows }
        assertEquals(32, FeatureCatalog.appSearchEntries.size)
        assertEquals(rows.map { it.pageId }, FeatureCatalog.appSearchEntries.map { it.destination.pageId })

        FeatureCatalog.appSearchEntries.forEach { entry ->
            val child = FeatureCatalog[entry.destination.pageId]
            assertNotNull("missing app page for ${entry.destination.pageId}", child)
            val row = rows.first { it.pageId == entry.destination.pageId }
            assertEquals(row.titleRes, entry.titleRes)
            assertEquals(row.iconPackage, entry.iconPackage)
            assertNull("${entry.destination.pageId} app entry should open page root", entry.destination.searchTarget)
            assertEquals(child!!.aliases, entry.aliases)
            assertEquals(FeatureCatalog.featureCountByPage[child.id] ?: 0, entry.featureCount)
            val expectedScope = pageScopePackages(child.appPackages, child.sections)
            assertEquals("${child.id} packageNames should match functional scope", expectedScope, entry.packageNames)
            assertEquals("${child.id} availability should match functional scope", expectedScope, entry.availabilityPackages)
            assertEquals(entry.availabilityPackages.distinct(), entry.availabilityPackages)
        }

        val voice = FeatureCatalog.appSearchEntries.first { it.destination.pageId == "app.voiceassist" }
        assertTrue(voice.packageNames.contains("com.miui.voiceassist"))
        assertTrue(voice.aliases.isNotEmpty())

        val phone = FeatureCatalog.appSearchEntries.first { it.destination.pageId == "app.phone" }
        assertEquals(setOf("com.android.phone", "com.android.incallui"), phone.packageNames.toSet())
        val phonePage = FeatureCatalog["app.phone"]!!
        assertEquals(listOf("com.android.phone", "com.android.incallui"), phonePage.appPackages)
        assertEquals(
            setOf("com.android.phone", "com.android.incallui"),
            phonePage.sections.mapNotNull { it.componentPackage }.toSet(),
        )
        assertEquals(3, phone.featureCount)

        val downloads = FeatureCatalog.appSearchEntries.first { it.destination.pageId == "app.downloads" }
        assertEquals(
            setOf("com.android.providers.downloads", "com.android.providers.downloads.ui"),
            downloads.packageNames.toSet(),
        )

        val barrage = FeatureCatalog.appSearchEntries.first { it.destination.pageId == KEY_BARRAGE }
        assertEquals(KEY_BARRAGE, barrage.destination.pageId)
        assertEquals(4, barrage.featureCount)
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

    @Test
    fun featureCountIgnoresArrowsAndSharedEntries() {
        FeatureCatalog.pages.forEach { page ->
            val expected = page.sections
                .flatMap { it.specs }
                .filter { it.type != OptionType.ARROW }
                .distinctBy { it.key }
                .size
            assertEquals(page.id, expected, FeatureCatalog.featureCountByPage[page.id])
        }
    }

    @Test
    fun aodGroupsArePromotedIntoLockDisplayPage() {
        assertNull(FeatureCatalog[KEY_AOD])
        assertNull(specsByKey[KEY_AOD])
        assertEquals(
            CatalogDestination(KEY_LOCK_DISPLAY, KEY_AOD_FULL),
            FeatureCatalog.destinationFor(KEY_AOD),
        )
        val page = FeatureCatalog[KEY_LOCK_DISPLAY]
        assertNotNull(page)
        assertEquals(
            listOf(
                listOf(KEY_AOD_FULL),
                listOf(KEY_AOD_BATTERY, KEY_AOD_BOTTOM_ICONS),
                listOf(AodKeys.UNLOCK_AI_WALLPAPER),
            ),
            page!!.sections.map { section -> section.specs.map { it.key } },
        )
    }

    @Test
    fun appearanceCombinesGlassAndRadiusIntoOneSection() {
        val page = FeatureCatalog[KEY_APPEARANCE]
        assertNotNull(page)
        val sections = page!!.sections
        assertEquals(1, sections.size)
        assertEquals(0, sections.single().titleRes)
        assertEquals(
            listOf(KEY_GLASS, KEY_CC_RADIUS),
            sections.single().specs.map { it.key },
        )
    }

    @Test
    fun noNonRootPageIsASingleChildPassThrough() {
        val rootEntries = FeatureCatalog.rootGroups.flatMap { it.entryKeys }.toSet()
        val offenders = FeatureCatalog.pages.filter { page ->
            page.id !in rootEntries &&
                page.appGroups.isEmpty() &&
                page.sections.isNotEmpty() &&
                FeatureCatalog.childrenOf(page.id).size == 1 &&
                FeatureCatalog.childrenOf(page.id).single().parentId == page.id &&
                page.sections.flatMap { it.specs }.all { it.type == OptionType.ARROW }
        }.map { it.id }
        assertTrue("single-entry intermediate pages: $offenders", offenders.isEmpty())
    }

    @Test
    fun crossPageDependenciesResolveToNavigableOwnedTargets() {
        val crossPage = specs.filter { spec ->
            val dependencyKey = spec.dependsOn ?: return@filter false
            val owner = FeatureCatalog.ownerOf(spec.key)
            val dependencyOwner = FeatureCatalog.ownerOf(dependencyKey)
            owner != null && dependencyOwner != null && owner.id != dependencyOwner.id
        }
        assertTrue("expected at least one cross-page dependency", crossPage.isNotEmpty())

        specs.filter { it.dependsOn != null }.forEach { spec ->
            val dependencyKey = spec.dependsOn!!
            val dependencySpec = specsByKey[dependencyKey]
            assertNotNull("${spec.key} depends on unknown $dependencyKey", dependencySpec)
            assertTrue("${spec.key} dependency has no title: $dependencyKey", dependencySpec!!.titleRes != 0)
        }
        crossPage.forEach { spec ->
            val dependencyKey = spec.dependsOn!!
            val destination = FeatureCatalog.destinationFor(dependencyKey)
            assertNotNull("${spec.key} dependency $dependencyKey has no destination", destination)
            val targetPage = FeatureCatalog[destination!!.pageId]
            assertNotNull("missing page ${destination.pageId}", targetPage)
            assertEquals(
                dependencyKey,
                FeatureCatalog.ownerOf(dependencyKey)?.id,
                destination.pageId,
            )
            assertEquals(
                "${spec.key} dependency jump must target exact key",
                dependencyKey,
                destination.searchTarget,
            )
            val targetContainsDependency = targetPage!!.sections.any { section ->
                section.specs.any { it.key == dependencyKey }
            }
            assertTrue(
                "page ${targetPage.id} does not own dependency $dependencyKey",
                targetContainsDependency,
            )
        }
    }

    @Test
    fun ordinaryPageDestinationsDoNotTriggerSearchLanding() {
        FeatureCatalog.pages
            .filter { it.kind != CatalogPageKind.ICON_SETTINGS }
            .forEach { page ->
                assertEquals(
                    "page ${page.id} should open without search landing",
                    CatalogDestination(page.id),
                    FeatureCatalog.destinationFor(page.id),
                )
            }
        FeatureCatalog.appSearchEntries.forEach { entry ->
            assertNull("${entry.destination.pageId} app entry should not target a section", entry.destination.searchTarget)
            assertEquals(
                entry.destination,
                FeatureCatalog.appSearchEntry(entry.destination.pageId)?.destination,
            )
        }
    }

    @Test
    fun featureDestinationsKeepSpecificTargetAndNeverUseBlankTarget() {
        val ordinaryPageIds = FeatureCatalog.pages
            .filter { it.kind != CatalogPageKind.ICON_SETTINGS }
            .map { it.id }
            .toSet()
        val destinations = buildList {
            specs.forEach { spec ->
                val destination = FeatureCatalog.destinationFor(spec.key)
                assertNotNull(spec.key, destination)
                add(spec.key to destination!!)
            }
            FeatureCatalog.rootGroups.flatMap { it.entryKeys }.forEach { key ->
                FeatureCatalog.destinationFor(key)?.let { add(key to it) }
            }
            FeatureCatalog.appSearchEntries.forEach { add(it.destination.pageId to it.destination) }
        }
        val blankTargets = destinations.filter { (_, destination) ->
            destination.searchTarget != null && destination.searchTarget.isBlank()
        }
        assertTrue("blank search targets: $blankTargets", blankTargets.isEmpty())
        destinations.forEach { (key, destination) ->
            if (key !in ordinaryPageIds && key != KEY_AOD) {
                assertEquals("$key should locate its concrete section", key, destination.searchTarget)
            }
        }
    }

    @Test
    fun pageIdSpecsShareDestinationWithAppEntryForSearchDedup() {
        val collisions = specs.filter { spec -> FeatureCatalog.appSearchEntry(spec.key) != null }
        assertTrue("expected page-id specs that overlap app entries", collisions.isNotEmpty())
        collisions.forEach { spec ->
            val entry = FeatureCatalog.appSearchEntry(spec.key)!!
            assertEquals(
                "${spec.key} spec/app destination mismatch",
                entry.destination,
                FeatureCatalog.destinationFor(spec.key),
            )
        }
    }

    @Test
    fun installStatusAggregationAndTargetPackageFiltering() {
        assertEquals(
            AppInstallStatus(loading = false, installed = true),
            aggregateInstallStatus(listOf(AppInstallStatus(loading = false, installed = true))),
        )
        assertEquals(
            AppInstallStatus(loading = false, installed = true),
            aggregateInstallStatus(
                listOf(
                    AppInstallStatus(loading = false, installed = false),
                    AppInstallStatus(loading = true, installed = false),
                    AppInstallStatus(loading = false, installed = true),
                ),
            ),
        )
        assertEquals(
            AppInstallStatus(loading = true, installed = false),
            aggregateInstallStatus(
                listOf(
                    AppInstallStatus(loading = false, installed = false),
                    AppInstallStatus(loading = true, installed = false),
                ),
            ),
        )
        assertEquals(
            AppInstallStatus(loading = false, installed = false),
            aggregateInstallStatus(
                listOf(
                    AppInstallStatus(loading = false, installed = false),
                    AppInstallStatus(loading = false, installed = false),
                ),
            ),
        )
        assertEquals(
            AppInstallStatus(loading = false, installed = true),
            aggregateInstallStatus(emptyList()),
        )
        assertEquals(
            listOf("com.a", "com.b"),
            realTargetPackages(listOf("", "  ", "*", "system", "com.a", "com.a", "com.b")),
        )
    }

    @Test
    fun partialMissingPackagesOnlyReportsPartiallyMissingComponents() {
        val installed = AppInstallStatus(loading = false, installed = true)
        val missing = AppInstallStatus(loading = false, installed = false)
        val loading = AppInstallStatus(loading = true, installed = false)

        assertTrue(partialMissingPackages(emptyList()).isEmpty())
        assertTrue(partialMissingPackages(listOf("com.a" to installed)).isEmpty())
        assertTrue(partialMissingPackages(listOf("com.a" to missing)).isEmpty())
        assertTrue(
            partialMissingPackages(listOf("com.a" to installed, "com.b" to installed)).isEmpty(),
        )
        assertTrue(
            partialMissingPackages(listOf("com.a" to missing, "com.b" to missing)).isEmpty(),
        )
        assertTrue(
            partialMissingPackages(listOf("com.a" to installed, "com.b" to loading)).isEmpty(),
        )
        assertEquals(
            listOf("com.b"),
            partialMissingPackages(listOf("com.a" to installed, "com.b" to missing)),
        )
        assertEquals(
            listOf("com.b", "com.d"),
            partialMissingPackages(
                listOf(
                    "com.a" to installed,
                    "com.b" to missing,
                    "com.c" to installed,
                    "com.d" to missing,
                ),
            ),
        )

        val phone = FeatureCatalog["app.phone"]!!
        val componentPackages = phone.sections.mapNotNull { it.componentPackage }.distinct()
        assertTrue(
            partialMissingPackages(componentPackages.map { it to installed }).isEmpty(),
        )
        val partialPhone = componentPackages.mapIndexed { index, pkg ->
            pkg to if (index == 0) installed else missing
        }
        assertEquals(
            componentPackages.drop(1),
            partialMissingPackages(partialPhone),
        )
    }

    @Test
    fun compactGroupingKeepsRelatedEntriesTogetherWithoutChangingScope() {
        val multitask = FeatureCatalog[KEY_MULTITASK_HOME]!!
        assertEquals(1, multitask.sections.size)
        assertEquals(0, multitask.sections.single().titleRes)
        assertEquals(
            listOf(HomeKeys.SHOW_DRAWER_TITLES_IN_NO_WORD, HomeKeys.HIDE_RECENTS_WORLD_CIRCULATE),
            multitask.sections.single().specs.map { it.key },
        )

        val connect = FeatureCatalog[KEY_DEVICE_CONNECT]!!
        assertEquals(2, connect.sections.size)
        assertEquals(0, connect.sections[0].titleRes)
        assertEquals(
            listOf(KEY_CROSS_DEVICE, KEY_MIRROR, KEY_DEVICE_CENTER, KEY_CARLINK),
            connect.sections[0].specs.map { it.key },
        )
        assertTrue(connect.sections[0].specs.all { it.type == OptionType.ARROW })
        assertEquals(
            listOf(MiShareKeys.NO_AUTO_TURN_OFF),
            connect.sections[1].specs.map { it.key },
        )

        val appearance = FeatureCatalog[KEY_APPEARANCE]!!
        assertEquals(1, appearance.sections.size)
        assertEquals(listOf(KEY_GLASS, KEY_CC_RADIUS), appearance.sections.single().specs.map { it.key })
    }

    @Test
    fun missingComponentDisplayNamesPreferSectionTitleThenAppLabelThenPackage() {
        assertEquals(
            listOf("通话服务"),
            missingComponentDisplayNames(
                missingPackages = listOf("com.android.phone"),
                sectionTitleByPackage = mapOf("com.android.phone" to " 通话服务 "),
                appLabelByPackage = mapOf("com.android.phone" to "电话服务"),
            ),
        )
        assertEquals(
            listOf("下载管理界面"),
            missingComponentDisplayNames(
                missingPackages = listOf("com.android.providers.downloads.ui"),
                sectionTitleByPackage = mapOf("com.android.providers.downloads.ui" to "  "),
                appLabelByPackage = mapOf("com.android.providers.downloads.ui" to " 下载管理界面 "),
            ),
        )
        assertEquals(
            listOf("com.a", "com.b"),
            missingComponentDisplayNames(
                missingPackages = listOf("com.a", "com.b"),
                sectionTitleByPackage = emptyMap(),
                appLabelByPackage = mapOf("com.a" to "", "com.b" to " com.b "),
            ),
        )
        assertEquals(
            listOf("电话服务", "com.c"),
            missingComponentDisplayNames(
                missingPackages = listOf("com.a", "com.b", "com.c", "com.a"),
                sectionTitleByPackage = mapOf("com.b" to "电话服务"),
                appLabelByPackage = mapOf("com.a" to "电话服务", "com.c" to "  "),
            ),
        )

        val phone = FeatureCatalog["app.phone"]!!
        val titleByPackage = buildMap<String, Int> {
            phone.sections.forEach { section ->
                val packageName = section.componentPackage?.takeIf { it.isNotBlank() } ?: return@forEach
                if (section.titleRes != 0 && packageName !in this) put(packageName, section.titleRes)
            }
        }
        assertEquals(
            mapOf(
                "com.android.phone" to R.string.phone_section_call_service,
                "com.android.incallui" to R.string.phone_section_incall_ui,
            ),
            titleByPackage,
        )
    }

    @Test
    fun relatedJumpIsExplicitSectionAttributeIndependentOfTitle() {
        assertFalse(
            CatalogSection(
                titleRes = R.string.section_related_settings,
                specs = emptyList(),
            ).isRelatedJump,
        )
        assertTrue(
            CatalogSection(
                titleRes = 12345,
                specs = emptyList(),
                isRelatedJump = true,
            ).isRelatedJump,
        )
        assertFalse(
            HookSection(
                titleRes = R.string.section_related_settings,
                specs = emptyList(),
            ).isRelatedJump,
        )
        assertTrue(
            HookSection(
                titleRes = 12345,
                specs = emptyList(),
                isRelatedJump = true,
            ).isRelatedJump,
        )

        val relatedSections = FeatureCatalog.pages.flatMap { page ->
            page.sections.filter { it.isRelatedJump }.map { page.id to it }
        }
        assertEquals(
            setOf(KEY_CONTROL_CENTER, KEY_VOLUME_SOUND, KEY_VOICE_TRIGGER),
            relatedSections.map { it.first }.toSet(),
        )
        assertEquals(3, relatedSections.size)
        assertTrue(relatedSections.all { it.second.titleRes == R.string.section_related_settings })

        assertTrue(
            FeatureCatalog[KEY_APPEARANCE]!!.sections.none { it.isRelatedJump },
        )
        val ccVolumeKey = PercentLocation.entryKey(PercentLocation.CC_VOLUME)
        val volumeSliderSections = FeatureCatalog[KEY_CONTROL_CENTER]!!.sections.filter { section ->
            !section.isRelatedJump && section.specs.any { it.key == ccVolumeKey }
        }
        assertTrue(volumeSliderSections.isNotEmpty())
        val voiceNormalSections = FeatureCatalog[KEY_VOICE_TRIGGER]!!.sections.filter { !it.isRelatedJump }
        assertTrue(voiceNormalSections.isNotEmpty())
        val connectSections = FeatureCatalog[KEY_DEVICE_CONNECT]!!.sections
        assertTrue(connectSections.none { it.isRelatedJump })
    }

    @Test
    fun availabilityPackagesSeparateIconPackageAndKeepPageConsistency() {
        val phoneEntry = FeatureCatalog.appSearchEntry("app.phone")!!
        assertEquals("com.android.phone", phoneEntry.iconPackage)
        assertEquals(
            setOf("com.android.phone", "com.android.incallui"),
            realTargetPackages(phoneEntry.packageNames).toSet(),
        )
        val phonePage = FeatureCatalog["app.phone"]!!
        val incallSection = phonePage.sections.first { it.componentPackage == "com.android.incallui" }
        val callServiceSection = phonePage.sections.first { it.componentPackage == "com.android.phone" }
        incallSection.specs.forEach { spec ->
            assertEquals(listOf("com.android.incallui"), FeatureCatalog.availabilityPackages(spec.key))
        }
        callServiceSection.specs.forEach { spec ->
            assertEquals(listOf("com.android.phone"), FeatureCatalog.availabilityPackages(spec.key))
        }

        val downloadsEntry = FeatureCatalog.appSearchEntry("app.downloads")!!
        assertEquals(DownloadsUiKeys.TARGET_PACKAGE, downloadsEntry.iconPackage)
        assertEquals(
            setOf(DownloadsKeys.TARGET_PACKAGE, DownloadsUiKeys.TARGET_PACKAGE),
            realTargetPackages(downloadsEntry.packageNames).toSet(),
        )
        assertEquals(
            listOf(DownloadsKeys.TARGET_PACKAGE),
            FeatureCatalog.availabilityPackages(DownloadsKeys.BLOCK_XL_DOWNLOAD),
        )
        assertEquals(
            listOf(DownloadsUiKeys.TARGET_PACKAGE),
            FeatureCatalog.availabilityPackages(DownloadsUiKeys.SHOW_FULL_LINK),
        )

        FeatureCatalog.appSearchEntries.forEach { entry ->
            val page = FeatureCatalog[entry.destination.pageId]!!
            val entryPackages = realTargetPackages(entry.availabilityPackages).toSet()
            val expectedScope = pageScopePackages(page.appPackages, page.sections)
            assertEquals(page.id, expectedScope, entry.availabilityPackages)
            assertTrue(entryPackages.isNotEmpty())
            page.sections.forEach { section ->
                section.specs.filter { it.type != OptionType.ARROW }.forEach { spec ->
                    val availability = FeatureCatalog.availabilityPackages(spec.key)
                    assertTrue("${spec.key} has no availability packages", availability.isNotEmpty())
                    assertTrue(
                        "${spec.key} availability $availability not in page packages $entryPackages",
                        entryPackages.containsAll(availability),
                    )
                }
            }
        }

        val nonAppLeaf = specs.first { spec ->
            val owner = FeatureCatalog.ownerOf(spec.key) ?: return@first false
            spec.type != OptionType.ARROW &&
                FeatureCatalog.appSearchEntry(owner.id) == null
        }
        assertEquals(
            realTargetPackages(nonAppLeaf.targetPackages),
            FeatureCatalog.availabilityPackages(nonAppLeaf.key),
        )
    }

    @Test
    fun linkedJumpEntriesFollowFinalDestinationAvailability() {
        fun status(packages: List<String>, installed: Set<String>) =
            aggregateInstallStatus(
                packages.map { pkg -> AppInstallStatus(loading = false, installed = pkg in installed) },
            )

        val crossPageJumps = specs.filter { spec ->
            if (spec.type != OptionType.ARROW) return@filter false
            val owner = FeatureCatalog.ownerOf(spec.key) ?: return@filter false
            val destination = FeatureCatalog.destinationFor(spec.key) ?: return@filter false
            destination.pageId != owner.id
        }
        assertTrue("expected cross-page jump entries", crossPageJumps.isNotEmpty())
        crossPageJumps.forEach { spec ->
            val destination = FeatureCatalog.destinationFor(spec.key)!!
            assertEquals(
                "${spec.key} should follow ${destination.pageId}",
                FeatureCatalog.pageAvailabilityPackages(destination.pageId),
                FeatureCatalog.availabilityPackages(spec.key),
            )
        }

        val barrageEntry = FeatureCatalog.appSearchEntry(KEY_BARRAGE)!!
        assertEquals(listOf("com.xiaomi.barrage"), barrageEntry.availabilityPackages)
        assertEquals(barrageEntry.availabilityPackages, FeatureCatalog.availabilityPackages(KEY_BARRAGE))
        assertFalse(status(FeatureCatalog.availabilityPackages(KEY_BARRAGE), emptySet()).installed)
        assertTrue(status(FeatureCatalog.availabilityPackages(KEY_BARRAGE), setOf("com.xiaomi.barrage")).installed)

        val voiceAssistEntry = FeatureCatalog.appSearchEntry("app.voiceassist")!!
        assertEquals(listOf("com.miui.voiceassist"), voiceAssistEntry.availabilityPackages)
        assertEquals(
            voiceAssistEntry.availabilityPackages,
            FeatureCatalog.availabilityPackages(KEY_VOICE_ASSIST_PAGE),
        )
        assertFalse(
            status(
                FeatureCatalog.availabilityPackages(KEY_VOICE_ASSIST_PAGE),
                setOf(VoiceTriggerKeys.TARGET_PACKAGE),
            ).installed,
        )
        assertTrue(
            status(
                FeatureCatalog.availabilityPackages(KEY_VOICE_ASSIST_PAGE),
                setOf("com.miui.voiceassist"),
            ).installed,
        )
        assertEquals(
            listOf(VoiceTriggerKeys.TARGET_PACKAGE),
            FeatureCatalog.availabilityPackages(KEY_VOICE_TRIGGER),
        )
    }

    @Test
    fun iconPackageIsSeparatedFromFunctionalScopeAndPageAvailability() {
        val functionPackage = "com.example.function"
        val iconPackage = "com.example.icon"
        val page = CatalogPage(
            id = "synthetic_scope",
            titleRes = 1,
            sections = listOf(
                CatalogSection(
                    titleRes = 0,
                    specs = listOf(
                        OptionSpec(
                            key = "synthetic_switch",
                            type = OptionType.SWITCH,
                            titleRes = 1,
                            targetPackages = listOf(functionPackage),
                        ),
                    ),
                ),
            ),
        )
        val scope = pageScopePackages(page.appPackages, page.sections)
        assertEquals(listOf(functionPackage), scope)
        assertFalse(scope.contains(iconPackage))
        assertEquals(
            listOf("com.explicit"),
            pageScopePackages(listOf("", "*", "system", "com.explicit", "com.explicit"), page.sections),
        )

        val entry = CatalogAppSearchEntry(
            destination = CatalogDestination(page.id),
            titleRes = 1,
            iconPackage = iconPackage,
            packageNames = scope,
            availabilityPackages = scope,
            aliases = emptyList(),
            featureCount = 1,
        )
        fun pageStatus(installed: Set<String>) = aggregateInstallStatus(
            entry.availabilityPackages.map { pkg ->
                AppInstallStatus(loading = false, installed = pkg in installed)
            },
        )
        assertFalse("icon-only install must not unlock page", pageStatus(setOf(iconPackage)).installed)
        assertFalse(pageStatus(emptySet()).installed)
        assertTrue(pageStatus(setOf(functionPackage)).installed)
        assertTrue(pageStatus(setOf(iconPackage, functionPackage)).installed)
    }

    @Test
    fun singleAppDetailRefreshTracksOnlyOwnPackages() {
        val phoneEntry = FeatureCatalog.appSearchEntry("app.phone")!!
        val phoneTracking = FeatureCatalog.pageTrackingPackages("app.phone")
        assertEquals(
            setOf("com.android.phone", "com.android.incallui", phoneEntry.iconPackage),
            phoneTracking.toSet(),
        )
        assertFalse(phoneTracking.contains("com.android.camera"))
        assertEquals(
            emptyList<String>(),
            FeatureCatalog.pageTrackingPackages(KEY_SYSTEM_APPS),
        )
        assertEquals(emptyList<String>(), FeatureCatalog.pageTrackingPackages("unknown"))

        assertTrue(FeatureCatalog.appTrackingPackages.containsAll(FeatureCatalog.appAvailabilityPackages))
        assertTrue(FeatureCatalog.appTrackingPackages.containsAll(FeatureCatalog.appIconPackages))
        FeatureCatalog.appSearchEntries.forEach { entry ->
            val tracking = FeatureCatalog.pageTrackingPackages(entry.destination.pageId)
            assertTrue(entry.destination.pageId, tracking.containsAll(entry.availabilityPackages))
            assertTrue(entry.destination.pageId, tracking.contains(entry.iconPackage))
            assertTrue(FeatureCatalog.appTrackingPackages.containsAll(tracking))
        }
    }

    @Test
    fun multiPackageAppsSupportPartialInstallPerFeature() {
        fun status(packages: List<String>, installed: Set<String>) =
            aggregateInstallStatus(
                packages.map { pkg -> AppInstallStatus(loading = false, installed = pkg in installed) },
            )

        val phoneEntry = FeatureCatalog.appSearchEntry("app.phone")!!
        val phoneRowPackages = realTargetPackages(phoneEntry.packageNames)
        val incallOnly = setOf("com.android.incallui")
        assertTrue(status(phoneRowPackages, incallOnly).installed)
        FeatureCatalog["app.phone"]!!.sections
            .first { it.componentPackage == "com.android.incallui" }
            .specs.forEach { spec ->
                assertTrue(status(FeatureCatalog.availabilityPackages(spec.key), incallOnly).installed)
            }
        FeatureCatalog["app.phone"]!!.sections
            .first { it.componentPackage == "com.android.phone" }
            .specs.forEach { spec ->
                assertFalse(status(FeatureCatalog.availabilityPackages(spec.key), incallOnly).installed)
            }

        val downloadsEntry = FeatureCatalog.appSearchEntry("app.downloads")!!
        val downloadPackages = realTargetPackages(downloadsEntry.packageNames)
        assertTrue(status(downloadPackages, setOf(DownloadsKeys.TARGET_PACKAGE)).installed)
        assertTrue(
            status(
                FeatureCatalog.availabilityPackages(DownloadsKeys.BLOCK_XL_DOWNLOAD),
                setOf(DownloadsKeys.TARGET_PACKAGE),
            ).installed,
        )
        assertFalse(
            status(
                FeatureCatalog.availabilityPackages(DownloadsUiKeys.SHOW_FULL_LINK),
                setOf(DownloadsKeys.TARGET_PACKAGE),
            ).installed,
        )
        assertTrue(
            status(
                FeatureCatalog.availabilityPackages(DownloadsUiKeys.SHOW_FULL_LINK),
                setOf(DownloadsUiKeys.TARGET_PACKAGE),
            ).installed,
        )
        assertFalse(
            status(
                FeatureCatalog.availabilityPackages(DownloadsKeys.BLOCK_XL_DOWNLOAD),
                setOf(DownloadsUiKeys.TARGET_PACKAGE),
            ).installed,
        )

        downloadsEntry.let { entry ->
            val none = emptySet<String>()
            assertFalse(status(downloadPackages, none).installed)
            FeatureCatalog[entry.destination.pageId]!!.sections
                .flatMap { it.specs }
                .filter { it.type != OptionType.ARROW }
                .forEach { spec ->
                    assertFalse(
                        "${spec.key} should be unavailable with no app package installed",
                        status(FeatureCatalog.availabilityPackages(spec.key), none).installed,
                    )
                }
        }
    }

    @Test
    fun catalogDerivationIsIndependentOfDeclarationOrder() {
        val reversed = FeatureCatalogData(featureSpecs().reversed())
        assertEquals(FeatureCatalog.rootGroups, reversed.rootGroups)
        assertEquals(FeatureCatalog.pages, reversed.pages)
        assertEquals(FeatureCatalog.searchLabels, reversed.searchLabels)
        assertEquals(FeatureCatalog.featureCountByPage, reversed.featureCountByPage)
        assertEquals(FeatureCatalog.appSearchEntries, reversed.appSearchEntries)

        specs.forEach { spec ->
            assertEquals(spec.key, FeatureCatalog.ownerOf(spec.key), reversed.ownerOf(spec.key))
            assertEquals(spec.key, FeatureCatalog.destinationFor(spec.key), reversed.destinationFor(spec.key))
        }
        FeatureCatalog.pages.forEach { page ->
            assertEquals(page.id, FeatureCatalog.pageTitlePath(page.id), reversed.pageTitlePath(page.id))
            assertEquals(page.id, FeatureCatalog.restartPackages(page.id), reversed.restartPackages(page.id))
        }
    }
}
