package cn.ianzb.hyperrefine.ui.screen.features

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.aod.AodKeys
import cn.ianzb.hyperrefine.hook.camera.CameraKeys
import cn.ianzb.hyperrefine.hook.mediaeditor.MediaEditorKeys
import cn.ianzb.hyperrefine.hook.connect.BluetoothHighestSampleRateHook
import cn.ianzb.hyperrefine.hook.device.DeviceType
import cn.ianzb.hyperrefine.hook.downloads.DownloadsKeys
import cn.ianzb.hyperrefine.hook.externalstorage.ExternalStorageExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.SplitScreenKeys
import cn.ianzb.hyperrefine.hook.downloadsui.DownloadsUiKeys
import cn.ianzb.hyperrefine.hook.home.HomeExtraKeys
import cn.ianzb.hyperrefine.hook.home.HomeKeys
import cn.ianzb.hyperrefine.hook.intentresolver.IntentResolverKeys
import cn.ianzb.hyperrefine.hook.keyboard.KeyboardKeys
import cn.ianzb.hyperrefine.hook.mishare.MiShareKeys
import cn.ianzb.hyperrefine.hook.misettings.MiSettingsExtraKeys
import cn.ianzb.hyperrefine.hook.market.MarketKeys
import cn.ianzb.hyperrefine.hook.packageinstaller.PackageInstallerAdditionalKeys
import cn.ianzb.hyperrefine.hook.powerkeeper.PowerKeeperKeys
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
import cn.ianzb.hyperrefine.hook.systemui.plugin.SuperIslandKeys
import cn.ianzb.hyperrefine.hook.xmsf.XmsfKeys
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.volume.MediaVolumeStepsKeys
import cn.ianzb.hyperrefine.hook.voiceassist.VoiceAssistImeKeys
import cn.ianzb.hyperrefine.hook.voiceassist.VoiceAssistKeys
import cn.ianzb.hyperrefine.hook.contentextension.ContentExtensionKeys
import cn.ianzb.hyperrefine.hook.search.WebSearchPolicy
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarKeys
import cn.ianzb.hyperrefine.hook.voicetrigger.VoiceTriggerKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.hook.systemui.power.PowerMenuKeys
import cn.ianzb.hyperrefine.hook.securitycenter.sidebar.SidebarKeys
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
            FeatureCatalog.homeGroups.flatMap { group -> group.rows.map { it.pageId } }.toSet()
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

        val rootEntries = FeatureCatalog.homeGroups.flatMap { group -> group.rows.map { it.pageId } }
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

        FeatureCatalog.homeGroups.flatMap { group -> group.rows.map { it.pageId } }.forEach { key ->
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
            StatusBarExtraKeys.MOBILE_ACTIVITY to StatusBarIconRegistry.MOBILE,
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
        assertTrue(FeatureCatalog.restartPackages(KEY_SYSTEM_FRAMEWORK).isEmpty())
        assertEquals(
            listOf("com.android.systemui", "com.miui.screenshot"),
            FeatureCatalog.restartPackages(KEY_STATUS_BAR_ROOT),
        )
        assertTrue(FeatureCatalog.restartPackages(KEY_SYSTEM_UI).isEmpty())
        assertEquals(listOf("com.android.incallui"), FeatureCatalog.restartPackages("app.phone"))
        assertEquals(listOf("com.android.phone"), FeatureCatalog.restartPackages("app.phone_service"))
    }

    @Test
    fun homeGroupsMatchSpecificationOrder() {
        val groups = FeatureCatalog.homeGroups
        assertEquals(6, groups.size)
        assertEquals(
            listOf(
                R.string.feature_group_core_system,
                R.string.feature_group_system_components,
                R.string.feature_group_connectivity_comm,
                R.string.feature_system_apps,
                R.string.feature_group_general_enhancements,
                R.string.feature_group_experimental,
            ),
            groups.map { it.titleRes },
        )
        assertEquals(listOf(6, 9, 6, 29, 4, 1), groups.map { it.rows.size })
        assertEquals(
            listOf(
                KEY_SYSTEM_FRAMEWORK,
                KEY_SYSTEM_UI,
                KEY_MULTITASK_HOME,
                "app.settings",
                "app.securitycenter",
                KEY_BACKUP_POWER,
            ),
            groups[0].rows.map { it.pageId },
        )
        assertEquals(55, groups.sumOf { it.rows.size })
        assertEquals(55, groups.flatMap { it.rows }.map { it.pageId }.toSet().size)
    }

    @Test
    fun homeGroupsRowsAreRootEntriesWithIcons() {
        val groups = FeatureCatalog.homeGroups
        val allRows = groups.flatMap { it.rows }
        assertEquals(55, allRows.map { it.pageId }.distinct().size)
        for (group in groups) {
            for (row in group.rows) {
                val child = FeatureCatalog[row.pageId]
                assertNotNull("missing home entry page ${row.pageId}", child)
                assertNull("home entry ${row.pageId} must be a catalog root entry", child!!.parentId)
                assertTrue(
                    "home entry ${row.pageId} has no content",
                    child.sections.isNotEmpty() || child.kind == CatalogPageKind.APP_FONT,
                )
                assertTrue("home entry ${row.pageId} icon must be non-blank", row.iconPackage.isNotBlank())
                assertTrue(FeatureCatalog.isHomeEntry(row.pageId))
            }
        }
        FeatureCatalog.appSearchEntries.forEach { entry ->
            val page = FeatureCatalog[entry.destination.pageId]!!
            val scope = pageScopePackages(page.appPackages, page.sections)
            if (scope.isNotEmpty()) {
                assertEquals(scope, entry.availabilityPackages)
            }
            assertEquals(entry.availabilityPackages.distinct(), entry.availabilityPackages)
            assertFalse(entry.availabilityPackages.contains("system"))
            assertFalse(entry.availabilityPackages.contains("*"))
        }
    }

    @Test
    fun appSearchEntriesReflectRowsAndAppPages() {
        val rows = FeatureCatalog.homeGroups.flatMap { it.rows }
        val expectedIds = rows.map { it.pageId } + KEY_BARRAGE
        assertEquals(56, FeatureCatalog.appSearchEntries.size)
        assertEquals(expectedIds, FeatureCatalog.appSearchEntries.map { it.destination.pageId })

        FeatureCatalog.appSearchEntries.forEach { entry ->
            val pageId = entry.destination.pageId
            val child = FeatureCatalog[pageId]
            assertNotNull("missing page for $pageId", child)
            child!!
            val row = rows.firstOrNull { it.pageId == pageId }
            assertEquals(row?.titleRes ?: R.string.extra_barrage_title, entry.titleRes)
            assertEquals(row?.iconPackage ?: "com.xiaomi.barrage", entry.iconPackage)
            assertNull("$pageId entry should open page root", entry.destination.searchTarget)
            assertEquals(child.aliases, entry.aliases)
            assertEquals(FeatureCatalog.featureCountByPage[pageId] ?: 0, entry.featureCount)
            val expectedScope = pageScopePackages(child.appPackages, child.sections)
            if (expectedScope.isNotEmpty()) {
                assertEquals("$pageId packageNames should match functional scope", expectedScope, entry.packageNames)
                assertEquals("$pageId availability should match functional scope", expectedScope, entry.availabilityPackages)
            }
            assertEquals(entry.availabilityPackages, entry.packageNames)
            assertEquals(entry.availabilityPackages.distinct(), entry.availabilityPackages)
            assertEquals(entry.gateAvailabilityPackages, FeatureCatalog.pageAvailabilityPackages(pageId))
            assertEquals(entry.scopePackages, FeatureCatalog.requiredScopePackages(pageId))
        }

        val voice = FeatureCatalog.appSearchEntries.first { it.destination.pageId == "app.voiceassist" }
        assertTrue(voice.packageNames.contains("com.miui.voiceassist"))
        assertTrue(voice.aliases.isNotEmpty())

        val phone = FeatureCatalog.appSearchEntries.first { it.destination.pageId == "app.phone" }
        assertEquals(listOf("com.android.incallui"), phone.packageNames)
        assertEquals(2, phone.featureCount)
        val phoneService = FeatureCatalog.appSearchEntry("app.phone_service")!!
        assertEquals(listOf("com.android.phone"), phoneService.packageNames)
        assertEquals(4, phoneService.featureCount)

        val downloads = FeatureCatalog.appSearchEntries.first { it.destination.pageId == "app.downloads" }
        assertEquals(
            setOf("com.android.providers.downloads", "com.android.providers.downloads.ui"),
            downloads.packageNames.toSet(),
        )
        val barrage = FeatureCatalog.appSearchEntry(KEY_BARRAGE)!!
        assertEquals(4, barrage.featureCount)
    }

    @Test
    fun everyPageHasSectionsOrGroups() {
        val empty = FeatureCatalog.pages.filter { page ->
            page.sections.isEmpty() &&
                page.kind != CatalogPageKind.APP_FONT
        }.map { it.id }
        assertTrue("empty pages: $empty", empty.isEmpty())
        assertFalse(FeatureCatalog.pages.any { it.id.isBlank() })
    }

    @Test
    fun featureCountUsesIndependentExpectedTotalsForSubpageTrees() {
        assertEquals(
            0,
            FeatureCatalog["app.securitycenter"]!!.sections
                .flatMap { it.specs }
                .count { it.type != OptionType.ARROW },
        )
        assertEquals(70, FeatureCatalog.featureCountByPage["app.securitycenter"])
        assertEquals(5, FeatureCatalog.featureCountByPage["app.sc.home"])
        assertEquals(8, FeatureCatalog.featureCountByPage["app.sc.app_list"])
        assertEquals(7, FeatureCatalog.featureCountByPage["app.sc.charge"])
        assertEquals(5, FeatureCatalog.featureCountByPage["app.sc.tips"])
        assertEquals(12, FeatureCatalog.featureCountByPage["app.sc.sec_settings"])
        assertEquals(7, FeatureCatalog.featureCountByPage["app.sc.video"])
        assertEquals(11, FeatureCatalog.featureCountByPage["app.sc.sidebar"])
        assertEquals(21, FeatureCatalog.featureCountByPage["app.market"])

        val scEntry = FeatureCatalog.appSearchEntries.first { it.destination.pageId == "app.securitycenter" }
        assertEquals(70, scEntry.featureCount)

        assertEquals(2, FeatureCatalog.featureCountByPage["app.phone"])
        assertEquals(4, FeatureCatalog.featureCountByPage["app.phone_service"])
        assertEquals(4, FeatureCatalog.featureCountByPage[KEY_BARRAGE])
    }

    @Test
    fun reorganizedPagesUseScenarioSectionsAndMultiSelectTabs() {
        val market = FeatureCatalog["app.market"]!!
        assertEquals(
            listOf(
                R.string.app_section_market_promotion,
                R.string.app_section_market_notification,
                R.string.app_section_market_tabs,
                R.string.app_section_market_privacy_group,
                R.string.app_section_market_security,
                R.string.app_section_market_device,
            ),
            market.sections.map { it.titleRes },
        )
        val tabsSection = market.sections.first { it.titleRes == R.string.app_section_market_tabs }
        assertEquals(
            listOf(
                MarketKeys.FILTER_TAB_ENABLE,
                KEY_MARKET_HIDE_TABS,
                MarketKeys.FILTER_TAB_IGNORE_RESTRICT,
            ),
            tabsSection.specs.map { it.key },
        )
        val group = tabsSection.specs.first { it.key == KEY_MARKET_HIDE_TABS }
        assertEquals(OptionType.MULTI_SELECT, group.type)
        val childKeys = listOf(
            MarketKeys.HIDE_TAB_HOME,
            MarketKeys.HIDE_TAB_GAME,
            MarketKeys.HIDE_TAB_RANK,
            MarketKeys.HIDE_TAB_AGENT,
            MarketKeys.HIDE_TAB_APP_ASSEMBLE,
            MarketKeys.HIDE_TAB_MINI_GAME,
            MarketKeys.HIDE_TAB_MINE,
            MarketKeys.HIDE_TAB_OTHERS,
        )
        assertEquals(childKeys, group.groupSpecs.map { it.key })
        assertEquals(childKeys.size - 1, group.maxSelected)
        assertEquals(MarketKeys.FILTER_TAB_IGNORE_RESTRICT, group.groupSpecs.first().dependsOn)
        assertEquals(MarketKeys.FILTER_TAB_IGNORE_RESTRICT, group.groupSpecs[6].dependsOn)
        childKeys.forEach { key ->
            assertEquals("app.market", FeatureCatalog.ownerOf(key)?.id)
            val destination = FeatureCatalog.destinationFor(key)!!
            assertEquals("app.market", destination.pageId)
            assertEquals(key, destination.searchTarget)
            assertFalse(FeatureCatalog.searchLabels[key].isNullOrEmpty())
        }

        assertEquals(
            listOf(
                R.string.browser_section_ads,
                R.string.browser_section_home_search,
                R.string.browser_section_browsing,
                R.string.browser_section_update_dev,
            ),
            FeatureCatalog["app.browser"]!!.sections.map { it.titleRes },
        )
        assertEquals(
            listOf(
                R.string.music_section_startup_promo,
                R.string.music_section_tabs,
                R.string.music_section_my,
                R.string.music_section_song_info,
            ),
            FeatureCatalog["app.music"]!!.sections.map { it.titleRes },
        )
        val installer = FeatureCatalog[KEY_PACKAGE_INSTALLER]!!
        assertEquals(
            listOf(
                R.string.installer_section_interface,
                R.string.installer_section_behavior,
                R.string.installer_section_privacy,
                R.string.installer_section_source,
            ),
            installer.sections.map { it.titleRes },
        )
        assertEquals(
            listOf(
                PackageInstallerAdditionalKeys.CUSTOM_INSTALL_SOURCE,
                PackageInstallerAdditionalKeys.INSTALL_SOURCE_PKG,
            ),
            installer.sections.last().specs.map { it.key },
        )
        assertEquals(
            listOf(R.string.updater_section_filter, R.string.updater_section_advanced),
            FeatureCatalog[KEY_SYSTEM_UPDATER]!!.sections.map { it.titleRes },
        )

        val portalSearch = FeatureCatalog["app.portal"]!!.sections
            .first { it.titleRes == R.string.app_section_portal_search }.specs
        val voiceSearch = FeatureCatalog["app.voiceassist"]!!.sections
            .first { it.titleRes == R.string.voice_assist_section_search }.specs
        assertEquals(portalSearch.map { it.type }, voiceSearch.map { it.type })
        assertEquals(ContentExtensionKeys.BROWSER_SEARCH, portalSearch[1].dependsOn)
        assertEquals(VoiceAssistKeys.BROWSER_SEARCH, voiceSearch[1].dependsOn)
        assertEquals(ContentExtensionKeys.BROWSER_SEARCH_ENGINE, portalSearch[2].dependsOn)
        assertEquals(VoiceAssistKeys.BROWSER_SEARCH_ENGINE, voiceSearch[2].dependsOn)
        assertEquals(setOf(WebSearchPolicy.ENGINE_CUSTOM), portalSearch[2].dependsOnValues)
        assertEquals(setOf(WebSearchPolicy.ENGINE_CUSTOM), voiceSearch[2].dependsOnValues)

        val singleSectionPages = listOf("app.downloads", "app.mms")
        singleSectionPages.forEach { pageId ->
            assertEquals("$pageId should merge small features into one card", 1, FeatureCatalog[pageId]!!.sections.size)
        }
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
    fun aodGroupsArePromotedIntoAodPageAndLockToastInNotificationCenter() {
        assertNull(FeatureCatalog[KEY_AOD])
        assertNull(specsByKey[KEY_AOD])
        assertEquals(
            CatalogDestination(KEY_AOD_DISPLAY, KEY_AOD_FULL),
            FeatureCatalog.destinationFor(KEY_AOD),
        )
        assertNull(FeatureCatalog["feature_lock_display"])
        assertEquals(
            KEY_NOTIFICATION_CENTER,
            FeatureCatalog.ownerOf(LockScreenExtraKeys.BLE_UNLOCK_TOAST_HIDE)?.id,
        )
        assertEquals(
            listOf(
                NotificationKeys.KEEP_ON_LOCKSCREEN,
                NotificationKeys.ALLOW_LOCKSCREEN,
                LockScreenExtraKeys.BLE_UNLOCK_TOAST_HIDE,
            ),
            sectionOf(KEY_NOTIFICATION_CENTER, LockScreenExtraKeys.BLE_UNLOCK_TOAST_HIDE).specs.map { it.key },
        )

        val aodPage = FeatureCatalog[KEY_AOD_DISPLAY]
        assertNotNull(aodPage)
        assertNull(aodPage!!.parentId)
        assertEquals(1, aodPage.sections.size)
        assertEquals(R.string.aod_section_display, aodPage.sections[0].titleRes)
        assertEquals(
            listOf(KEY_AOD_FULL, KEY_AOD_BATTERY, KEY_AOD_BOTTOM_ICONS, AodKeys.UNLOCK_AI_WALLPAPER),
            aodPage.sections[0].specs.map { it.key },
        )
    }

    @Test
    fun appearanceGroupsWallpaperAndRadiusUnderSystemUi() {
        val page = FeatureCatalog[KEY_APPEARANCE]
        assertNotNull(page)
        assertEquals(KEY_SYSTEM_UI, page!!.parentId)
        assertEquals(
            listOf(listOf(KEY_WALLPAPER, KEY_CC_RADIUS), listOf(PowerMenuKeys.MULTI_FUNCTION)),
            page.sections.map { section -> section.specs.map { it.key } },
        )
        assertEquals(KEY_APPEARANCE, FeatureCatalog[KEY_WALLPAPER]?.parentId)
        assertEquals(KEY_APPEARANCE, FeatureCatalog[KEY_CC_RADIUS]?.parentId)
        assertEquals(KEY_SYSTEM_UI, FeatureCatalog[KEY_GLASS]?.parentId)
    }

    @Test
    fun noNonRootPageIsASingleChildPassThrough() {
        val rootEntries = FeatureCatalog.homeGroups.flatMap { group -> group.rows.map { it.pageId } }.toSet()
        val offenders = FeatureCatalog.pages.filter { page ->
            page.id !in rootEntries &&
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
            FeatureCatalog.homeGroups.flatMap { group -> group.rows.map { it.pageId } }.forEach { key ->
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
        val home = FeatureCatalog[KEY_MULTITASK_HOME]!!
        assertEquals(R.string.feature_system_home_title, home.titleRes)
        assertNull(home.parentId)
        assertEquals(4, home.sections.size)
        assertEquals(0, home.sections[0].titleRes)
        assertEquals(
            listOf(
                HomeExtraKeys.APPEARANCE,
                HomeExtraKeys.ALLOW_ROTATION,
                HomeKeys.SHOW_DRAWER_TITLES_IN_NO_WORD,
            ),
            home.sections[0].specs.map { it.key },
        )
        assertEquals(KEY_HOME_LONG_PRESS, home.sections[1].specs.single().key)
        assertEquals(
            listOf(HomeKeys.HIDE_RECENTS_WORLD_CIRCULATE, HomeKeys.HIDE_REPORT_TEXT),
            home.sections[2].specs.map { it.key },
        )
        val menu = FeatureCatalog[KEY_HOME_LONG_PRESS]!!
        assertEquals(KEY_MULTITASK_HOME, menu.parentId)
        assertEquals(9, FeatureCatalog.featureCountByPage[KEY_HOME_LONG_PRESS])
        assertEquals(listOf("com.miui.home"), FeatureCatalog.requiredScopePackages(KEY_HOME_LONG_PRESS))
        assertEquals(
            listOf(
                HomeKeys.LONG_PRESS_SHARE_APP,
                HomeKeys.SHORTCUT_MENU_SOFT_GLASS,
            ),
            menu.sections.first().specs.map { it.key },
        )
        val hidden = menu.sections.last()
        assertEquals(R.string.home_section_shortcut_hide, hidden.titleRes)
        assertTrue(hidden.specs.all { it.showStatus && !it.defaultBoolean })
        assertEquals(
            listOf(
                HomeKeys.SHORTCUT_HIDE_APP_DETAILS,
                HomeKeys.SHORTCUT_HIDE_UNINSTALL,
                HomeKeys.SHORTCUT_HIDE_SMALL_WINDOW,
                HomeKeys.SHORTCUT_HIDE_SPLIT_SCREEN,
                HomeKeys.SHORTCUT_HIDE_ICON_SIZE,
                HomeKeys.SHORTCUT_HIDE_EDIT,
                HomeKeys.SHORTCUT_HIDE_DELETE,
            ),
            hidden.specs.map { it.key },
        )
        assertEquals(7, hidden.specs.size)
        assertEquals(16, FeatureCatalog.featureCountByPage[KEY_MULTITASK_HOME])
        assertEquals(R.string.home_section_tablet_dock, home.sections[3].titleRes)
        assertEquals(
            listOf(
                HomeKeys.TABLET_DOCK_UNLOCK_APPS,
                HomeKeys.TABLET_DOCK_UNLOCK_RECENTS,
            ),
            home.sections[3].specs.map { it.key },
        )
        assertEquals(listOf("com.miui.home"), FeatureCatalog.requiredScopePackages(KEY_MULTITASK_HOME))

        val connect = FeatureCatalog[KEY_DEVICE_CONNECT]!!
        assertNull(connect.parentId)
        assertEquals(1, connect.sections.size)
        assertEquals(0, connect.sections.single().titleRes)
        assertEquals(
            listOf(KEY_CROSS_DEVICE, KEY_MIRROR, KEY_CARLINK),
            connect.sections.single().specs.map { it.key },
        )
        assertEquals("app.mishare", FeatureCatalog.ownerOf(MiShareKeys.NO_AUTO_TURN_OFF)?.id)

        val sidebar = FeatureCatalog["app.sc.sidebar"]!!
        assertEquals(
            listOf(
                listOf(SidebarKeys.ICON_COUNT_MODE, SidebarKeys.ICON_COUNT_CUSTOM, SidebarKeys.RECENT_COUNT),
                listOf(SidebarKeys.DUAL_ROW, SidebarKeys.COLUMN_SPACING),
                listOf(SidebarKeys.HEIGHT_SCALE, SidebarKeys.WIDTH_SCALE, SidebarKeys.ICON_SCALE),
                listOf(SidebarKeys.CARD_RADIUS, SidebarKeys.CAPSULE_BUTTON, SidebarKeys.CAPSULE_ADVANCED_MATERIAL),
            ),
            sidebar.sections.map { section -> section.specs.map { it.key } },
        )
        val appearance = FeatureCatalog[KEY_APPEARANCE]!!
        assertEquals(PowerMenuKeys.MULTI_FUNCTION, appearance.sections.last().specs.single().key)
        assertEquals(listOf(KEY_WALLPAPER, KEY_CC_RADIUS), appearance.sections.first().specs.map { it.key })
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
            mapOf("com.android.incallui" to R.string.phone_section_incall_ui),
            titleByPackage,
        )
        val phoneServiceSection = FeatureCatalog["app.phone_service"]!!.sections.single()
        assertEquals("com.android.phone", phoneServiceSection.componentPackage)
    }

    @Test
    fun imePageSharesUnifiedAvailabilityPackagesAndRefreshTracking() {
        val imePage = FeatureCatalog[KEY_IME]!!
        val sogouKeys = listOf(
            KEY_SOGOU_IME_GLASS,
            KEY_SOGOU_IME_BLUR_RADIUS,
            KEY_SOGOU_IME_CORNER_RADIUS,
            KEY_SOGOU_IME_PHRASE_POPUP_OFFSET,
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
            setOf(DeviceType.PAD),
            specsByKey[KEY_SOGOU_IME_PHRASE_POPUP_OFFSET]?.deviceScope,
        )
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
            KEY_MULTITASK_HOME,
            KEY_DISPLAY_SCREEN,
            KEY_BACKUP_POWER,
            "app.settings",
            KEY_APP_MANAGEMENT,
            KEY_NETWORK_COMMUNICATION,
            KEY_SECURITY_PRIVACY,
            KEY_WINDOW_MANAGER,
            KEY_SYSTEM_UI,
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
    fun informationArchitectureConvergesIntoScopeSections() {
        val statusBar = FeatureCatalog[KEY_STATUS_BAR_ROOT]!!
        assertEquals(KEY_SYSTEM_UI, statusBar.parentId)
        assertEquals(
            listOf(0, R.string.ext_sec_sb_behavior),
            statusBar.sections.map { it.titleRes },
        )

        val cc = FeatureCatalog[KEY_CONTROL_CENTER]!!
        assertEquals(KEY_SYSTEM_UI, cc.parentId)
        assertEquals(
            listOf(
                R.string.section_cc_style_buttons,
                R.string.section_cc_tile_extensions,
                R.string.section_cc_tile_effects,
                R.string.section_cc_media,
                R.string.cc_ext_section_carrier,
                R.string.cc_section_sliders,
                R.string.section_related_settings,
            ),
            cc.sections.map { it.titleRes },
        )
        assertEquals(listOf(KEY_GLASS, KEY_CC_RADIUS), cc.sections.last().specs.map { it.key })
        assertTrue(cc.sections.last().isRelatedJump)

        assertEquals(
            R.string.ext_sec_notif_expand,
            sectionOf(KEY_NOTIFICATION_CENTER, NotificationExtraKeys.DEFAULT_EXPAND).titleRes,
        )
        assertEquals(
            KEY_DISPLAY_SCREEN,
            FeatureCatalog.ownerOf(SystemServerExtraKeys.OVERLAY_NOTIFICATION_BLOCK)?.id,
        )

        val framework = FeatureCatalog[KEY_SYSTEM_FRAMEWORK]!!
        assertNull(framework.parentId)
        val frameworkChildIds = listOf(
            KEY_DISPLAY_SCREEN,
            KEY_WINDOW_MANAGER,
            KEY_VOLUME_SOUND,
            KEY_APP_MANAGEMENT,
            KEY_PACKAGE_SERVICE,
            KEY_NETWORK_COMMUNICATION,
            KEY_SECURITY_PRIVACY,
            KEY_KEYBOARD_ASSISTANT,
        )
        assertEquals(frameworkChildIds, framework.sections.single().specs.map { it.key })
        assertEquals(frameworkChildIds, FeatureCatalog.childrenOf(KEY_SYSTEM_FRAMEWORK).map { it.id })
        for (id in frameworkChildIds) assertEquals(KEY_SYSTEM_FRAMEWORK, FeatureCatalog[id]?.parentId)

        val systemUi = FeatureCatalog[KEY_SYSTEM_UI]!!
        assertNull(systemUi.parentId)
        val systemUiChildIds = listOf(
            KEY_STATUS_BAR_ROOT,
            KEY_CONTROL_CENTER,
            KEY_NOTIFICATION_CENTER,
            KEY_VOLUME_PANEL,
            KEY_GLASS,
            KEY_APPEARANCE,
        )
        assertEquals(systemUiChildIds, systemUi.sections.single().specs.map { it.key })
        assertEquals(systemUiChildIds, FeatureCatalog.childrenOf(KEY_SYSTEM_UI).map { it.id })
        for (id in systemUiChildIds) assertEquals(KEY_SYSTEM_UI, FeatureCatalog[id]?.parentId)

        val volume = FeatureCatalog[KEY_VOLUME_SOUND]!!
        assertEquals(
            listOf(R.string.ext_sec_vol_limit, R.string.volume_sound_section_silent, R.string.section_related_settings),
            volume.sections.map { it.titleRes },
        )
        assertEquals(
            listOf(
                SystemServerExtraKeys.DEFAULT_VOLUME_STREAM,
                SystemServerExtraKeys.SAFE_VOLUME_MODE,
                MediaVolumeStepsKeys.MASTER,
                MediaVolumeStepsKeys.STEPS,
            ),
            volume.sections[0].specs.map { it.key },
        )
        assertEquals("app.bluetooth", FeatureCatalog.ownerOf(BluetoothHighestSampleRateHook.KEY)?.id)
        val volumePanel = FeatureCatalog[KEY_VOLUME_PANEL]!!
        assertEquals(KEY_SYSTEM_UI, volumePanel.parentId)
        assertEquals(
            listOf(KEY_VOLUME_BAR_LAYOUT, sideVolumeKey(), KEY_APP_VOLUME),
            volumePanel.sections.single().specs.map { it.key },
        )
        assertEquals(KEY_VOLUME_PANEL, FeatureCatalog[KEY_APP_VOLUME]?.parentId)
        assertEquals(KEY_VOLUME_PANEL, FeatureCatalog[KEY_VOLUME_BAR_LAYOUT]?.parentId)

        val display = FeatureCatalog[KEY_DISPLAY_SCREEN]!!
        assertEquals(KEY_SYSTEM_FRAMEWORK, display.parentId)
        assertEquals(listOf(0, 0), display.sections.map { it.titleRes })
        assertEquals(
            listOf(
                KEY_DARK_MODE_SCHEDULE,
                SystemServerExtraKeys.FORCE_DARK_ALL_APPS,
                SystemServerExtraKeys.ALLOW_ALL_ROTATIONS,
            ),
            display.sections[0].specs.map { it.key },
        )
        assertEquals(
            listOf(
                SystemServerExtraKeys.DISABLE_GLOBAL_WATERMARK,
                SystemServerExtraKeys.OVERLAY_NOTIFICATION_BLOCK,
                SystemServerExtraKeys.ALLOW_SCREEN_CAPTURE,
            ),
            display.sections[1].specs.map { it.key },
        )
        assertEquals(emptyList<String>(), FeatureCatalog.pageAvailabilityPackages(KEY_DISPLAY_SCREEN))
        assertEquals(listOf("system"), FeatureCatalog.requiredScopePackages(KEY_DISPLAY_SCREEN))
        assertEquals(KEY_BACKUP_POWER, FeatureCatalog.ownerOf(PowerKeeperKeys.CUSTOM_REFRESH_RATE)?.id)
        assertEquals(KEY_BACKUP_POWER, FeatureCatalog.ownerOf(MiSettingsExtraKeys.CUSTOM_REFRESH_RATE)?.id)
        assertEquals(
            listOf(
                R.string.display_section_refresh,
                R.string.power_section_background,
                R.string.power_section_battery_optimization,
            ),
            FeatureCatalog[KEY_BACKUP_POWER]!!.sections.map { it.titleRes },
        )
        assertEquals(12, FeatureCatalog.featureCountByPage[KEY_BACKUP_POWER])
        assertEquals("app.settings", FeatureCatalog.ownerOf(SettingsExtraKeys.ENTRY_AUTO_UI_MODE)?.id)
        assertEquals(KEY_APPEARANCE, FeatureCatalog[KEY_WALLPAPER]?.parentId)

        val settingsPage = FeatureCatalog["app.settings"]!!
        assertNull(settingsPage.parentId)
        assertEquals(
            listOf(
                R.string.settings_section_feature_entries,
                R.string.settings_section_dev_tools,
                R.string.display_screen_title,
            ),
            settingsPage.sections.map { it.titleRes },
        )
        assertEquals("app.settings", FeatureCatalog.ownerOf(SettingsExtraKeys.NEVER_SCREEN_TIMEOUT)?.id)
        assertEquals("app.settings", FeatureCatalog.ownerOf(SettingsExtraKeys.DISPLAY_ENHANCE_AI)?.id)
        assertEquals("app.settings", FeatureCatalog.ownerOf(SettingsExtraKeys.DISPLAY_ENHANCE_MEMC)?.id)
        assertEquals("app.settings", FeatureCatalog.ownerOf(SettingsExtraKeys.DISPLAY_ENHANCE_SR)?.id)
        assertEquals("app.settings", FeatureCatalog.ownerOf(SettingsExtraKeys.ENTRY_HYPER_AI)?.id)
        assertEquals("app.settings", FeatureCatalog.ownerOf(SettingsExtraKeys.DEV_FREEZER_SHOW)?.id)
        assertEquals("app.settings", FeatureCatalog.ownerOf(SettingsExtraKeys.DEV_SPEED_MODE_SHOW)?.id)
        assertEquals("app.settings", FeatureCatalog.ownerOf(SettingsExtraKeys.DEV_PEAK_FPS_SHOW)?.id)

        val network = FeatureCatalog[KEY_NETWORK_COMMUNICATION]!!
        assertEquals(KEY_SYSTEM_FRAMEWORK, network.parentId)
        assertEquals(3, network.sections.size)
        assertEquals(
            listOf(
                KEY_FIVE_G,
                SettingsExtraKeys.WIFI_PASSWORD_VIEW,
                SettingsExtraKeys.LINK_TURBO_RELAX,
                SystemServerExtraKeys.LINK_TURBO_TOAST_HIDE,
                SettingsExtraKeys.MORE_VPN_TYPES,
            ),
            network.sections[0].specs.map { it.key },
        )
        assertEquals(
            listOf(DeviceNameBypassKeys.MASTER, DeviceNameBypassKeys.SETTINGS_SIDE, DeviceNameBypassKeys.SERVER_SIDE),
            network.sections[1].specs.map { it.key },
        )
        assertEquals(R.string.network_connection_section_usb_otg, network.sections[2].titleRes)
        assertEquals(
            listOf(SettingsExtraKeys.OTG_KEEP_ALIVE),
            network.sections[2].specs.map { it.key },
        )
        assertEquals(KEY_NETWORK_COMMUNICATION, FeatureCatalog.ownerOf(SettingsExtraKeys.OTG_KEEP_ALIVE)?.id)
        assertEquals("app.nfc", FeatureCatalog.ownerOf(NfcKeys.DISABLE_SOUND)?.id)
        assertEquals("app.phone_service", FeatureCatalog.ownerOf(PhoneKeys.NETWORK_MODE_MENU)?.id)

        val security = FeatureCatalog[KEY_SECURITY_PRIVACY]!!
        assertEquals(KEY_SYSTEM_FRAMEWORK, security.parentId)
        assertEquals(
            listOf(
                R.string.security_section_auth,
                R.string.ext_sec_touch_auth,
                R.string.ext_sec_clipboard,
                R.string.ext_sec_storage_permission,
            ),
            security.sections.map { it.titleRes },
        )
        assertEquals(
            listOf(
                SettingsExtraKeys.OVERLAY_PERMISSION_DIRECT,
                SettingsExtraKeys.UNKNOWN_SOURCES_PERMISSION_DIRECT,
                SettingsExtraKeys.A11Y_DIRECT_PAGE,
                SettingsExtraKeys.A11Y_AUTO_GRANT,
                SettingsExtraKeys.A11Y_WHITELIST,
                ExternalStorageExtraKeys.DISABLE_FOLDER_CANT_USE,
            ),
            sectionOf(KEY_SECURITY_PRIVACY, SettingsExtraKeys.OVERLAY_PERMISSION_DIRECT).specs.map { it.key },
        )
        assertNull(FeatureCatalog[KEY_PACKAGE_INSTALLER]?.parentId)
        assertTrue(FeatureCatalog.isHomeEntry(KEY_PACKAGE_INSTALLER))
        assertEquals(KEY_SECURITY_PRIVACY, FeatureCatalog[KEY_PASSKEY]?.parentId)

        assertEquals(listOf(KEY_WALLPAPER, KEY_CC_RADIUS), FeatureCatalog[KEY_APPEARANCE]!!.sections.first().specs.map { it.key })
        assertFalse(FeatureCatalog[KEY_APPEARANCE]!!.sections.first().isRelatedJump)
        assertEquals(24, FeatureCatalog.CATALOG_VERSION)
    }

    @Test
    fun keyboardAssistantPageKeepsMigrationContract() {
        val page = FeatureCatalog[KEY_KEYBOARD_ASSISTANT]!!
        assertEquals(KEY_SYSTEM_FRAMEWORK, page.parentId)
        assertEquals(R.string.keyboard_assistant_title, page.titleRes)
        assertEquals(listOf(R.string.keyboard_assistant_alias), page.aliases)
        assertEquals(
            listOf(
                R.string.keyboard_assistant_section_scope,
                R.string.keyboard_assistant_section_keys,
                R.string.keyboard_assistant_section_input,
                R.string.keyboard_assistant_section_notice,
            ),
            page.sections.map { it.titleRes },
        )
        val sectionKeys = page.sections.map { section -> section.specs.map { it.key } }
        assertEquals(
            listOf(
                listOf(KeyboardKeys.ENABLED, KeyboardKeys.APPS),
                listOf(KeyboardKeys.MODE, KeyboardKeys.ALL_SHORTCUTS),
                listOf(KeyboardKeys.AUTO_IME, KeyboardKeys.IME, KeyboardKeys.IME_ONCE),
                listOf(
                    KeyboardKeys.NOTIFY,
                    KeyboardKeys.NOTIFY_OPEN,
                    KeyboardKeys.NOTIFY_SWITCHED,
                    KeyboardKeys.NOTIFY_DISMISS,
                    KeyboardKeys.NOTIFY_TITLE,
                ),
            ),
            sectionKeys,
        )
        assertEquals(12, FeatureCatalog.featureCountByPage[KEY_KEYBOARD_ASSISTANT])
        assertEquals(emptyList<String>(), FeatureCatalog.pageAvailabilityPackages(KEY_KEYBOARD_ASSISTANT))
        assertEquals(listOf("system"), FeatureCatalog.requiredScopePackages(KEY_KEYBOARD_ASSISTANT))

        val byKey = page.sections.flatMap { it.specs }.associateBy { it.key }
        assertEquals(12, byKey.size)
        for ((key, spec) in byKey) {
            assertEquals("$key target packages", listOf("system"), spec.targetPackages)
            if (key != KeyboardKeys.APPS) {
                assertTrue("$key summary missing", spec.summaryRes != 0)
            }
            if (key != KeyboardKeys.ENABLED) {
                assertNotNull("$key must depend on the master switch chain", spec.dependsOn)
            }
        }
        byKey.getValue(KeyboardKeys.ENABLED).let {
            assertEquals(OptionType.SWITCH, it.type)
            assertFalse(it.defaultBoolean)
            assertTrue(it.showStatus)
        }
        byKey.getValue(KeyboardKeys.APPS).let {
            assertEquals(OptionType.PACKAGE_LIST, it.type)
            assertEquals(KeyboardKeys.ENABLED, it.dependsOn)
        }
        byKey.getValue(KeyboardKeys.MODE).let {
            assertEquals(OptionType.DROPDOWN, it.type)
            assertEquals(KeyboardKeys.MODE_COMPATIBILITY, it.defaultString)
            assertEquals(
                listOf(KeyboardKeys.MODE_COMPATIBILITY, KeyboardKeys.MODE_DIRECT),
                it.entryValues,
            )
            assertEquals(2, it.entryResIds.size)
            assertEquals(KeyboardKeys.ENABLED, it.dependsOn)
        }
        byKey.getValue(KeyboardKeys.ALL_SHORTCUTS).let {
            assertEquals(OptionType.SWITCH, it.type)
            assertTrue(it.defaultBoolean)
            assertEquals(KeyboardKeys.ENABLED, it.dependsOn)
        }
        byKey.getValue(KeyboardKeys.AUTO_IME).let {
            assertFalse(it.defaultBoolean)
            assertEquals(KeyboardKeys.ENABLED, it.dependsOn)
        }
        byKey.getValue(KeyboardKeys.IME).let {
            assertEquals(OptionType.TEXT, it.type)
            assertEquals("", it.defaultString)
            assertEquals(KeyboardKeys.AUTO_IME, it.dependsOn)
        }
        byKey.getValue(KeyboardKeys.IME_ONCE).let {
            assertFalse(it.defaultBoolean)
            assertEquals(KeyboardKeys.AUTO_IME, it.dependsOn)
        }
        byKey.getValue(KeyboardKeys.NOTIFY).let {
            assertTrue(it.defaultBoolean)
            assertEquals(KeyboardKeys.ENABLED, it.dependsOn)
        }
        for (key in listOf(
            KeyboardKeys.NOTIFY_OPEN,
            KeyboardKeys.NOTIFY_SWITCHED,
            KeyboardKeys.NOTIFY_DISMISS,
        )) {
            val spec = byKey.getValue(key)
            assertTrue("$key default", spec.defaultBoolean)
            assertEquals("$key dependency", KeyboardKeys.NOTIFY, spec.dependsOn)
        }
        byKey.getValue(KeyboardKeys.NOTIFY_TITLE).let {
            assertEquals(OptionType.TEXT, it.type)
            assertEquals("", it.defaultString)
            assertEquals(KeyboardKeys.NOTIFY, it.dependsOn)
        }
        for (key in byKey.keys) {
            assertEquals(KEY_KEYBOARD_ASSISTANT, FeatureCatalog.ownerOf(key)?.id)
            assertEquals(KEY_KEYBOARD_ASSISTANT, FeatureCatalog.destinationFor(key)?.pageId)
            assertEquals(key, FeatureCatalog.destinationFor(key)?.searchTarget)
        }
        assertEquals(
            KEY_KEYBOARD_ASSISTANT,
            FeatureCatalog.destinationFor(KEY_KEYBOARD_ASSISTANT)?.pageId,
        )
        assertNull(FeatureCatalog.destinationFor(KEY_KEYBOARD_ASSISTANT)?.searchTarget)
    }

    private fun sideVolumeKey(): String = PercentLocation.entryKey(PercentLocation.SIDE_VOLUME)

    @Test
    fun homeDetailAndSearchShareSummaryStatusPriority() {
        fun summary(
            loading: Boolean = false,
            hostInstalled: Boolean = true,
            entryAvailable: Boolean = true,
            scopeMissing: Boolean = false,
            custom: String? = null,
        ) = resolveHomeEntrySummary(
            loading = loading,
            hostInstalled = hostInstalled,
            entryAvailable = entryAvailable,
            scopeMissing = scopeMissing,
            featureCount = 0,
            summaryText = custom,
            checkingText = "checking",
            installedText = "installed",
            partialText = "partial",
            notInstalledText = "not_installed",
            scopeMissingText = "scope_missing",
            featureCountText = "",
        )

        assertEquals("checking", summary(loading = true, hostInstalled = false, entryAvailable = false))
        assertEquals("not_installed", summary(hostInstalled = false, entryAvailable = false))
        assertEquals("partial", summary(hostInstalled = false, entryAvailable = true))
        assertEquals("scope_missing", summary(scopeMissing = true))
        assertEquals("installed", summary())
        assertEquals("custom", summary(custom = "custom"))
    }

    @Test
    fun systemScopedScreenshotChordKeepsScopeAvailabilityAndCatalogSync() {
        val chordKey = SystemServerExtraKeys.SCREENSHOT_CHORD_NO_DELAY
        val spec = FeatureCatalog["app.screenshot"]!!.sections
            .flatMap { it.specs }
            .first { it.key == chordKey }
        assertEquals(listOf("system"), spec.targetPackages)
        assertFalse(spec.defaultBoolean)
        assertEquals("app.settings", FeatureCatalog.ownerOf(SettingsExtraKeys.ENTRY_HYPER_AI)?.id)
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
            assertEquals(entry.gateAvailabilityPackages, FeatureCatalog.pageAvailabilityPackages(entry.destination.pageId))
            val page = FeatureCatalog[entry.destination.pageId]!!
            val directScope = pageScopePackages(page.appPackages, page.sections)
            val hasDirectLeaves = page.sections.any { section ->
                !section.isRelatedJump && section.specs.any { it.type != OptionType.ARROW }
            }
            if (hasDirectLeaves || directScope.isNotEmpty()) {
                assertEquals(
                    page.id,
                    pageEntryGatePackages(directScope, page.sections),
                    entry.gateAvailabilityPackages,
                )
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
        assertEquals(
            basePackages,
            pageEntryGatePackages(
                basePackages,
                listOf(
                    CatalogSection(
                        titleRes = 1,
                        componentPackage = "com.miui.screenshot",
                        specs = listOf(pureSystemSpec),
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
        assertEquals("com.android.incallui", phoneEntry.iconPackage)
        assertEquals(listOf("com.android.incallui"), phoneEntry.packageNames)
        val phonePage = FeatureCatalog["app.phone"]!!
        val incallSection = phonePage.sections.single { it.componentPackage == "com.android.incallui" }
        incallSection.specs.forEach { spec ->
            assertEquals(listOf("com.android.incallui"), FeatureCatalog.availabilityPackages(spec.key))
        }
        val serviceEntry = FeatureCatalog.appSearchEntry("app.phone_service")!!
        assertEquals("com.android.phone", serviceEntry.iconPackage)
        assertEquals(listOf("com.android.phone"), serviceEntry.packageNames)
        FeatureCatalog["app.phone_service"]!!.sections.single().specs.forEach { spec ->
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
            if (expectedScope.isNotEmpty()) {
                assertEquals(page.id, expectedScope, entry.availabilityPackages)
            }
            if (entryPackages.isEmpty()) {
                assertTrue("${page.id} without real packages must not be install-gated", entry.gateAvailabilityPackages.isEmpty())
            }
            page.sections.forEach { section ->
                section.specs.filter { it.type != OptionType.ARROW }.forEach { spec ->
                    val availability = FeatureCatalog.availabilityPackages(spec.key)
                    if (section.componentPackage.isNullOrBlank() && spec.targetPackages.isNotEmpty() && realTargetPackages(spec.targetPackages).isEmpty()) {
                        assertEquals(
                            "${spec.key} explicit system-scoped leaf must not be gated by host app",
                            emptyList<String>(),
                            availability,
                        )
                    } else {
                        val declaredLeafTargets = realTargetPackages(spec.targetPackages)
                        val undeclared = availability.filter { it !in entryPackages && it !in declaredLeafTargets }
                        assertTrue("${spec.key} has no availability packages", availability.isNotEmpty())
                        assertTrue(
                            "${spec.key} availability $availability not in page packages $entryPackages or its declared targets",
                            undeclared.isEmpty(),
                        )
                    }
                }
            }
        }

        val longPressOwner = FeatureCatalog.ownerOf(KEY_LONG_PRESS_HOME_INTENT_BALL)!!
        assertEquals("app.voiceassist", longPressOwner.id)
        assertEquals(
            listOf("com.miui.voiceassist", "com.android.systemui"),
            FeatureCatalog.availabilityPackages(KEY_LONG_PRESS_HOME_INTENT_BALL),
        )
        assertEquals(
            listOf("com.miui.voiceassist"),
            FeatureCatalog.pageAvailabilityPackages("app.voiceassist"),
        )
        assertEquals(
            listOf("com.android.systemui", "com.miui.screenshot"),
            FeatureCatalog.availabilityPackages(StatusBarExtraKeys.HIDE_BEFORE_SCREENSHOT),
        )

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
    fun homeGroupsFlattenScopeFirstEntriesAndKeepSystemScopeUngated() {
        val groups = FeatureCatalog.homeGroups
        assertEquals(6, groups.size)
        assertEquals(55, groups.flatMap { it.rows }.size)
        assertTrue(groups.all { it.rows.isNotEmpty() })
        assertEquals(KEY_SYSTEM_FRAMEWORK, groups.first().rows.first().pageId)
        assertTrue(FeatureCatalog.isHomeEntry(KEY_SYSTEM_FRAMEWORK))
        assertTrue(FeatureCatalog.isHomeEntry(KEY_SYSTEM_UI))
        assertTrue(FeatureCatalog.isHomeEntry(KEY_MULTITASK_HOME))

        val entryIds = FeatureCatalog.appSearchEntries.map { it.destination.pageId }
        assertEquals(entryIds.size, entryIds.distinct().size)
        assertTrue(entryIds.containsAll(groups.flatMap { it.rows }.map { it.pageId }))
        assertTrue(entryIds.contains(KEY_BARRAGE))

        val frameworkEntry = FeatureCatalog.appSearchEntry(KEY_SYSTEM_FRAMEWORK)!!
        assertEquals("android", frameworkEntry.iconPackage)
        assertEquals(listOf("system"), frameworkEntry.scopePackages)
        assertTrue(frameworkEntry.gateAvailabilityPackages.isEmpty())
        assertTrue(FeatureCatalog.availabilityPackages(KEY_VOICE_TRIGGER).isNotEmpty())

        assertEquals(listOf(R.string.app_camera_title), FeatureCatalog.pageTitlePath("app.camera"))
        assertEquals(
            listOf(R.string.feature_system_ui, R.string.section_status_bar, R.string.sb_icon_title),
            FeatureCatalog.pageTitlePath(KEY_STATUS_BAR),
        )
        assertFalse(FeatureCatalog.pageTitlePath(KEY_STATUS_BAR).contains(groups.first().titleRes))

        FeatureCatalog.pages.forEach { page ->
            val scopes = FeatureCatalog.requiredScopePackages(page.id)
            assertTrue("required scopes must be at most one package for ${page.id}: $scopes", scopes.size <= 1)
            assertFalse("required scopes must not contain wildcard for ${page.id}", "*" in scopes)
            assertFalse("required scopes must canonicalize android for ${page.id}", "android" in scopes)
        }
        assertEquals(listOf("com.android.incallui"), FeatureCatalog.requiredScopePackages("app.phone"))
        assertEquals(listOf("system"), FeatureCatalog.requiredScopePackages(KEY_SYSTEM_FRAMEWORK))
        assertEquals(listOf("com.miui.home"), FeatureCatalog.requiredScopePackages(KEY_MULTITASK_HOME))
        assertEquals(emptyList<String>(), FeatureCatalog.requiredScopePackages("app.downloads"))
        assertEquals(emptyList<String>(), FeatureCatalog.requiredScopePackages(KEY_AOD_DISPLAY))
        assertEquals(emptyList<String>(), FeatureCatalog.requiredScopePackages(KEY_NETWORK_COMMUNICATION))
        FeatureCatalog.appSearchEntries.forEach { entry ->
            assertEquals(entry.scopePackages, FeatureCatalog.requiredScopePackages(entry.destination.pageId))
        }
    }

    @Test
    fun pureNavigationPagesDeriveTargetsInsteadOfTreatingEmptyTargetsAsInstalled() {
        val homeEntry = FeatureCatalog.appSearchEntry(KEY_MULTITASK_HOME)!!
        assertEquals(listOf("com.miui.home"), homeEntry.availabilityPackages)
        assertEquals(listOf("com.miui.home"), homeEntry.gateAvailabilityPackages)
        assertEquals(listOf("com.miui.home"), homeEntry.scopePackages)

        val aggregateUninstalled = aggregateInstallStatus(
            listOf(AppInstallStatus(loading = false, installed = false)),
        )
        assertFalse("uninstalled launcher must not be reported installed", aggregateUninstalled.installed)
        assertFalse(pageEntryInstallEnabled(homeEntry.gateAvailabilityPackages, aggregateUninstalled.installed))

        val deviceConnect = FeatureCatalog.appSearchEntry(KEY_DEVICE_CONNECT)!!
        assertTrue("device connect pure navigation page must derive real target packages", deviceConnect.availabilityPackages.isNotEmpty())
        val deviceAllUninstalled = aggregateInstallStatus(
            deviceConnect.availabilityPackages.map { AppInstallStatus(loading = false, installed = false) },
        )
        assertFalse(deviceAllUninstalled.installed)
        if (deviceConnect.gateAvailabilityPackages.isNotEmpty()) {
            assertFalse(pageEntryInstallEnabled(deviceConnect.gateAvailabilityPackages, deviceAllUninstalled.installed))
        }

        assertTrue(FeatureCatalog.pageAvailabilityPackages(KEY_APP_FONT).isEmpty())
        assertTrue(FeatureCatalog.requiredScopePackages(KEY_APP_FONT).isEmpty())
        val appearanceGate = FeatureCatalog.pageAvailabilityPackages(KEY_APPEARANCE)
        assertFalse(appearanceGate.contains("system"))
        assertFalse(appearanceGate.contains("*"))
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
            setOf("com.android.incallui"),
            phoneTracking.toSet(),
        )
        assertFalse(phoneTracking.contains("com.android.camera"))
        assertTrue(FeatureCatalog.pageTrackingPackages(KEY_SYSTEM_UI).contains("com.android.systemui"))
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
        FeatureCatalog["app.phone_service"]!!.sections
            .flatMap { it.specs }
            .forEach { spec ->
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
        assertEquals(FeatureCatalog.homeGroups, reversed.homeGroups)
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
    fun statusBarNotificationShareAndDeviceCenterFeaturePagesAreWired() {
        assertEquals(
            listOf(
                0,
                R.string.ext_sec_sb_behavior,
            ),
            FeatureCatalog[KEY_STATUS_BAR_ROOT]!!.sections.map { it.titleRes },
        )
        assertEquals(
            listOf(
                StatusBarExtraKeys.SINGLE_TAP_ACTION,
                StatusBarExtraKeys.DOUBLE_TAP_ACTION,
                StatusBarExtraKeys.HIDE_BEFORE_SCREENSHOT,
                StatusBarExtraKeys.HIDE_ISLAND_BEFORE_SCREENSHOT,
            ),
            sectionOf(KEY_STATUS_BAR_ROOT, StatusBarExtraKeys.SINGLE_TAP_ACTION).specs.map { it.key },
        )

        val notification = FeatureCatalog[KEY_NOTIFICATION_CENTER]!!
        assertEquals(
            listOf(
                R.string.notification_section_display,
                R.string.notification_section_lockscreen,
                R.string.notification_section_lockscreen_status_bar,
                R.string.ext_sec_notif_expand,
                R.string.notification_section_ranking,
                R.string.notification_section_heads_up,
                R.string.notification_section_permissions,
                R.string.ext_sec_notif_remind,
                R.string.section_notification_focus_barrage,
            ),
            notification.sections.map { it.titleRes },
        )
        assertEquals(
            listOf(
                LockScreenExtraKeys.KEEP_START_CONTAINER,
                LockScreenExtraKeys.HIDE_CARRIER_SIM1,
                LockScreenExtraKeys.HIDE_CARRIER_SIM2,
            ),
            sectionOf(KEY_NOTIFICATION_CENTER, LockScreenExtraKeys.KEEP_START_CONTAINER).specs.map { it.key },
        )
        assertEquals(
            listOf(
                NotificationExtraKeys.DEFAULT_EXPAND,
                NotificationExtraKeys.DEFAULT_EXPAND_PACKAGES,
                NotificationExtraKeys.AUTO_EXPAND,
                NotificationExtraKeys.AUTO_EXPAND_IGNORE_FOCUS,
            ),
            sectionOf(KEY_NOTIFICATION_CENTER, NotificationExtraKeys.AUTO_EXPAND).specs.map { it.key },
        )
        assertEquals(
            listOf(KEY_PINNED_NOTIFICATION_RULES),
            sectionOf(KEY_NOTIFICATION_CENTER, KEY_PINNED_NOTIFICATION_RULES).specs.map { it.key },
        )
        assertEquals(
            listOf(
                NotificationKeys.ALLOW_FLOAT,
                NotificationKeys.ALLOW_EDIT,
                NotificationKeys.IMPORTANCE,
                SettingsExtraKeys.MORE_NOTIFICATION_PREFS,
                NotificationExtraKeys.CHANNEL_MENU_REDIRECT,
                NotificationExtraKeys.DISABLE_WHITELIST,
            ),
            sectionOf(KEY_NOTIFICATION_CENTER, NotificationExtraKeys.DISABLE_WHITELIST).specs.map { it.key },
        )
        assertEquals(
            listOf(
                XmsfKeys.UNLOCK_FOCUS_AUTH_WHITELIST,
                SuperIslandKeys.NOTIFICATION_WHITELIST,
                SuperIslandKeys.MEDIA_WHITELIST,
                SuperIslandKeys.HEADS_UP_BLEND,
                KEY_BARRAGE,
            ),
            sectionOf(KEY_NOTIFICATION_CENTER, SuperIslandKeys.NOTIFICATION_WHITELIST).specs.map { it.key },
        )

        val pinnedPage = FeatureCatalog[KEY_PINNED_NOTIFICATION_RULES]!!
        assertEquals(KEY_NOTIFICATION_CENTER, pinnedPage.parentId)
        assertEquals(CatalogPageKind.PINNED_NOTIFICATION_RULES, pinnedPage.kind)
        assertEquals(
            listOf(
                NotificationExtraKeys.PINNED_APPS_ENABLED,
                NotificationExtraKeys.PINNED_APPS_RULES,
            ),
            pinnedPage.sections.single().specs.map { it.key },
        )

        val systemMenu = FeatureCatalog["feature_system_menu"]!!
        assertEquals(
            listOf(
                IntentResolverKeys.SHARE_PANEL_STYLE,
                IntentResolverKeys.RERANK_TARGETS,
                IntentResolverKeys.RERANK_STRICT,
                KEY_SHARE_TARGET_RULES,
            ),
            sectionOf("feature_system_menu", IntentResolverKeys.SHARE_PANEL_STYLE).specs.map { it.key },
        )
        val sharePage = FeatureCatalog[KEY_SHARE_TARGET_RULES]!!
        assertEquals("feature_system_menu", sharePage.parentId)
        assertEquals(CatalogPageKind.SHARE_TARGET_RULES, sharePage.kind)
        assertEquals(
            listOf(IntentResolverKeys.RERANK_MAP),
            sharePage.sections.single().specs.map { it.key },
        )
        assertTrue(systemMenu.sections.any { it.titleRes == R.string.share_panel_section })

        val deviceCenter = FeatureCatalog[KEY_DEVICE_CENTER]!!
        assertEquals(
            listOf(
                KEY_DEVICE_CENTER_HIDE_MORE,
                KEY_DEVICE_CENTER_ONE_ROW,
                KEY_DEVICE_CENTER_LANDSCAPE_RIGHT,
                KEY_DEVICE_CENTER_SHRINK_HIT_AREA,
            ),
            sectionOf(KEY_DEVICE_CENTER, KEY_DEVICE_CENTER_ONE_ROW).specs.map { it.key },
        )
        assertEquals(KEY_DEVICE_CENTER, FeatureCatalog.ownerOf(KEY_DEVICE_CENTER_ONE_ROW)?.id)
        assertEquals(KEY_DEVICE_CENTER, FeatureCatalog.ownerOf(KEY_DEVICE_CENTER_HIDE_MORE)?.id)
        assertEquals(3, deviceCenter.sections.size)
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

    @Test
    fun cameraAndMediaEditorUseScenarioSectionsAndIndependentUnlocks() {
        val camera = FeatureCatalog["app.camera"]!!
        assertEquals(
            listOf(
                R.string.app_section_camera_palette,
                R.string.app_section_camera_leica,
                R.string.app_section_camera_legendary,
                R.string.app_section_camera_watermark,
                R.string.app_section_camera_enhance,
                R.string.app_section_camera_advanced,
                R.string.app_section_camera_hidden_mode,
            ),
            camera.sections.map { it.titleRes },
        )
        val cameraKeys = camera.sections.flatMap { it.specs }.map { it.key }
        assertEquals(
            listOf(
                CameraKeys.PALETTE_CAMERA,
                CameraKeys.CAMERA_LEICA_UI,
                CameraKeys.CAMERA_LEICA_VIBRANT,
                CameraKeys.CAMERA_LEGENDARY_MOMENT,
                CameraKeys.M10R_DOWNLOAD,
                CameraKeys.M10R_UNINSTALL,
                CameraKeys.CAMERA_WATERMARK_UNLOCK,
                CameraKeys.CUSTOM_WATERMARK_ENABLE,
                CameraKeys.CUSTOM_WATERMARK_BRAND,
                CameraKeys.CUSTOM_WATERMARK_MODEL,
                CameraKeys.CAMERA_HIDE_COMPOSITION_GUIDE,
                CameraKeys.CAMERA_MODE_EDIT_UNLOCK,
                CameraKeys.UNLOCK_ULTRA_QUALITY,
                CameraKeys.ENABLE_LAB,
                CameraKeys.UNLOCK_EYE_TRACKING,
                CameraKeys.UNLOCK_MODE_AI_WATERMARK,
                CameraKeys.UNLOCK_MODE_NIGHT,
                CameraKeys.UNLOCK_MODE_MOON,
                CameraKeys.UNLOCK_MODE_STREET,
                CameraKeys.UNLOCK_MODE_CINEMATIC,
                CameraKeys.UNLOCK_MODE_POLAROID,
                CameraKeys.UNLOCK_MODE_PIXEL,
                CameraKeys.UNLOCK_MODE_DOC,
                CameraKeys.UNLOCK_MODE_CLONE,
                CameraKeys.UNLOCK_MODE_ID_PHOTO,
            ),
            cameraKeys,
        )
        val legendary = specsByKey[CameraKeys.CAMERA_LEGENDARY_MOMENT]!!
        assertEquals(
            listOf(CameraKeys.TARGET_PACKAGE, MediaEditorKeys.TARGET_PACKAGE),
            legendary.targetPackages,
        )
        assertFalse(legendary.defaultBoolean)
        assertEquals(
            CameraKeys.CAMERA_LEGENDARY_MOMENT,
            specsByKey[CameraKeys.M10R_DOWNLOAD]?.dependsOn,
        )
        assertEquals(OptionType.ARROW, specsByKey[CameraKeys.M10R_UNINSTALL]?.type)
        assertEquals(CameraKeys.ENABLE_LAB, specsByKey[CameraKeys.UNLOCK_EYE_TRACKING]?.dependsOn)
        val newSwitches = cameraKeys.filter { key ->
            key.startsWith("b3_camera_") && key !in setOf(
                CameraKeys.CAMERA_LEGENDARY_MOMENT,
                CameraKeys.CUSTOM_WATERMARK_ENABLE,
                CameraKeys.CUSTOM_WATERMARK_BRAND,
                CameraKeys.CUSTOM_WATERMARK_MODEL,
                CameraKeys.UNLOCK_ULTRA_QUALITY,
                CameraKeys.ENABLE_LAB,
                CameraKeys.UNLOCK_EYE_TRACKING,
                CameraKeys.M10R_DOWNLOAD,
                CameraKeys.M10R_UNINSTALL,
            )
        }
        assertEquals(16, newSwitches.size)
        newSwitches.forEach { key ->
            val spec = specsByKey[key]!!
            assertFalse("$key must default off", spec.defaultBoolean)
            assertEquals(CameraKeys.TARGET_PACKAGE, spec.targetPackages.single())
        }
        assertEquals(
            null,
            specsByKey[CameraKeys.LEGACY_FORCE_CLOUD_WATERMARK],
        )

        val editor = FeatureCatalog["app.mediaeditor"]!!
        assertEquals(
            listOf(
                R.string.app_section_mediaeditor_palette,
                R.string.app_section_mediaeditor_m3,
                R.string.app_section_mediaeditor_editing,
                R.string.app_section_mediaeditor_watermark,
                R.string.app_section_mediaeditor_frames,
                R.string.app_section_mediaeditor_disney,
            ),
            editor.sections.map { it.titleRes },
        )
        assertEquals(
            listOf(MediaEditorKeys.PALETTE_EDITOR),
            editor.sections[0].specs.map { it.key },
        )
        assertEquals(
            listOf(MediaEditorKeys.MONOPAN_TEST, MediaEditorKeys.MONOPAN_RENDER),
            editor.sections[1].specs.map { it.key },
        )
        assertTrue(editor.sections[1].specs.all { it.type == OptionType.ARROW })
        assertFalse(specsByKey[MediaEditorKeys.PALETTE_EDITOR]!!.defaultBoolean)
        assertEquals(null, specsByKey[MediaEditorKeys.LOCAL_MONOPAN])
    }
}
