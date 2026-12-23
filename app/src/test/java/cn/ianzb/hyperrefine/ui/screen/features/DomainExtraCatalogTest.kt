package cn.ianzb.hyperrefine.ui.screen.features

import cn.ianzb.hyperrefine.hook.browser.BrowserKeys
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.settings.SettingsExtraKeys
import cn.ianzb.hyperrefine.hook.systemserver.SystemServerExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.controlcenter.ControlCenterExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarExtraKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType
import cn.ianzb.hyperrefine.ui.screen.subpage.AppPageRoute
import cn.ianzb.hyperrefine.ui.screen.subpage.AppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.decodeAppSubPageRoute
import cn.ianzb.hyperrefine.ui.screen.subpage.encodeAppSubPageRoute
import cn.ianzb.hyperrefine.ui.screen.subpage.popAppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.pushAppSubPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DomainExtraCatalogTest {

    private val domainSpecs = DomainExtraSpecs.all()
    private val domainLeafSpecs = domainSpecs.filter { it.type != OptionType.ARROW }
    private val allFeatureSpecs = featureSpecs()
    private val allByKey = allFeatureSpecs.associateBy { it.key }

    @Test
    fun domainSpecsHaveUniqueKeysAndEveryLeafIsCatalogedExactlyOnce() {
        val duplicates = domainSpecs.groupBy { it.key }.filterValues { it.size > 1 }.keys
        assertTrue("duplicate domain spec keys: $duplicates", duplicates.isEmpty())

        for (spec in domainLeafSpecs) {
            assertNotNull("domain leaf ${spec.key} has no catalog owner", FeatureCatalog.ownerOf(spec.key))
            val placements = FeatureCatalog.pages.sumOf { page ->
                page.sections.sumOf { section -> section.specs.count { it.key == spec.key } }
            }
            assertEquals("${spec.key} section placement count", 1, placements)
            assertFalse("domain leaf ${spec.key} missing search labels", FeatureCatalog.searchLabels[spec.key].isNullOrEmpty())
            assertTrue("domain leaf ${spec.key} missing title", spec.titleRes != 0)
        }
    }

    @Test
    fun everyDomainSpecResolvesToItsConcreteDestination() {
        for (spec in domainSpecs) {
            val destination = FeatureCatalog.destinationFor(spec.key)
            assertNotNull("missing destination for ${spec.key}", destination)
            destination!!
            assertNotNull("destination page missing for ${spec.key}", FeatureCatalog[destination.pageId])
            if (spec.type == OptionType.ARROW) {
                val owner = FeatureCatalog.ownerOf(spec.key)!!
                assertEquals("page arrow key must equal target page id", destination.pageId, spec.key)
                assertTrue("page arrow must leave ordinary page", destination.pageId != owner.id)
                assertNull("ordinary page arrow must not trigger highlight", destination.searchTarget)
            } else {
                assertEquals("leaf destination must target concrete key ${spec.key}", spec.key, destination.searchTarget)
            }
        }
    }

    @Test
    fun scopeTargetsAreValidAndCrossDependenciesStayOnSamePage() {
        val pkgPattern = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+")
        for (spec in domainSpecs) {
            if (spec.type == OptionType.ARROW) continue
            assertTrue("targetPackages blank on ${spec.key}", spec.targetPackages.isNotEmpty())
            for (pkg in spec.targetPackages) {
                if (pkg == "system") continue
                assertTrue("invalid target package '$pkg' on ${spec.key}", pkgPattern.matches(pkg))
            }
            spec.dependsOn?.let { depKey ->
                val depSpec = allByKey[depKey]
                assertNotNull("${spec.key} depends on unknown $depKey", depSpec)
                assertEquals(
                    "${spec.key} dependency $depKey must be on same page",
                    FeatureCatalog.ownerOf(spec.key)?.id,
                    FeatureCatalog.ownerOf(depKey)?.id,
                )
            }
        }
    }

    @Test
    fun switchesAreOffByDefaultAndPreCheckedChildrenRequireOffByDefaultMaster() {
        for (spec in domainSpecs) {
            if (spec.type != OptionType.SWITCH) continue
            if (!spec.defaultBoolean) continue
            // 子开关预勾选仅在父开关未开启时整体保持关闭：沿 dependsOn 链必须到达默认关闭的开关。
            var cur: OptionSpec? = spec
            var guard = 0
            var reachesOffMaster = false
            val seen = mutableSetOf<String>()
            while (cur != null && cur.defaultBoolean) {
                assertTrue("dependsOn cycle at ${cur.key}", seen.add(cur.key))
                val depKey = cur.dependsOn
                assertNotNull("${spec.key} default-on without master chain", depKey)
                cur = allByKey[depKey!!]
                assertNotNull("dependsOn target missing in chain for ${spec.key}", cur)
                if (++guard > 16) throw AssertionError("dependsOn chain too long from ${spec.key}")
            }
            reachesOffMaster = cur != null && !cur.defaultBoolean && cur.type == OptionType.SWITCH
            assertTrue("${spec.key} must reach a default-off SWITCH master", reachesOffMaster)
        }
    }

    @Test
    fun highRiskSystemSwitchesDefaultOffAndHaveSummaries() {
        val highRiskKeys = listOf(
            SystemServerExtraKeys.CORE_PATCH_ENABLE,
            SystemServerExtraKeys.CORE_PATCH_DOWNGR,
            SystemServerExtraKeys.CORE_PATCH_AUTH_CREAK,
            SystemServerExtraKeys.CORE_PATCH_DISABLE_INTEGRITY,
            SystemServerExtraKeys.CORE_PATCH_SHARED_USER,
            SystemServerExtraKeys.CORE_PATCH_DIGEST_CREAK,
            SystemServerExtraKeys.CORE_PATCH_EXACT_SIGNATURE_CHECK,
            SystemServerExtraKeys.CORE_PATCH_USE_PRE_SIGNATURE,
            SystemServerExtraKeys.CORE_PATCH_DISABLE_VERIFICATION_AGENT,
            SystemServerExtraKeys.CORE_PATCH_UNLOSS_FINGERPRINT,
            SystemServerExtraKeys.BYPASS_UNKNOWN_SOURCES,
            SystemServerExtraKeys.BYPASS_ISOLATION_VIOLATION,
            SystemServerExtraKeys.PROTECTED_DISABLE_BYPASS,
            SystemServerExtraKeys.PROTECTED_FREEZE_ALLOW,
            SystemServerExtraKeys.PROTECTED_DISABLE_GLOBAL,
            SystemServerExtraKeys.ALLOW_UNTRUSTED_TOUCH,
            SystemServerExtraKeys.DISABLE_72H_PIN_VERIFY,
            SystemServerExtraKeys.PMS_BYPASS_LOW_API,
            SystemServerExtraKeys.PMS_ALLOW_SYSTEM_UPDATE,
            SystemServerExtraKeys.PMS_DISABLE_PERSISTENT,
            SettingsExtraKeys.A11Y_AUTO_GRANT,
            SecurityCenterExtraKeys.VIDEO_TEMP_LIMIT_REMOVE,
            SecurityCenterExtraKeys.SIMLOCK_MI_ACCOUNT_BYPASS,
            SecurityCenterExtraKeys.BUBBLE_ACTIVE_WHITELIST,
        )
        for (key in highRiskKeys) {
            val spec = allByKey[key]
            assertNotNull("missing high-risk spec $key", spec)
            assertEquals("high-risk switch $key must be SWITCH", OptionType.SWITCH, spec!!.type)
            assertFalse("high-risk switch $key must default off", spec.defaultBoolean)
            assertTrue("high-risk switch $key must have summary", spec.summaryRes != 0)
        }
    }

    @Test
    fun dropdownsAndSlidersHaveConsistentDefaultsAndRanges() {
        for (spec in domainSpecs) {
            when (spec.type) {
                OptionType.DROPDOWN -> {
                    assertTrue(spec.entryResIds.isNotEmpty())
                    assertEquals(spec.entryResIds.size, spec.entryValues.size)
                    assertEquals(spec.entryValues.size, spec.entryValues.toSet().size)
                    assertTrue("${spec.key} defaultString must be in entryValues", spec.defaultString in spec.entryValues)
                }
                OptionType.SLIDER -> {
                    assertTrue(spec.sliderMin < spec.sliderMax)
                    assertTrue(spec.sliderStep > 0f)
                    assertTrue(spec.defaultFloat in spec.sliderMin..spec.sliderMax)
                    assertTrue(spec.sliderValueLabelRes != 0)
                }
                else -> Unit
            }
        }
    }

    @Test
    fun statusBarBatteryAndMobileCustomEntriesRouteToTheirIconDetails() {
        val batteryKeys = listOf(
            StatusBarExtraKeys.BATTERY_HIDE_ICON,
            StatusBarExtraKeys.BATTERY_HIDE_DIGITAL,
            StatusBarExtraKeys.BATTERY_HIDE_PERCENT_MARK,
            StatusBarExtraKeys.BATTERY_HIDE_CHARGE,
        )
        val batterySectionKeys = FeatureCatalog[CATALOG_SB_ICON_DETAIL_ID]!!.sections
            .flatMap { it.specs }
            .map { it.key }
        for (key in batteryKeys) {
            assertTrue("$key must belong to icon detail page", batterySectionKeys.contains(key))
            val dest = FeatureCatalog.destinationFor(key)
            assertEquals(FeatureCatalog.SB_ICON_DETAIL_ID, dest!!.pageId)
            assertEquals(StatusBarIconRegistry.BATTERY, dest.argument)
            assertEquals(key, dest.searchTarget)
        }
        val mobileDest = FeatureCatalog.destinationFor(StatusBarExtraKeys.MOBILE_TYPE_TEXT_CUSTOM)!!
        assertEquals(FeatureCatalog.SB_ICON_DETAIL_ID, mobileDest.pageId)
        assertEquals(StatusBarIconRegistry.MOBILE, mobileDest.argument)
    }

    @Test
    fun routerEntryIsUnifiedInBrowserPageWithoutDuplicateRouterBrowserSwitch() {
        val browserPage = FeatureCatalog[KEY_BROWSER]!!
        val routerSpecs = browserPage.sections.flatMap { it.specs }.filter { it.key == BrowserKeys.ROUTER_SETTINGS }
        assertEquals(1, routerSpecs.size)
        assertTrue(routerSpecs.first().targetPackages.contains("com.android.settings"))
        assertTrue(routerSpecs.first().summaryRes != 0)
        assertEquals(1, allFeatureSpecs.count { it.key == BrowserKeys.ROUTER_SETTINGS })
    }

    @Test
    fun reviewOwnedEntriesArePlacedOnTheirAssignedPages() {
        fun ownerId(key: String): String? = FeatureCatalog.ownerOf(key)?.id

        assertEquals("feature_system_menu", ownerId(SystemServerExtraKeys.CLEAN_SHARE_MENU))
        assertEquals("feature_system_menu", ownerId(SystemServerExtraKeys.CLEAN_OPEN_MENU))
        assertEquals("feature_system_menu", ownerId(SystemServerExtraKeys.CLEAN_PROCESS_TEXT_MENU))
        assertEquals("feature_system_menu", ownerId(SystemServerExtraKeys.CLEAN_MENU_PACKAGES))

        assertEquals(KEY_BROWSER, ownerId(SystemServerExtraKeys.APP_LINK_VERIFY_BYPASS))
        assertEquals(KEY_BROWSER, ownerId(SystemServerExtraKeys.FORCE_MI_STORE_BYPASS))
        assertEquals(KEY_BROWSER, ownerId(SystemServerExtraKeys.MARKET_OPEN_FREEFORM))
        assertEquals(KEY_BROWSER, ownerId(SystemServerExtraKeys.FORCE_DOWNLOADUI_BYPASS))

        assertEquals(KEY_DISPLAY_SCREEN, ownerId(SettingsExtraKeys.NEVER_SCREEN_TIMEOUT))
        assertTrue(ownerId(SettingsExtraKeys.NEVER_SCREEN_TIMEOUT) != KEY_LOCK_DISPLAY)
        assertEquals(KEY_VOLUME_SOUND, ownerId(SettingsExtraKeys.ENTRY_NOVELTY_HAPTIC))
        assertEquals(KEY_SYSTEM_PERFORMANCE, ownerId(SettingsExtraKeys.ENTRY_HYPER_AI))
        assertEquals(KEY_SYSTEM_PERFORMANCE, ownerId(SettingsExtraKeys.DEV_FREEZER_SHOW))
        assertEquals(KEY_SECURITY_PRIVACY, ownerId(SettingsExtraKeys.A11Y_DIRECT_PAGE))
        assertEquals(KEY_SECURITY_PRIVACY, ownerId(SettingsExtraKeys.A11Y_AUTO_GRANT))
        assertEquals("app.settings", ownerId(SettingsExtraKeys.GOOGLE_HEADER_SHOW))

        assertEquals("app.screenshot", ownerId(SystemServerExtraKeys.SCREENSHOT_CHORD_NO_DELAY))
        assertEquals(
            listOf("system"),
            allByKey[SystemServerExtraKeys.SCREENSHOT_CHORD_NO_DELAY]?.targetPackages,
        )
        assertTrue(
            "screenshot chord delay runs in system_server, not screenshot app",
            FeatureCatalog.availabilityPackages(SystemServerExtraKeys.SCREENSHOT_CHORD_NO_DELAY)
                .none { it == "com.miui.screenshot" },
        )
        assertEquals("app.securitycenter", ownerId(SecurityCenterExtraKeys.HOME_SIMPLIFY))
        assertEquals("app.sc.app_list", ownerId(SecurityCenterExtraKeys.APP_RESTRICT_RELAX))
        assertEquals("app.sc.app_list", ownerId(SecurityCenterExtraKeys.APP_DEFAULT_SORT))

        assertEquals(KEY_WINDOW_MANAGER, ownerId(SecurityCenterExtraKeys.BUBBLE_SETTINGS_RELAX))
        assertEquals(KEY_WINDOW_MANAGER, ownerId(SecurityCenterExtraKeys.BUBBLE_ACTIVE_WHITELIST))
        assertEquals(
            listOf("com.miui.securitycenter"),
            FeatureCatalog.availabilityPackages(SecurityCenterExtraKeys.BUBBLE_SETTINGS_RELAX),
        )
        assertEquals(
            listOf("com.miui.securitycenter"),
            FeatureCatalog.availabilityPackages(SecurityCenterExtraKeys.BUBBLE_ACTIVE_WHITELIST),
        )
        assertEquals(KEY_CROSS_DEVICE, ownerId(SecurityCenterExtraKeys.MISHARE_POWER_SAVE_BLOCK))
        assertEquals(
            listOf("com.miui.securitycenter"),
            FeatureCatalog.availabilityPackages(SecurityCenterExtraKeys.MISHARE_POWER_SAVE_BLOCK),
        )
        assertEquals("app.sc.video", ownerId(SecurityCenterExtraKeys.REDIRECT_BGM_COMPONENT))
        assertEquals(
            listOf("com.miui.securitycenter"),
            FeatureCatalog.availabilityPackages(SecurityCenterExtraKeys.REDIRECT_BGM_COMPONENT),
        )

        val scDirectLeaves = FeatureCatalog["app.securitycenter"]!!.sections
            .flatMap { it.specs }
            .filter { it.type != OptionType.ARROW }
            .map { it.key }
        assertTrue(SecurityCenterExtraKeys.BUBBLE_SETTINGS_RELAX !in scDirectLeaves)
        assertTrue(SecurityCenterExtraKeys.MISHARE_POWER_SAVE_BLOCK !in scDirectLeaves)
        assertTrue(SecurityCenterExtraKeys.REDIRECT_BGM_COMPONENT !in scDirectLeaves)

        assertFalse(allFeatureSpecs.any { it.key == "statusbar_extra_icon_call_record" })
        assertFalse(allFeatureSpecs.any { it.key == "statusbar_extra_icon_speakerphone" })
        val mute = StatusBarIconRegistry.byId(StatusBarIconRegistry.MUTE)!!
        val stealth = StatusBarIconRegistry.byId(StatusBarIconRegistry.STEALTH)!!
        assertEquals("mute", mute.slot)
        assertEquals("stealth", stealth.slot)
        assertTrue(mute.reorderable && stealth.reorderable)
    }

    @Test
    fun settingsAppRowAndPageAreRegisteredConsistently() {
        val entry = FeatureCatalog.appSearchEntry("app.settings")
        assertNotNull("app.settings missing from system app search entries", entry)
        assertEquals(listOf("com.android.settings"), entry!!.packageNames)
        assertEquals(listOf("com.android.settings"), entry.availabilityPackages)
        assertEquals("com.android.settings", entry.iconPackage)

        val page = FeatureCatalog["app.settings"]!!
        assertEquals(KEY_SYSTEM_APPS, page.parentId)
        assertTrue(page.sections.isNotEmpty())
        assertTrue(FeatureCatalog.appTrackingPackages.contains("com.android.settings"))
    }

    @Test
    fun securityCenterIsSplitIntoSubpagesInsteadOfFlatCards() {
        val scPage = FeatureCatalog["app.securitycenter"]!!
        assertEquals(listOf("com.miui.securitycenter"), scPage.appPackages)

        val children = FeatureCatalog.childrenOf("app.securitycenter")
        assertTrue("expected subpages under app.securitycenter, got ${children.size}", children.size >= 6)
        val navSections = scPage.sections.filter { section -> section.specs.all { it.type == OptionType.ARROW } && section.specs.isNotEmpty() }
        assertTrue("expected grouped navigation sections on app.securitycenter", navSections.size >= 4)
        for (nav in navSections) {
            assertTrue("navigation section on SC parent should not be single-entry", nav.specs.size >= 2)
        }

        val directLeafCount = scPage.sections.flatMap { it.specs }.count { it.type != OptionType.ARROW }
        assertTrue("parent page should stay compact (direct leaf count=$directLeafCount)", directLeafCount <= 12)

        for (child in children) {
            assertTrue("child ${child.id} has no sections", child.sections.isNotEmpty())
            assertTrue("child ${child.id} title path deeper than 4", FeatureCatalog.pageTitlePath(child.id).size <= 4)
            val path = FeatureCatalog.pageTitlePath(child.id)
            assertEquals("child page path must end with its own title", child.titleRes, path.last())
            assertNotNull(FeatureCatalog.destinationFor(child.id))
        }
    }

    @Test
    fun newPagesPushEncodeDecodeAndPopPreserveHistoryInstances() {
        val childIds = listOf("feature_system_menu", "app.settings") +
            FeatureCatalog.childrenOf("app.securitycenter").map { it.id }
        for (childId in childIds) {
            val page = FeatureCatalog[childId]!!
            assertTrue("AppSubPage.isKnown must accept $childId", AppSubPage.isKnown(childId))
            assertNull("catalog pages use shared host/activity", AppSubPage(childId).standaloneActivity)
            assertEquals(page.titleRes, AppSubPage(childId).titleRes)

            val parentId = page.parentId!!
            val parentPage = FeatureCatalog[parentId]!!
            val parentArrow = parentPage.sections
                .flatMap { it.specs }
                .firstOrNull { it.type == OptionType.ARROW && FeatureCatalog.destinationFor(it.key)?.pageId == childId }
            val appRow = parentPage.appGroups.flatMap { it.rows }.firstOrNull { it.pageId == childId }
            assertTrue("parent $parentId must expose an ARROW or app row to $childId", parentArrow != null || appRow != null)

            val destination = if (parentArrow != null) {
                FeatureCatalog.destinationFor(parentArrow.key)!!
            } else {
                FeatureCatalog.appSearchEntry(childId)!!.destination
            }
            assertNull("ordinary navigation must not carry searchTarget", destination.searchTarget)
            val initial = listOf(AppPageRoute.SubPage(AppSubPage(parentId)))
            val targetRoute = AppPageRoute.SubPage(AppSubPage(destination.pageId), destination.searchTarget, destination.argument)
            val pushed = pushAppSubPage(initial, targetRoute)
            assertEquals(2, pushed.size)
            assertSame(initial[0], pushed[0])

            val restored = decodeAppSubPageRoute(encodeAppSubPageRoute(pushed[1]))
            assertEquals(pushed[1], restored)
            val popped = popAppSubPage(pushed)
            assertEquals(1, popped.size)
            assertSame(initial[0], popped[0])
        }

        val batteryKey = StatusBarExtraKeys.BATTERY_HIDE_ICON
        val iconDest = FeatureCatalog.destinationFor(batteryKey)!!
        val iconRoute = AppPageRoute.SubPage(AppSubPage(iconDest.pageId), iconDest.searchTarget, iconDest.argument)
        assertEquals(iconRoute, decodeAppSubPageRoute(encodeAppSubPageRoute(iconRoute)))
        assertEquals(StatusBarIconRegistry.BATTERY, iconRoute.argument)
        assertEquals(batteryKey, iconRoute.searchTarget)
    }

    @Test
    fun scopeListAndTargetPackagesCoverEveryDomainLeafWithoutDuplicates() {
        val candidates = listOf(
            File("../hook/src/main/resources/META-INF/xposed/scope.list"),
            File("hook/src/main/resources/META-INF/xposed/scope.list"),
        )
        val scopeFile = candidates.firstOrNull { it.isFile }
        assertNotNull("scope.list not found from working directory ${File(".").absolutePath}", scopeFile)
        val scopeEntries = scopeFile!!.readLines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toSet()

        for (spec in domainLeafSpecs) {
            assertEquals("${spec.key} duplicate targetPackages", spec.targetPackages.size, spec.targetPackages.toSet().size)
            for (pkg in spec.targetPackages) {
                if (pkg == "*") continue
                assertTrue("${spec.key} target $pkg missing from scope.list", scopeEntries.contains(pkg))
            }
        }
    }

    @Test
    fun controlCenterStyleUnlockIsUnifiedSingleCardAcrossBothProcesses() {
        val placements = allFeatureSpecs.filter { it.key == ControlCenterExtraKeys.STYLE_UNLOCK }
        assertEquals("STYLE_UNLOCK must be a single merged option", 1, placements.size)
        val spec = placements.single()
        assertEquals(OptionType.SWITCH, spec.type)
        assertFalse("STYLE_UNLOCK must default off", spec.defaultBoolean)
        assertTrue("STYLE_UNLOCK must include SystemUI scope", spec.targetPackages.contains("com.android.systemui"))
        assertTrue("STYLE_UNLOCK must include Settings scope", spec.targetPackages.contains("com.android.settings"))
        assertEquals(KEY_CONTROL_CENTER, FeatureCatalog.ownerOf(ControlCenterExtraKeys.STYLE_UNLOCK)?.id)
    }
}
