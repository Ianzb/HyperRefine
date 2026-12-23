package cn.ianzb.hyperrefine.ui.screen.features

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.aod.AodKeys
import cn.ianzb.hyperrefine.hook.connect.BluetoothHighestSampleRateHook
import cn.ianzb.hyperrefine.hook.device.DeviceType
import cn.ianzb.hyperrefine.hook.downloads.DownloadsKeys
import cn.ianzb.hyperrefine.hook.externalstorage.ExternalStorageExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.SplitScreenKeys
import cn.ianzb.hyperrefine.hook.downloadsui.DownloadsUiKeys
import cn.ianzb.hyperrefine.hook.home.HomeExtraKeys
import cn.ianzb.hyperrefine.hook.home.HomeKeys
import cn.ianzb.hyperrefine.hook.mishare.MiShareKeys
import cn.ianzb.hyperrefine.hook.nfc.NfcKeys
import cn.ianzb.hyperrefine.hook.notification.NotificationKeys
import cn.ianzb.hyperrefine.hook.phone.PhoneKeys
import cn.ianzb.hyperrefine.hook.settings.DeviceNameBypassKeys
import cn.ianzb.hyperrefine.hook.settings.SettingsExtraKeys
import cn.ianzb.hyperrefine.hook.sogou.FullImeListKeys
import cn.ianzb.hyperrefine.hook.sogou.ImeExtraKeys
import cn.ianzb.hyperrefine.hook.sogou.SogouImeKeys
import cn.ianzb.hyperrefine.hook.systemserver.SystemServerExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.CcTileTiltHook
import cn.ianzb.hyperrefine.hook.systemui.VolumeTimerHook
import cn.ianzb.hyperrefine.hook.systemui.controlcenter.ControlCenterExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.glass.CcGlassKeys
import cn.ianzb.hyperrefine.hook.systemui.lockscreen.LockScreenExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.notification.NotificationExtraKeys
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.volume.MediaVolumeStepsKeys
import cn.ianzb.hyperrefine.hook.voiceassist.VoiceAssistImeKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarExtraKeys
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
            StatusBarExtraKeys.MOBILE_TYPE_TEXT_CUSTOM to StatusBarIconRegistry.MOBILE,
            StatusBarExtraKeys.BATTERY_HIDE_ICON to StatusBarIconRegistry.BATTERY,
            StatusBarExtraKeys.BATTERY_HIDE_DIGITAL to StatusBarIconRegistry.BATTERY,
            StatusBarExtraKeys.BATTERY_HIDE_PERCENT_MARK to StatusBarIconRegistry.BATTERY,
            StatusBarExtraKeys.BATTERY_HIDE_CHARGE to StatusBarIconRegistry.BATTERY,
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
        assertEquals(listOf("com.android.systemui"), FeatureCatalog.restartPackages(KEY_STATUS_BAR_ROOT))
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
                listOf("com.miui.securitycenter", "com.miui.guardprovider", "com.xiaomi.trustservice", "com.miui.analytics", "com.android.settings"),
            ),
            actual,
        )
        assertEquals(33, groups.sumOf { it.rows.size })
    }

    @Test
    fun appSearchEntriesReflectRowsAndAppPages() {
        val page = FeatureCatalog[KEY_SYSTEM_APPS]!!
        val rows = page.appGroups.flatMap { it.rows }
        assertEquals(33, FeatureCatalog.appSearchEntries.size)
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
    fun featureCountUsesIndependentExpectedTotalsForSubpageTrees() {
        assertEquals(
            4,
            FeatureCatalog["app.securitycenter"]!!.sections
                .flatMap { it.specs }
                .count { it.type != OptionType.ARROW },
        )
        assertEquals(46, FeatureCatalog.featureCountByPage["app.securitycenter"])
        assertEquals(10, FeatureCatalog.featureCountByPage["app.sc.sec_settings"])
        assertEquals(7, FeatureCatalog.featureCountByPage["app.sc.video"])
        assertEquals(2, FeatureCatalog.featureCountByPage["app.sc.app_list"])

        val scEntry = FeatureCatalog.appSearchEntries.first { it.destination.pageId == "app.securitycenter" }
        assertEquals(46, scEntry.featureCount)

        assertEquals(3, FeatureCatalog.featureCountByPage["app.phone"])
        assertEquals(4, FeatureCatalog.featureCountByPage[KEY_BARRAGE])
    }

    @Test
    fun countCatalogFeatureLeavesRecursesOwnedTreeDeduplicatesAndSkipsCrossCategoryJumps() {
        fun sw(key: String) = OptionSpec(key = key, type = OptionType.SWITCH, titleRes = 1)
        fun arrow(key: String) = OptionSpec(key = key, type = OptionType.ARROW, titleRes = 1)
        val pages = listOf(
            CatalogPage(
                id = "root",
                titleRes = 1,
                sections = listOf(
                    CatalogSection(
                        titleRes = 1,
                        specs = listOf(sw("shared"), sw("root_only"), arrow("external_page")),
                    ),
                    CatalogSection(
                        titleRes = 2,
                        isRelatedJump = true,
                        specs = listOf(sw("cross_category_link"), arrow("related_jump")),
                    ),
                ),
            ),
            CatalogPage(
                id = "child",
                titleRes = 3,
                parentId = "root",
                sections = listOf(
                    CatalogSection(titleRes = 1, specs = listOf(sw("shared"), sw("child_only"))),
                ),
            ),
            CatalogPage(
                id = "grandchild",
                titleRes = 4,
                parentId = "child",
                sections = listOf(CatalogSection(titleRes = 1, specs = listOf(sw("grandchild_only")))),
            ),
            CatalogPage(
                id = "external_page",
                titleRes = 5,
                parentId = "elsewhere",
                sections = listOf(
                    CatalogSection(titleRes = 1, specs = listOf(sw("external_a"), sw("external_b"))),
                ),
            ),
        )
        assertEquals(4, countCatalogFeatureLeaves(pages, "root"))
        assertEquals(3, countCatalogFeatureLeaves(pages, "child"))
        assertEquals(1, countCatalogFeatureLeaves(pages, "grandchild"))
        assertEquals(0, countCatalogFeatureLeaves(pages, "missing"))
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
        assertEquals(2, page!!.sections.size)
        assertEquals(R.string.lockscreen_section_features, page.sections[0].titleRes)
        assertEquals(
            listOf(LockScreenExtraKeys.BLE_UNLOCK_TOAST_HIDE),
            page.sections[0].specs.map { it.key },
        )
        assertEquals(R.string.aod_section_display, page.sections[1].titleRes)
        assertEquals(
            listOf(KEY_AOD_FULL, KEY_AOD_BATTERY, KEY_AOD_BOTTOM_ICONS, AodKeys.UNLOCK_AI_WALLPAPER),
            page.sections[1].specs.map { it.key },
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
        assertEquals(3, multitask.sections.size)
        assertEquals(
            listOf(
                R.string.home_section_appearance,
                R.string.home_section_behavior,
                R.string.home_section_recents,
            ),
            multitask.sections.map { it.titleRes },
        )
        assertEquals(
            listOf(HomeExtraKeys.APPEARANCE),
            multitask.sections[0].specs.map { it.key },
        )
        assertEquals(
            listOf(HomeKeys.SHOW_DRAWER_TITLES_IN_NO_WORD, HomeExtraKeys.ALLOW_ROTATION),
            multitask.sections[1].specs.map { it.key },
        )
        assertEquals(
            listOf(HomeKeys.HIDE_RECENTS_WORLD_CIRCULATE),
            multitask.sections[2].specs.map { it.key },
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
    fun missingComponentDisplayNamesUseShortNamesAndNeverExposePackageNames() {
        assertEquals(
            listOf("电话服务"),
            missingComponentDisplayNames(
                missingPackages = listOf("com.android.phone"),
                shortNameByPackage = mapOf("com.android.phone" to " 电话服务 "),
                sectionTitleByPackage = mapOf("com.android.phone" to "通话服务分区"),
            ),
        )
        assertEquals(
            listOf("通话界面"),
            missingComponentDisplayNames(
                missingPackages = listOf("com.android.incallui"),
                shortNameByPackage = mapOf("com.android.incallui" to "  "),
                sectionTitleByPackage = mapOf("com.android.incallui" to " 通话界面 "),
            ),
        )
        assertTrue(
            missingComponentDisplayNames(
                missingPackages = listOf("com.unknown.a", "com.unknown.b"),
                shortNameByPackage = mapOf("com.unknown.a" to "com.unknown.a", "com.unknown.b" to ""),
                sectionTitleByPackage = emptyMap(),
            ).isEmpty(),
        )
        assertEquals(
            listOf("电话服务"),
            missingComponentDisplayNames(
                missingPackages = listOf("com.android.phone", "com.unknown", "com.android.phone"),
                shortNameByPackage = mapOf("com.android.phone" to "电话服务", "com.unknown" to "  "),
                sectionTitleByPackage = mapOf("com.unknown" to "com.unknown"),
            ),
        )
        assertEquals(R.string.sogou_ime_title, shortPackageNameRes("com.sohu.inputmethod.sogou.xiaomi"))
        assertEquals(R.string.voice_assist_ime_title, shortPackageNameRes("com.xiaomi.type"))
        assertNull(shortPackageNameRes("com.unknown.app"))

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
    fun imePageSharesUnifiedAvailabilityPackagesAndRefreshTracking() {
        val imePage = FeatureCatalog[KEY_IME]!!
        val sogouKeys = listOf(
            KEY_SOGOU_IME_GLASS,
            KEY_SOGOU_IME_BLUR_RADIUS,
            KEY_SOGOU_IME_CORNER_RADIUS,
            ImeExtraKeys.MIUI_BOTTOM_STYLE,
            FullImeListKeys.MASTER,
            FullImeListKeys.SYSTEM_SIDE,
            FullImeListKeys.IME_SIDE_LIST,
            FullImeListKeys.IME_HEIGHT_UNLOCK,
        )
        for (key in sogouKeys) {
            assertEquals(
                "IME page spec $key must gate on Sogou IME availability",
                listOf(SogouImeKeys.PKG_SOGOU_IME),
                FeatureCatalog.availabilityPackages(key),
            )
        }
        assertEquals(
            listOf(VoiceAssistImeKeys.PKG_VOICE_ASSIST_IME),
            FeatureCatalog.availabilityPackages(KEY_VOICE_ASSIST_IME_GLOBAL_MATERIAL),
        )
        assertEquals(
            listOf("com.miui.phrase"),
            FeatureCatalog.availabilityPackages(KEY_PHRASE_UNLOCK_LIMIT),
        )

        val imeTracking = FeatureCatalog.pageTrackingPackages(KEY_IME)
        assertTrue("IME page must refresh Sogou install state on resume", imeTracking.contains(SogouImeKeys.PKG_SOGOU_IME))
        assertTrue("IME page must refresh voice assist IME state", imeTracking.contains(VoiceAssistImeKeys.PKG_VOICE_ASSIST_IME))
        assertFalse(imeTracking.contains("system"))

        assertTrue(FeatureCatalog.searchTrackingPackages.containsAll(FeatureCatalog.appTrackingPackages))
        val missingFromSearchRefresh = FeatureCatalog.pages
            .flatMap { it.sections }
            .flatMap { it.specs }
            .flatMap { FeatureCatalog.availabilityPackages(it.key) }
            .distinct()
            .filter { it !in FeatureCatalog.searchTrackingPackages }
        assertTrue("search refresh misses availability packages: $missingFromSearchRefresh", missingFromSearchRefresh.isEmpty())
        assertTrue(imePage.sections.none { it.isRelatedJump })
    }

    @Test
    fun controlCenterSeparatesTileExtensionsFromInteractionEffects() {
        val cc = FeatureCatalog[KEY_CONTROL_CENTER]!!
        val tileExtSection = cc.sections.first { section ->
            section.specs.any { it.key == ControlCenterExtraKeys.STOCK_TILES_COMPLETE }
        }
        assertEquals(
            setOf(ControlCenterExtraKeys.STOCK_TILES_COMPLETE, ControlCenterExtraKeys.GMS_TILE),
            tileExtSection.specs.map { it.key }.toSet(),
        )
        val tileEffectSection = cc.sections.first { section ->
            section.specs.any { it.key == CcTileTiltHook.KEY }
        }
        assertFalse(tileEffectSection.specs.any { it.key == ControlCenterExtraKeys.STOCK_TILES_COMPLETE })
        assertTrue(tileEffectSection.specs.any { it.key == CcGlassKeys.CARD_PRESS_LIGHT })
        assertTrue(tileEffectSection.specs.any { it.key == ControlCenterExtraKeys.TILE_AUTO_COLLAPSE })
        assertTrue(tileEffectSection.specs.any { it.key == ControlCenterExtraKeys.EXTRA_DIM_ICON_FIX })
        assertFalse(tileExtSection.specs.any { it.key == ControlCenterExtraKeys.EXTRA_DIM_ICON_FIX })
        assertEquals(R.string.section_cc_tile_effects, tileEffectSection.titleRes)
        val extraDimSpec = tileEffectSection.specs.first { it.key == ControlCenterExtraKeys.EXTRA_DIM_ICON_FIX }
        assertEquals(listOf("com.android.systemui"), extraDimSpec.targetPackages)
        assertFalse(extraDimSpec.defaultBoolean)
        assertTrue(extraDimSpec.showStatus)

        val ccBrightnessKey = PercentLocation.entryKey(PercentLocation.CC_BRIGHTNESS)
        val sliderSection = cc.sections.first { section ->
            section.specs.any { it.key == ccBrightnessKey }
        }
        assertEquals(
            setOf(ccBrightnessKey, PercentLocation.entryKey(PercentLocation.CC_VOLUME)),
            sliderSection.specs.map { it.key }.toSet(),
        )
        assertFalse(sliderSection.specs.any { it.key == NotificationExtraKeys.MEDIA_CUSTOM_ACTIONS_UNLOCK })

        val windowPage = FeatureCatalog[KEY_WINDOW_MANAGER]!!
        val bubbleSection = windowPage.sections.first { section ->
            section.specs.any { it.key == SystemServerExtraKeys.FREEFORM_BUBBLE }
        }
        assertTrue(bubbleSection.specs.any { it.key == SecurityCenterExtraKeys.BUBBLE_SETTINGS_RELAX })
    }

    @Test
    fun brightnessIconToggleLivesInBrightnessDetailPageAndSearchTracksIt() {
        val cc = FeatureCatalog[KEY_CONTROL_CENTER]!!
        assertTrue(
            cc.sections.flatMap { it.specs }.none {
                it.key == ControlCenterExtraKeys.BRIGHTNESS_ICON_AUTO_TOGGLE
            },
        )
        val brightnessPageId = PercentLocation.entryKey(PercentLocation.CC_BRIGHTNESS)
        assertEquals(
            brightnessPageId,
            FeatureCatalog.ownerOf(ControlCenterExtraKeys.BRIGHTNESS_ICON_AUTO_TOGGLE)?.id,
        )
        val brightnessPage = FeatureCatalog[brightnessPageId]!!
        val iconSection = brightnessPage.sections.first { section ->
            section.specs.any { it.key == ControlCenterExtraKeys.BRIGHTNESS_ICON_AUTO_TOGGLE }
        }
        assertEquals(R.string.cc_brightness_icon_section, iconSection.titleRes)
        assertEquals(
            listOf(ControlCenterExtraKeys.BRIGHTNESS_ICON_AUTO_TOGGLE),
            iconSection.specs.map { it.key },
        )

        val destination = FeatureCatalog.destinationFor(ControlCenterExtraKeys.BRIGHTNESS_ICON_AUTO_TOGGLE)!!
        assertEquals(brightnessPageId, destination.pageId)
        assertEquals(ControlCenterExtraKeys.BRIGHTNESS_ICON_AUTO_TOGGLE, destination.searchTarget)
        assertTrue("com.android.systemui" in FeatureCatalog.pageTrackingPackages(brightnessPageId))
        assertTrue("com.android.systemui" in FeatureCatalog.searchTrackingPackages)
        val labelPath = FeatureCatalog.searchLabels[ControlCenterExtraKeys.BRIGHTNESS_ICON_AUTO_TOGGLE].orEmpty()
        assertTrue(labelPath.isNotEmpty() && labelPath.size <= 4)
        assertTrue(R.string.appearance_cc_brightness in labelPath)
    }

    @Test
    fun percentStyleDetailPagesKeepCatalogSectionsComplete() {
        val ccBrightnessPage = FeatureCatalog[PercentLocation.entryKey(PercentLocation.CC_BRIGHTNESS)]!!
        assertEquals(
            setOf(
                PercentLocation.masterKey(PercentLocation.CC_BRIGHTNESS),
                "${PercentLocation.CC_BRIGHTNESS}_font_size",
                "${PercentLocation.CC_BRIGHTNESS}_font_weight",
                "${PercentLocation.CC_BRIGHTNESS}_follow_icon",
                PercentLocation.positionKey(PercentLocation.CC_BRIGHTNESS),
            ),
            ccBrightnessPage.sections.first().specs.map { it.key }.toSet(),
        )
        val ccVolumePage = FeatureCatalog[PercentLocation.entryKey(PercentLocation.CC_VOLUME)]!!
        assertEquals(
            setOf(
                PercentLocation.masterKey(PercentLocation.CC_VOLUME),
                "${PercentLocation.CC_VOLUME}_font_size",
                "${PercentLocation.CC_VOLUME}_font_weight",
                "${PercentLocation.CC_VOLUME}_follow_icon",
                PercentLocation.positionKey(PercentLocation.CC_VOLUME),
            ),
            ccVolumePage.sections.single().specs.map { it.key }.toSet(),
        )
        val sideVolumePage = FeatureCatalog[PercentLocation.entryKey(PercentLocation.SIDE_VOLUME)]!!
        assertEquals(4, sideVolumePage.sections.size)
        assertEquals(
            setOf(
                PercentLocation.masterKey(PercentLocation.SIDE_VOLUME),
                SIDE_INSIDE_KEY,
                SIDE_LONGPRESS_KEY,
            ),
            sideVolumePage.sections.first().specs.map { it.key }.toSet(),
        )
    }

    @Test
    fun resolveOptionAvailabilityMatchesDetailAndSearchRulesInOnePass() {
        val padOnly = setOf(DeviceType.PAD, DeviceType.FOLD)
        val installedPhone = listOf(AppInstallStatus(loading = false, installed = true))

        val phoneUnsupported = resolveOptionAvailability(
            targets = listOf("pkg"),
            statuses = installedPhone,
            shortNames = listOf("某应用"),
            deviceScope = padOnly,
            currentDeviceType = DeviceType.PHONE,
        )
        assertFalse(phoneUnsupported.available)
        assertEquals(OptionUnavailableKind.DEVICE_SCOPE, phoneUnsupported.kind)
        assertEquals(R.string.option_unavailable_device_pad_fold, phoneUnsupported.deviceReasonRes)

        val padSupported = resolveOptionAvailability(
            targets = listOf("pkg"),
            statuses = installedPhone,
            shortNames = listOf("某应用"),
            deviceScope = padOnly,
            currentDeviceType = DeviceType.PAD,
        )
        assertTrue(padSupported.available)
        assertEquals(OptionUnavailableKind.NONE, padSupported.kind)
        assertNull(deviceScopeUnavailableReasonRes(padOnly, DeviceType.PAD))

        val loadingOnWrongDevice = resolveOptionAvailability(
            targets = listOf("pkg"),
            statuses = listOf(AppInstallStatus(loading = true, installed = false)),
            shortNames = listOf("某应用"),
            deviceScope = padOnly,
            currentDeviceType = DeviceType.PHONE,
        )
        assertFalse(loadingOnWrongDevice.available)
        assertTrue(loadingOnWrongDevice.loading)
        assertEquals(OptionUnavailableKind.DEVICE_SCOPE, loadingOnWrongDevice.kind)

        val loadingNoDeviceScope = resolveOptionAvailability(
            targets = listOf("pkg"),
            statuses = listOf(AppInstallStatus(loading = true, installed = false)),
            shortNames = listOf("某应用"),
            deviceScope = null,
            currentDeviceType = DeviceType.PHONE,
        )
        assertFalse(loadingNoDeviceScope.available)
        assertTrue(loadingNoDeviceScope.loading)
        assertEquals(OptionUnavailableKind.NONE, loadingNoDeviceScope.kind)

        val notInstalledWithDeviceMismatch = resolveOptionAvailability(
            targets = listOf("pkg.short", "pkg.other"),
            statuses = listOf(
                AppInstallStatus(loading = false, installed = false),
                AppInstallStatus(loading = false, installed = false),
            ),
            shortNames = listOf("短名应用", "pkg.other"),
            deviceScope = padOnly,
            currentDeviceType = DeviceType.PHONE,
        )
        assertFalse(notInstalledWithDeviceMismatch.available)
        assertEquals(OptionUnavailableKind.PACKAGE_NOT_INSTALLED, notInstalledWithDeviceMismatch.kind)
        assertEquals(listOf("短名应用"), notInstalledWithDeviceMismatch.reasonNames)

        val genericNotInstalled = resolveOptionAvailability(
            targets = listOf("pkg.unknown"),
            statuses = listOf(AppInstallStatus(loading = false, installed = false)),
            shortNames = listOf(null),
            deviceScope = null,
            currentDeviceType = DeviceType.PHONE,
        )
        assertEquals(OptionUnavailableKind.PACKAGE_NOT_INSTALLED, genericNotInstalled.kind)
        assertTrue(genericNotInstalled.reasonNames.isEmpty())

        val partialAnyInstalled = resolveOptionAvailability(
            targets = listOf("pkg.a", "pkg.b"),
            statuses = listOf(
                AppInstallStatus(loading = false, installed = true),
                AppInstallStatus(loading = true, installed = false),
            ),
            shortNames = listOf(null, null),
            deviceScope = null,
            currentDeviceType = DeviceType.PHONE,
        )
        assertTrue(partialAnyInstalled.available)
        assertFalse(partialAnyInstalled.loading)

        val emptyTargets = resolveOptionAvailability(
            targets = emptyList(),
            statuses = emptyList(),
            shortNames = emptyList(),
            deviceScope = null,
            currentDeviceType = DeviceType.PHONE,
        )
        assertTrue(emptyTargets.available)

        val realTargetFilteredDeviceScope = resolveOptionAvailability(
            targets = listOf("system"),
            statuses = emptyList(),
            shortNames = emptyList(),
            deviceScope = setOf(DeviceType.PAD),
            currentDeviceType = DeviceType.PHONE,
        )
        assertFalse(realTargetFilteredDeviceScope.available)
        assertEquals(OptionUnavailableKind.DEVICE_SCOPE, realTargetFilteredDeviceScope.kind)
    }

    @Test
    fun reorganizedPagesKeepScenarioTitlesAndDependentsInSameSection() {
        val reorganizedPages = listOf(
            KEY_STATUS_BAR_ROOT,
            KEY_IME,
            KEY_CONTROL_CENTER,
            KEY_NOTIFICATION_CENTER,
            KEY_VOLUME_SOUND,
            KEY_LOCK_DISPLAY,
            KEY_MULTITASK_HOME,
            KEY_DISPLAY_SCREEN,
            KEY_SYSTEM_PERFORMANCE,
            KEY_NETWORK_COMMUNICATION,
            KEY_SECURITY_PRIVACY,
            KEY_WINDOW_MANAGER,
            KEY_APP_ENHANCEMENTS,
            "app.screenshot",
        )
        for (pageId in reorganizedPages) {
            val page = FeatureCatalog[pageId]!!
            val titles = page.sections.map { it.titleRes }.filter { it != 0 }
            assertEquals("$pageId has duplicate section titles", titles.size, titles.distinct().size)
            for (section in page.sections) {
                for (spec in section.specs) {
                    val dep = spec.dependsOn ?: continue
                    val ownerSection = page.sections.firstOrNull { s -> s.specs.any { it.key == dep } }
                    if (ownerSection == null) continue
                    assertEquals(
                        "$pageId spec ${spec.key} and its on-page dependency $dep must share a section",
                        ownerSection.titleRes,
                        section.titleRes,
                    )
                }
            }
        }
    }

    private fun sectionOf(pageId: String, key: String) =
        FeatureCatalog[pageId]!!.sections.first { section -> section.specs.any { it.key == key } }

    @Test
    fun informationArchitectureConvergesIntoScenarioSections() {
        val statusBar = FeatureCatalog[KEY_STATUS_BAR_ROOT]!!
        assertEquals(
            listOf(
                R.string.sb_section_icons_layout,
                R.string.section_capsule,
                R.string.ext_sec_sb_behavior,
            ),
            statusBar.sections.map { it.titleRes },
        )
        assertEquals(listOf(KEY_STATUS_BAR), statusBar.sections[0].specs.map { it.key })
        assertEquals(listOf(KEY_STATUS_BAR_CAPSULE), statusBar.sections[1].specs.map { it.key })

        val cc = FeatureCatalog[KEY_CONTROL_CENTER]!!
        assertEquals(
            listOf(
                R.string.section_cc_style_buttons,
                R.string.section_cc_tile_extensions,
                R.string.section_cc_tile_effects,
                R.string.cc_section_sliders,
                R.string.section_cc_media,
                R.string.section_related_settings,
            ),
            cc.sections.map { it.titleRes },
        )
        assertEquals(
            sectionOf(KEY_CONTROL_CENTER, ControlCenterExtraKeys.TILE_AUTO_COLLAPSE).titleRes,
            R.string.section_cc_tile_effects,
        )
        assertEquals(
            listOf(KEY_GLASS, KEY_CC_RADIUS),
            cc.sections.last().specs.map { it.key },
        )
        assertTrue(cc.sections.last().isRelatedJump)
        assertTrue(cc.sections.dropLast(1).none { it.isRelatedJump })

        assertEquals(
            R.string.ext_sec_notif_expand,
            sectionOf(KEY_NOTIFICATION_CENTER, NotificationExtraKeys.DEFAULT_EXPAND).titleRes,
        )
        assertEquals(
            listOf(
                NotificationExtraKeys.DEFAULT_EXPAND,
                NotificationExtraKeys.DEFAULT_EXPAND_PACKAGES,
            ),
            sectionOf(KEY_NOTIFICATION_CENTER, NotificationExtraKeys.DEFAULT_EXPAND).specs.map { it.key },
        )
        assertEquals(
            R.string.notification_section_heads_up,
            sectionOf(KEY_NOTIFICATION_CENTER, NotificationExtraKeys.HEADS_UP_AUTO_COLLAPSE).titleRes,
        )
        assertEquals(
            listOf(
                NotificationExtraKeys.HEADS_UP_AUTO_COLLAPSE,
                NotificationExtraKeys.HEADS_UP_COLLAPSE_DELAY,
            ),
            sectionOf(KEY_NOTIFICATION_CENTER, NotificationExtraKeys.HEADS_UP_AUTO_COLLAPSE)
                .specs.map { it.key },
        )
        assertEquals(
            R.string.notification_section_permissions,
            sectionOf(KEY_NOTIFICATION_CENTER, NotificationKeys.IMPORTANCE).titleRes,
        )
        for (key in listOf(
            NotificationKeys.ALLOW_FLOAT,
            NotificationKeys.ALLOW_EDIT,
            NotificationKeys.IMPORTANCE,
            SettingsExtraKeys.MORE_NOTIFICATION_PREFS,
            NotificationExtraKeys.CHANNEL_MENU_REDIRECT,
        )) {
            assertEquals(R.string.notification_section_permissions, sectionOf(KEY_NOTIFICATION_CENTER, key).titleRes)
        }

        val volume = FeatureCatalog[KEY_VOLUME_SOUND]!!
        assertEquals(
            listOf(
                R.string.volume_sound_section_side,
                R.string.ext_sec_vol_limit,
                R.string.volume_section_audio_quality,
                R.string.volume_sound_section_silent,
                R.string.ext_sec_haptic_feedback,
                R.string.section_related_settings,
            ),
            volume.sections.map { it.titleRes },
        )
        assertEquals(
            listOf(BluetoothHighestSampleRateHook.KEY),
            sectionOf(KEY_VOLUME_SOUND, BluetoothHighestSampleRateHook.KEY).specs.map { it.key },
        )
        assertEquals(
            R.string.volume_section_audio_quality,
            sectionOf(KEY_VOLUME_SOUND, BluetoothHighestSampleRateHook.KEY).titleRes,
        )
        assertEquals(
            listOf(
                SystemServerExtraKeys.DEFAULT_VOLUME_STREAM,
                SystemServerExtraKeys.SAFE_VOLUME_MODE,
                MediaVolumeStepsKeys.MASTER,
                MediaVolumeStepsKeys.STEPS,
            ),
            sectionOf(KEY_VOLUME_SOUND, SystemServerExtraKeys.DEFAULT_VOLUME_STREAM).specs.map { it.key },
        )
        assertEquals(
            R.string.ext_sec_vol_limit,
            sectionOf(KEY_VOLUME_SOUND, SystemServerExtraKeys.SAFE_VOLUME_MODE).titleRes,
        )
        assertEquals(
            listOf(SettingsExtraKeys.ENTRY_NOVELTY_HAPTIC),
            sectionOf(KEY_VOLUME_SOUND, SettingsExtraKeys.ENTRY_NOVELTY_HAPTIC).specs.map { it.key },
        )
        assertTrue(volume.sections.last().isRelatedJump)

        val display = FeatureCatalog[KEY_DISPLAY_SCREEN]!!
        assertEquals(
            listOf(KEY_WALLPAPER, SystemServerExtraKeys.DISABLE_GLOBAL_WATERMARK),
            sectionOf(KEY_DISPLAY_SCREEN, SystemServerExtraKeys.DISABLE_GLOBAL_WATERMARK).specs.map { it.key },
        )
        assertEquals(R.string.display_section_wallpaper, sectionOf(KEY_DISPLAY_SCREEN, KEY_WALLPAPER).titleRes)
        assertEquals(
            R.string.display_section_dark_mode,
            sectionOf(KEY_DISPLAY_SCREEN, SettingsExtraKeys.ENTRY_AUTO_UI_MODE).titleRes,
        )
        assertTrue(display.sections.none { it.titleRes == 0 })

        val performance = FeatureCatalog[KEY_SYSTEM_PERFORMANCE]!!
        assertEquals(
            listOf(
                SettingsExtraKeys.DEV_FREEZER_SHOW,
                SettingsExtraKeys.DEV_SPEED_MODE_SHOW,
                SettingsExtraKeys.DEV_PEAK_FPS_SHOW,
            ),
            sectionOf(KEY_SYSTEM_PERFORMANCE, SettingsExtraKeys.DEV_FREEZER_SHOW).specs.map { it.key },
        )
        assertEquals(
            R.string.section_system_entries,
            sectionOf(KEY_SYSTEM_PERFORMANCE, SettingsExtraKeys.ENTRY_HYPER_AI).titleRes,
        )
        assertTrue(performance.sections.none { s -> s.specs.any { it.key == SystemServerExtraKeys.SCREENSHOT_CHORD_NO_DELAY } })

        val network = FeatureCatalog[KEY_NETWORK_COMMUNICATION]!!
        assertEquals(
            listOf(KEY_FIVE_G, PhoneKeys.NETWORK_MODE_MENU, NfcKeys.DISABLE_SOUND),
            network.sections.first().specs.map { it.key },
        )
        assertEquals(R.string.net_section_mobile, sectionOf(KEY_NETWORK_COMMUNICATION, NfcKeys.DISABLE_SOUND).titleRes)
        assertEquals(6, network.sections.size)
        assertEquals(R.string.net_section_wlan, sectionOf(KEY_NETWORK_COMMUNICATION, SettingsExtraKeys.WIFI_PASSWORD_VIEW).titleRes)
        assertEquals(
            R.string.net_section_device_hotspot_name,
            sectionOf(KEY_NETWORK_COMMUNICATION, DeviceNameBypassKeys.MASTER).titleRes,
        )
        for (key in listOf(DeviceNameBypassKeys.SETTINGS_SIDE, DeviceNameBypassKeys.SERVER_SIDE)) {
            assertEquals(R.string.net_section_device_hotspot_name, sectionOf(KEY_NETWORK_COMMUNICATION, key).titleRes)
        }
        assertEquals(R.string.ext_sec_net_boost, sectionOf(KEY_NETWORK_COMMUNICATION, SettingsExtraKeys.LINK_TURBO_RELAX).titleRes)
        assertEquals(
            listOf(SettingsExtraKeys.LINK_TURBO_RELAX, SystemServerExtraKeys.LINK_TURBO_TOAST_HIDE),
            sectionOf(KEY_NETWORK_COMMUNICATION, SettingsExtraKeys.LINK_TURBO_RELAX).specs.map { it.key },
        )
        assertEquals(R.string.net_section_vpn, sectionOf(KEY_NETWORK_COMMUNICATION, SettingsExtraKeys.MORE_VPN_TYPES).titleRes)

        val security = FeatureCatalog[KEY_SECURITY_PRIVACY]!!
        assertEquals(6, security.sections.size)
        assertEquals(
            listOf(
                SettingsExtraKeys.OVERLAY_PERMISSION_DIRECT,
                SettingsExtraKeys.A11Y_DIRECT_PAGE,
                SettingsExtraKeys.A11Y_AUTO_GRANT,
                SettingsExtraKeys.A11Y_WHITELIST,
            ),
            sectionOf(KEY_SECURITY_PRIVACY, SettingsExtraKeys.OVERLAY_PERMISSION_DIRECT).specs.map { it.key },
        )
        assertEquals(
            R.string.ext_sec_storage_permission,
            sectionOf(KEY_SECURITY_PRIVACY, SettingsExtraKeys.A11Y_DIRECT_PAGE).titleRes,
        )
        assertEquals(
            R.string.security_section_file_storage,
            sectionOf(KEY_SECURITY_PRIVACY, ExternalStorageExtraKeys.DISABLE_FOLDER_CANT_USE).titleRes,
        )

        val appEnhance = FeatureCatalog[KEY_APP_ENHANCEMENTS]!!
        assertEquals(
            listOf(
                R.string.app_enhance_section_ui_font,
                R.string.section_input_voice,
                R.string.app_enhance_section_interaction,
            ),
            appEnhance.sections.map { it.titleRes },
        )
        assertEquals(
            listOf(
                listOf(KEY_TOP_BAR_BLUR, KEY_APP_FONT),
                listOf(KEY_IME, KEY_VOICE_TRIGGER),
                listOf(KEY_BROWSER, "feature_system_menu"),
            ),
            appEnhance.sections.map { section -> section.specs.map { it.key } },
        )
        assertTrue(appEnhance.sections.flatMap { it.specs }.all { it.type == OptionType.ARROW })
        for (childKey in listOf(KEY_TOP_BAR_BLUR, KEY_APP_FONT, KEY_IME, KEY_VOICE_TRIGGER, KEY_BROWSER, "feature_system_menu")) {
            assertEquals(KEY_APP_ENHANCEMENTS, FeatureCatalog[childKey]?.parentId)
        }

        val appearance = FeatureCatalog[KEY_APPEARANCE]!!
        assertEquals(listOf(KEY_GLASS, KEY_CC_RADIUS), appearance.sections.single().specs.map { it.key })
        assertFalse(appearance.sections.single().isRelatedJump)
        assertEquals(10, FeatureCatalog.CATALOG_VERSION)
    }

    @Test
    fun appStatusTextResMatchesAcrossListSearchAndDetail() {
        val screenshotEntry = FeatureCatalog.appSearchEntry("app.screenshot")!!
        val hostInstalled = false
        val entryAvailable = pageEntryInstallEnabled(
            screenshotEntry.gateAvailabilityPackages,
            hostInstalled,
        )
        assertEquals(
            R.string.catalog_app_status_checking,
            catalogAppStatusTextRes(loading = true, hostInstalled = false, entryAvailable = false),
        )
        assertEquals(
            R.string.catalog_app_status_installed,
            catalogAppStatusTextRes(loading = false, hostInstalled = true, entryAvailable = true),
        )
        assertEquals(
            R.string.catalog_app_partial_available,
            catalogAppStatusTextRes(
                loading = false,
                hostInstalled = hostInstalled,
                entryAvailable = entryAvailable,
            ),
        )

        val ordinaryAppGate = listOf("com.miui.notes")
        assertEquals(
            R.string.catalog_app_not_installed,
            catalogAppStatusTextRes(
                loading = false,
                hostInstalled = false,
                entryAvailable = pageEntryInstallEnabled(ordinaryAppGate, hostInstalled = false),
            ),
        )
    }

    @Test
    fun systemScopedScreenshotChordKeepsScopeAvailabilityAndCatalogSync() {
        val chordKey = SystemServerExtraKeys.SCREENSHOT_CHORD_NO_DELAY
        val spec = FeatureCatalog["app.screenshot"]!!.sections
            .flatMap { it.specs }
            .first { it.key == chordKey }
        assertEquals(listOf("system"), spec.targetPackages)
        assertFalse(spec.defaultBoolean)
        assertEquals(KEY_SYSTEM_PERFORMANCE, FeatureCatalog.ownerOf(SettingsExtraKeys.ENTRY_HYPER_AI)?.id)
        assertEquals("app.screenshot", FeatureCatalog.ownerOf(chordKey)?.id)
        assertEquals("app.screenshot", FeatureCatalog.destinationFor(chordKey)?.pageId)
        assertEquals(chordKey, FeatureCatalog.destinationFor(chordKey)?.searchTarget)

        assertEquals(emptyList<String>(), FeatureCatalog.availabilityPackages(chordKey))
        val screenshotEntry = FeatureCatalog.appSearchEntry("app.screenshot")!!
        assertEquals(listOf("com.miui.screenshot"), screenshotEntry.availabilityPackages)
        assertEquals(emptyList<String>(), screenshotEntry.gateAvailabilityPackages)
        assertEquals(emptyList<String>(), FeatureCatalog.pageAvailabilityPackages("app.screenshot"))
        assertTrue(pageEntryInstallEnabled(screenshotEntry.gateAvailabilityPackages, hostInstalled = false))
        assertTrue(pageEntryInstallEnabled(screenshotEntry.gateAvailabilityPackages, hostInstalled = true))
        assertFalse(pageEntryInstallEnabled(listOf("com.miui.screenshot"), hostInstalled = false))
        assertTrue(pageEntryInstallEnabled(listOf("com.miui.screenshot"), hostInstalled = true))

        FeatureCatalog.appSearchEntries.forEach { entry ->
            if (entry.destination.pageId != "app.screenshot") {
                assertEquals(entry.availabilityPackages, entry.gateAvailabilityPackages)
                assertEquals(entry.availabilityPackages, FeatureCatalog.pageAvailabilityPackages(entry.destination.pageId))
            }
        }
        val pureSystemSpec = OptionSpec(
            key = "test_pure_system_leaf",
            type = OptionType.SWITCH,
            titleRes = 1,
            targetPackages = listOf("system"),
        )
        val basePackages = listOf("com.miui.screenshot")
        assertEquals(
            emptyList<String>(),
            pageEntryGatePackages(
                basePackages,
                listOf(CatalogSection(titleRes = 1, specs = listOf(pureSystemSpec))),
            ),
        )
        assertEquals(
            basePackages,
            pageEntryGatePackages(
                basePackages,
                listOf(CatalogSection(titleRes = 1, specs = listOf(pureSystemSpec), isRelatedJump = true)),
            ),
        )
        assertEquals(
            basePackages,
            pageEntryGatePackages(
                basePackages,
                listOf(
                    CatalogSection(
                        titleRes = 1,
                        specs = listOf(pureSystemSpec.copy(type = OptionType.ARROW)),
                    ),
                ),
            ),
        )
        assertEquals(7, FeatureCatalog.featureCountByPage["app.screenshot"])
        assertEquals(7, FeatureCatalog.appSearchEntry("app.screenshot")?.featureCount)
        assertFalse("system" in FeatureCatalog.restartPackages("app.screenshot"))
        assertTrue("com.miui.screenshot" in FeatureCatalog.restartPackages("app.screenshot"))
        assertFalse("system" in FeatureCatalog.pageTrackingPackages("app.screenshot"))
        assertTrue("com.miui.screenshot" in FeatureCatalog.pageTrackingPackages("app.screenshot"))
        assertTrue(R.string.app_page_screenshot_title in FeatureCatalog.searchLabels[chordKey].orEmpty())
        assertTrue(R.string.app_section_screenshot_behavior in FeatureCatalog.searchLabels[chordKey].orEmpty())

        val hostEntry = CatalogAppSearchEntry(
            destination = CatalogDestination("app.screenshot"),
            titleRes = 1,
            iconPackage = "com.miui.screenshot",
            packageNames = listOf("com.miui.screenshot"),
            availabilityPackages = listOf("com.miui.screenshot"),
            aliases = emptyList(),
            featureCount = 7,
        )
        assertEquals(emptyList<String>(), featureAvailabilityPackages(hostEntry, null, listOf("system")))
        assertEquals(
            listOf("com.miui.screenshot"),
            featureAvailabilityPackages(hostEntry, null, emptyList()),
        )
        assertEquals(
            listOf("com.example.other"),
            featureAvailabilityPackages(hostEntry, null, listOf("com.example.other", "system")),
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
                    if (spec.targetPackages.isNotEmpty() && realTargetPackages(spec.targetPackages).isEmpty()) {
                        assertEquals(
                            "${spec.key} explicit system-scoped leaf must not be gated by host app",
                            emptyList<String>(),
                            availability,
                        )
                    } else {
                        assertTrue("${spec.key} has no availability packages", availability.isNotEmpty())
                        assertTrue(
                            "${spec.key} availability $availability not in page packages $entryPackages",
                            entryPackages.containsAll(availability),
                        )
                    }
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
    fun singleAppDetailRefreshTracksOwnAndRelatedTargetPackages() {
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
            val pageId = entry.destination.pageId
            val tracking = FeatureCatalog.pageTrackingPackages(pageId)
            assertTrue(pageId, tracking.containsAll(entry.availabilityPackages))
            assertTrue(pageId, tracking.contains(entry.iconPackage))
            val allowedRelated = buildSet {
                addAll(entry.availabilityPackages)
                add(entry.iconPackage)
                FeatureCatalog[pageId]!!.sections.forEach { section ->
                    section.componentPackage?.let(::add)
                    section.specs.forEach { spec ->
                        addAll(spec.targetPackages)
                        if (spec.type == OptionType.ARROW) {
                            FeatureCatalog.destinationFor(spec.key)?.let { dest ->
                                addAll(FeatureCatalog.pageAvailabilityPackages(dest.pageId))
                            }
                        }
                    }
                }
            }
            val unexpected = tracking.filter { it !in allowedRelated }
            assertTrue("$pageId tracks unexpected packages: $unexpected", unexpected.isEmpty())
        }
    }

    @Test
    fun pageTrackingPackagesCoversCrossPackageLeavesAndRelatedEntryTargets() {
        val windowTracking = FeatureCatalog.pageTrackingPackages(KEY_WINDOW_MANAGER)
        assertTrue("window page must track securitycenter bubble hooks", windowTracking.contains("com.miui.securitycenter"))
        assertTrue(windowTracking.contains("com.android.systemui"))

        assertTrue(
            "cross-device page must track securitycenter power-save hook",
            FeatureCatalog.pageTrackingPackages(KEY_CROSS_DEVICE).contains("com.miui.securitycenter"),
        )
        assertTrue(
            "app.sc.video must track securitycenter",
            FeatureCatalog.pageTrackingPackages("app.sc.video").contains("com.miui.securitycenter"),
        )

        val carTracking = FeatureCatalog.pageTrackingPackages("app.sc.car")
        assertTrue(carTracking.contains("com.miui.securitycenter"))
        assertTrue("app.sc.car tile hook runs in SystemUI", carTracking.contains("com.android.systemui"))

        val triggerTracking = FeatureCatalog.pageTrackingPackages(KEY_VOICE_TRIGGER)
        assertEquals(setOf("com.miui.voicetrigger", "com.miui.voiceassist"), triggerTracking.toSet())
        assertEquals(2, triggerTracking.size)

        for (page in FeatureCatalog.pages) {
            val tracking = FeatureCatalog.pageTrackingPackages(page.id)
            assertEquals("duplicate tracking packages on ${page.id}", tracking.toSet().size, tracking.size)
            assertFalse(page.id, tracking.contains("system"))
            assertFalse(page.id, tracking.contains("*"))
            assertFalse(page.id, tracking.contains(""))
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

    @Test
    fun deviceScopeUnavailableReasonResExplainsOnlyMismatchedScope() {
        val padFold = setOf(DeviceType.PAD, DeviceType.FOLD)
        assertNull(deviceScopeUnavailableReasonRes(null, DeviceType.PHONE))
        assertNull(deviceScopeUnavailableReasonRes(emptySet(), DeviceType.PHONE))
        assertNull(deviceScopeUnavailableReasonRes(padFold, DeviceType.PAD))
        assertEquals(
            R.string.option_unavailable_device_pad_fold,
            deviceScopeUnavailableReasonRes(padFold, DeviceType.PHONE),
        )
        assertEquals(
            R.string.option_unavailable_device_pad,
            deviceScopeUnavailableReasonRes(setOf(DeviceType.PAD), DeviceType.PHONE),
        )
        assertEquals(
            R.string.option_unavailable_device_fold,
            deviceScopeUnavailableReasonRes(setOf(DeviceType.FOLD), DeviceType.PHONE),
        )
        assertEquals(
            R.string.option_unavailable_device_phone,
            deviceScopeUnavailableReasonRes(setOf(DeviceType.PHONE), DeviceType.PAD),
        )
        assertEquals(
            R.string.option_unavailable_device_other,
            deviceScopeUnavailableReasonRes(setOf(DeviceType.PHONE, DeviceType.PAD), DeviceType.FOLD),
        )
    }

    @Test
    fun singleSplitFreeRatioDeviceScopeMatchesSharedRatioHookScope() {
        assertNull(specsByKey[SplitScreenKeys.SINGLE_SPLIT_FREE_RATIO]?.deviceScope)
        assertNull(specsByKey[SplitScreenKeys.SPLIT_FREE_RATIO_GLOBAL]?.deviceScope)
        assertEquals(
            setOf(DeviceType.PAD, DeviceType.FOLD),
            specsByKey[SplitScreenKeys.UNLOCK_DIRECTION]?.deviceScope,
        )
    }
}
