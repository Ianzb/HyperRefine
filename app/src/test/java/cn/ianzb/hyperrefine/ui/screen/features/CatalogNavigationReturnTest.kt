package cn.ianzb.hyperrefine.ui.screen.features

import cn.ianzb.hyperrefine.hook.systemui.glass.CcGlassKeys
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarKeys
import cn.ianzb.hyperrefine.prefs.OptionType
import cn.ianzb.hyperrefine.ui.component.pref.normalizeSearchTarget
import cn.ianzb.hyperrefine.ui.screen.subpage.AppPageRoute
import cn.ianzb.hyperrefine.ui.screen.subpage.AppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.AppSubPageEntryKey
import cn.ianzb.hyperrefine.ui.screen.subpage.canonicalAppSubPageHistory
import cn.ianzb.hyperrefine.ui.screen.subpage.decodeAppSubPageRoute
import cn.ianzb.hyperrefine.ui.screen.subpage.encodeAppSubPageRoute
import cn.ianzb.hyperrefine.ui.screen.subpage.entryKey
import cn.ianzb.hyperrefine.ui.screen.subpage.popAppSubPage
import cn.ianzb.hyperrefine.ui.screen.subpage.pushAppSubPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogNavigationReturnTest {

    private val pagesById = FeatureCatalog.pagesById

    private fun routeFor(destination: CatalogDestination): AppPageRoute.SubPage =
        AppPageRoute.SubPage(
            page = AppSubPage(destination.pageId),
            searchTarget = normalizeSearchTarget(destination.searchTarget),
            argument = destination.argument,
        )

    private fun sourceRoute(pageId: String): AppPageRoute.SubPage =
        AppPageRoute.SubPage(AppSubPage(pageId))

    private fun arrowSpecs(pageId: String) =
        pagesById[pageId]!!.sections.flatMap { it.specs }.filter { it.type == OptionType.ARROW }

    private fun popRetainingReferences(
        current: List<AppPageRoute.SubPage>,
        label: String,
    ): List<AppPageRoute.SubPage> {
        val popped = popAppSubPage(current)
        assertEquals("$label: pop must only drop tail", current.dropLast(1), popped)
        popped.forEachIndexed { index, item ->
            assertSame("$label: retained entry must keep exact instance at $index", current[index], item)
        }
        return popped
    }

    private fun assertPurePushThenExactPop(
        initial: List<AppPageRoute.SubPage>,
        destination: CatalogDestination,
        label: String,
    ) {
        assertTrue("$label: destination page must exist in catalog", FeatureCatalog[destination.pageId] != null)
        assertTrue("$label: destination page must be navigable", AppSubPage.isKnown(destination.pageId))

        val targetEntryKey = AppSubPageEntryKey(destination.pageId, destination.argument)
        val targetRoute = routeFor(destination)
        val pushed = pushAppSubPage(initial, targetRoute)

        if (initial.any { it.entryKey() == targetEntryKey }) {
            assertTrue("$label: existing target must not add a layer", pushed.size <= initial.size)
            assertEquals(
                "$label: entryKeys stay unique after pop-to-existing",
                pushed.map { it.entryKey() }.toSet().size,
                pushed.size,
            )
            return
        }

        assertEquals("$label: push must add exactly one layer", initial.size + 1, pushed.size)
        val expectedRetained = initial.map { item ->
            if (item.searchTarget == null) item else item.copy(searchTarget = null)
        }
        assertEquals(
            "$label: previous pages keep their route with consumed search targets",
            expectedRetained,
            pushed.dropLast(1),
        )
        initial.forEachIndexed { index, item ->
            if (item.searchTarget == null) {
                assertSame("$label: retained entry instance unchanged at $index", item, pushed[index])
            } else {
                assertEquals("$label: retained entry key unchanged at $index", item.entryKey(), pushed[index].entryKey())
                assertNull("$label: previous search target consumed at $index", pushed[index].searchTarget)
            }
        }
        assertEquals("$label: pushed page id", destination.pageId, pushed.last().page.id)
        assertEquals(
            "$label: pushed searchTarget",
            normalizeSearchTarget(destination.searchTarget),
            pushed.last().searchTarget,
        )
        assertEquals("$label: pushed argument", destination.argument, pushed.last().argument)

        val parentChain = generateSequence(pagesById[destination.pageId]?.parentId) { parentId ->
            pagesById[parentId]?.parentId
        }.toSet()
        val alreadyVisitedIds = initial.map { it.page.id }.toSet()
        assertTrue(
            "$label: parent chain pages must not be inserted into history",
            pushed.none { it.page.id in parentChain && it.page.id !in alreadyVisitedIds },
        )

        val popped = popRetainingReferences(pushed, label)
        assertEquals("$label: back must restore previous pages", expectedRetained, popped)
        assertEquals("$label: back must restore exact previous size", initial.size, popped.size)
    }

    @Test
    fun everyCatalogCrossPageArrowPushesDirectlyAndReturnsToActualSource() {
        var crossParentCount = 0
        var crossPageCount = 0
        var totalArrowCount = 0

        for (page in FeatureCatalog.pages) {
            val source = sourceRoute(page.id)
            val sourceWithContext = AppPageRoute.SubPage(
                AppSubPage(page.id),
                searchTarget = "context_${page.id}",
            )
            for (section in page.sections) {
                for (spec in section.specs.filter { it.type == OptionType.ARROW }) {
                    totalArrowCount++
                    val label = "${page.id} -> ${spec.key}"
                    val destination = FeatureCatalog.destinationFor(spec.key)
                    assertNotNull("$label: destinationFor must resolve", destination)
                    destination!!

                    val otherPage = FeatureCatalog.pages.first { candidate ->
                        candidate.id != page.id && candidate.id != destination.pageId
                    }
                    val priorOther = sourceRoute(otherPage.id)
                    val baseInitial = listOf(priorOther, source)
                    val contextInitial = listOf(priorOther, sourceWithContext)

                    assertPurePushThenExactPop(listOf(source), destination, label)
                    assertPurePushThenExactPop(baseInitial, destination, label)
                    assertPurePushThenExactPop(contextInitial, destination, label)

                    val targetRoute = routeFor(destination)
                    val pushed = pushAppSubPage(baseInitial, targetRoute)
                    if (pushed.size > baseInitial.size) {
                        val popped = popRetainingReferences(pushed, label)
                        assertSame(priorOther, popped[0])
                        assertSame(source, popped[1])
                    } else {
                        val existingIndex = baseInitial.indexOfLast { it.entryKey() == targetRoute.entryKey() }
                        assertTrue("$label: in-place update target must already exist", existingIndex >= 0)
                        assertEquals("$label: pop-to-existing size", existingIndex + 1, pushed.size)
                        assertEquals(
                            "$label: retained prefix entryKeys",
                            baseInitial.take(pushed.size).map { it.entryKey() },
                            pushed.map { it.entryKey() },
                        )
                        val expectedTopTarget = if (existingIndex == baseInitial.lastIndex) {
                            // 栈顶重复点击：无新目标或目标相同保留原定位，不同非空目标原地更新。
                            val oldTarget = baseInitial[existingIndex].searchTarget
                            targetRoute.searchTarget?.takeIf { it != oldTarget } ?: oldTarget
                        } else {
                            // 复用非栈顶页面：显式非空目标生效，否则清除该页旧目标。
                            targetRoute.searchTarget
                        }
                        assertEquals("$label: in-place updated searchTarget", expectedTopTarget, pushed.last().searchTarget)
                        assertEquals(
                            "$label: entryKeys stay unique",
                            pushed.map { it.entryKey() }.toSet().size,
                            pushed.size,
                        )
                    }

                    if (destination.pageId != page.id) {
                        crossPageCount++
                        if (pagesById[destination.pageId]?.parentId != page.id) {
                            crossParentCount++
                        }
                    }
                }
            }
        }

        assertTrue("expected catalog arrows to traverse, got $totalArrowCount", totalArrowCount >= 30)
        assertTrue("expected cross-page arrows to traverse, got $crossPageCount", crossPageCount >= 15)
        assertTrue("expected cross-parent arrows to traverse, got $crossParentCount", crossParentCount >= 5)

        for (entryKey in FeatureCatalog.homeGroups.flatMap { group -> group.rows.map { it.pageId } }) {
            val destination = FeatureCatalog.destinationFor(entryKey)!!
            assertEquals(entryKey, destination.pageId)
            assertNull(destination.searchTarget)
            val pushed = pushAppSubPage(emptyList(), routeFor(destination))
            assertEquals(1, pushed.size)
            assertTrue(popAppSubPage(pushed).isEmpty())
        }
    }

    @Test
    fun homeEntryRowsPushDetailDirectlyAndReturnToSource() {
        val rows = FeatureCatalog.homeGroups.flatMap { it.rows }
        assertTrue(rows.isNotEmpty())
        val source = sourceRoute(KEY_SYSTEM_UI)

        for (row in rows) {
            assertNotNull(FeatureCatalog[row.pageId])
            val destination = CatalogDestination(row.pageId)
            val route = routeFor(destination)
            assertNull(route.searchTarget)
            assertPurePushThenExactPop(listOf(source), destination, "home row ${row.pageId}")
        }
    }

    @Test
    fun controlCenterRelatedSettingsReturnToControlCenterInsteadOfCatalogParent() {
        val cc = KEY_CONTROL_CENTER
        val ccPage = pagesById[cc]!!
        val relatedSection = ccPage.sections.first { it.isRelatedJump }
        val relatedKeys = relatedSection.specs.filter { it.type == OptionType.ARROW }.map { it.key }
        assertTrue(KEY_GLASS in relatedKeys)
        assertTrue(KEY_CC_RADIUS in relatedKeys)

        assertEquals(KEY_SYSTEM_UI, pagesById[KEY_GLASS]!!.parentId)
        assertEquals(KEY_APPEARANCE, pagesById[KEY_CC_RADIUS]!!.parentId)

        for (key in listOf(KEY_GLASS, KEY_CC_RADIUS)) {
            val destination = FeatureCatalog.destinationFor(key)!!
            assertEquals(key, destination.pageId)
            assertNull(destination.searchTarget)

            val source = sourceRoute(cc)
            val pushed = pushAppSubPage(listOf(source), routeFor(destination))
            assertEquals(listOf(cc, key), pushed.map { it.page.id })
            val popped = popAppSubPage(pushed)
            assertEquals(listOf(cc), popped.map { it.page.id })
            assertSame(source, popped.single())
        }
    }

    @Test
    fun volumeSoundRelatedSettingsReturnToVolumeSound() {
        val volumePage = pagesById[KEY_VOLUME_SOUND]!!
        val relatedKeys = volumePage.sections
            .first { it.isRelatedJump }
            .specs.filter { it.type == OptionType.ARROW }.map { it.key }
        val ccVolumeKey = PercentLocation.entryKey(PercentLocation.CC_VOLUME)
        assertTrue(ccVolumeKey in relatedKeys)
        assertTrue(KEY_CC_RADIUS in relatedKeys)
        assertEquals(KEY_CONTROL_CENTER, pagesById[ccVolumeKey]!!.parentId)
        assertEquals(CatalogPageKind.PERCENT_CC_VOLUME, pagesById[ccVolumeKey]!!.kind)

        for (key in listOf(ccVolumeKey, KEY_CC_RADIUS)) {
            val destination = FeatureCatalog.destinationFor(key)!!
            assertEquals(key, destination.pageId)
            assertNull(destination.searchTarget)
            val source = sourceRoute(KEY_VOLUME_SOUND)
            val pushed = pushAppSubPage(listOf(source), routeFor(destination))
            assertEquals(listOf(KEY_VOLUME_SOUND, key), pushed.map { it.page.id })
            val popped = popAppSubPage(pushed)
            assertEquals(listOf(KEY_VOLUME_SOUND), popped.map { it.page.id })
            assertSame(source, popped.single())
        }
    }

    @Test
    fun voiceTriggerRelatedSettingsReturnToVoiceTriggerNotSystemApps() {
        val triggerPage = pagesById[KEY_VOICE_TRIGGER]!!
        val relatedKeys = triggerPage.sections
            .first { it.isRelatedJump }
            .specs.filter { it.type == OptionType.ARROW }.map { it.key }
        assertTrue(KEY_VOICE_ASSIST_PAGE in relatedKeys)
        assertNull(pagesById[KEY_VOICE_ASSIST_PAGE]!!.parentId)

        val destination = FeatureCatalog.destinationFor(KEY_VOICE_ASSIST_PAGE)!!
        assertEquals(KEY_VOICE_ASSIST_PAGE, destination.pageId)
        assertNull(destination.searchTarget)
        val source = sourceRoute(KEY_VOICE_TRIGGER)
        val pushed = pushAppSubPage(listOf(source), routeFor(destination))
        assertEquals(listOf(KEY_VOICE_TRIGGER, KEY_VOICE_ASSIST_PAGE), pushed.map { it.page.id })
        val popped = popAppSubPage(pushed)
        assertEquals(listOf(KEY_VOICE_TRIGGER), popped.map { it.page.id })
        assertSame(source, popped.single())
    }

    @Test
    fun barrageNotificationReturnsToWhicheverSourceOpenedIt() {
        assertEquals(KEY_NOTIFICATION_CENTER, pagesById[KEY_BARRAGE]!!.parentId)

        val homeSource = sourceRoute("app.mms")
        val appPushed = pushAppSubPage(listOf(homeSource), routeFor(CatalogDestination(KEY_BARRAGE)))
        assertEquals(listOf("app.mms", KEY_BARRAGE), appPushed.map { it.page.id })
        assertNull(appPushed.last().searchTarget)
        assertSame(homeSource, popAppSubPage(appPushed).single())

        val notificationSource = sourceRoute(KEY_NOTIFICATION_CENTER)
        val notifDestination = FeatureCatalog.destinationFor(KEY_BARRAGE)!!
        assertNull(notifDestination.searchTarget)
        val notifPushed = pushAppSubPage(listOf(notificationSource), routeFor(notifDestination))
        assertEquals(listOf(KEY_NOTIFICATION_CENTER, KEY_BARRAGE), notifPushed.map { it.page.id })
        assertSame(notificationSource, popAppSubPage(notifPushed).single())
    }

    @Test
    fun crossPageDependenciesResolveToOwnedTargetAndBackRestoresSource() {
        assertEquals(KEY_CONTROL_CENTER, FeatureCatalog.ownerOf(CcGlassKeys.CARD_PRESS_LIGHT)?.id)
        assertEquals(CcGlassKeys.MASTER, pagesById[KEY_CONTROL_CENTER]!!.sections
            .flatMap { it.specs }
            .first { it.key == CcGlassKeys.CARD_PRESS_LIGHT }.dependsOn)
        assertEquals(KEY_GLASS, FeatureCatalog.ownerOf(CcGlassKeys.MASTER)?.id)

        val masterDestination = FeatureCatalog.destinationFor(CcGlassKeys.MASTER)!!
        assertEquals(KEY_GLASS, masterDestination.pageId)
        assertEquals(CcGlassKeys.MASTER, masterDestination.searchTarget)

        val cardSource = sourceRoute(KEY_CONTROL_CENTER)
        val pushedMaster = pushAppSubPage(listOf(cardSource), routeFor(masterDestination))
        assertEquals(listOf(KEY_CONTROL_CENTER, KEY_GLASS), pushedMaster.map { it.page.id })
        assertEquals(CcGlassKeys.MASTER, pushedMaster.last().searchTarget)
        assertSame(cardSource, popAppSubPage(pushedMaster).single())

        var crossPageDependencyCount = 0
        for (spec in featureSpecs()) {
            val dependencyKey = spec.dependsOn ?: continue
            val owner = FeatureCatalog.ownerOf(spec.key) ?: continue
            val dependencyOwner = FeatureCatalog.ownerOf(dependencyKey) ?: continue
            if (owner.id == dependencyOwner.id) continue
            crossPageDependencyCount++

            val destination = FeatureCatalog.destinationFor(dependencyKey)
            assertNotNull("dependency $dependencyKey from ${spec.key} must resolve", destination)
            destination!!
            val source = sourceRoute(owner.id)
            assertPurePushThenExactPop(listOf(source), destination, "dependency ${spec.key} -> $dependencyKey")

            if (pagesById[dependencyKey] == null) {
                assertEquals(dependencyKey, destination.searchTarget)
            }
        }
        assertTrue("expected cross-page dependencies to exist", crossPageDependencyCount > 0)
    }

    @Test
    fun statusBarIconDetailsDoNotHighlightOnNormalClickAndReturnInVisitOrder() {
        assertEquals(KEY_STATUS_BAR, pagesById[FeatureCatalog.SB_ICON_DETAIL_ID]!!.parentId)
        assertEquals(CatalogPageKind.NETWORK_ICONS, pagesById[KEY_STATUS_BAR]!!.kind)
        val source = sourceRoute(KEY_STATUS_BAR)

        for (component in StatusBarIconRegistry.components) {
            val detailRoute = AppPageRoute.SubPage(
                AppSubPage(FeatureCatalog.SB_ICON_DETAIL_ID),
                searchTarget = null,
                argument = component.id,
            )
            val pushed = pushAppSubPage(listOf(source), detailRoute)
            assertEquals(2, pushed.size)
            assertEquals(FeatureCatalog.SB_ICON_DETAIL_ID, pushed.last().page.id)
            assertEquals(component.id, pushed.last().argument)
            assertNull("normal icon click must not set searchTarget", pushed.last().searchTarget)
            val popped = popAppSubPage(pushed)
            assertEquals(1, popped.size)
            assertSame(source, popped.single())
        }

        val wifi = AppPageRoute.SubPage(AppSubPage(FeatureCatalog.SB_ICON_DETAIL_ID), null, StatusBarIconRegistry.WIFI)
        val mobile = AppPageRoute.SubPage(AppSubPage(FeatureCatalog.SB_ICON_DETAIL_ID), null, StatusBarIconRegistry.MOBILE)
        val clock = AppPageRoute.SubPage(AppSubPage(FeatureCatalog.SB_ICON_DETAIL_ID), null, StatusBarIconRegistry.CLOCK)
        var chain = listOf(source)
        chain = pushAppSubPage(chain, wifi)
        chain = pushAppSubPage(chain, mobile)
        chain = pushAppSubPage(chain, clock)
        assertEquals(4, chain.size)

        val backFromClock = popRetainingReferences(chain, "pop clock detail")
        assertEquals(mobile, backFromClock.last())
        val backFromMobile = popRetainingReferences(backFromClock, "pop mobile detail")
        assertEquals(wifi, backFromMobile.last())
        assertNull(backFromMobile.last().searchTarget)

        val storedWifi = chain[1]
        val reopenWifi = pushAppSubPage(chain, wifi.copy(searchTarget = null))
        assertEquals(2, reopenWifi.size)
        assertSame(storedWifi, reopenWifi.last())
        assertNull(reopenWifi.last().searchTarget)

        for ((key, expectedArgument) in listOf(
            StatusBarKeys.WIFI_ACTIVITY to StatusBarIconRegistry.WIFI,
            StatusBarKeys.HIDE_TYPE to StatusBarIconRegistry.MOBILE,
        )) {
            val destination = FeatureCatalog.destinationFor(key)!!
            assertEquals(FeatureCatalog.SB_ICON_DETAIL_ID, destination.pageId)
            assertEquals(key, destination.searchTarget)
            assertEquals(expectedArgument, destination.argument)
            val detailSource = sourceRoute(KEY_STATUS_BAR)
            val pushedLeaf = pushAppSubPage(listOf(detailSource), routeFor(destination))
            assertEquals(key, pushedLeaf.last().searchTarget)
            assertSame(detailSource, popAppSubPage(pushedLeaf).single())
        }
    }

    @Test
    fun searchResultJumpsSupportMultiLevelNavigationAndReturnToSearchContext() {
        val appDestinations = FeatureCatalog.appSearchEntries.map { it.destination }
        assertTrue(appDestinations.isNotEmpty())
        for (destination in appDestinations) {
            assertNull(destination.searchTarget)
            val pushed = pushAppSubPage(emptyList(), routeFor(destination))
            assertEquals(1, pushed.size)
            assertTrue(popAppSubPage(pushed).isEmpty())
        }

        val featureDestinations = featureSpecs().mapNotNull { FeatureCatalog.destinationFor(it.key) }
        assertTrue(featureDestinations.isNotEmpty())
        for (destination in featureDestinations) {
            val pushed = pushAppSubPage(emptyList(), routeFor(destination))
            assertEquals(1, pushed.size)
            assertEquals(normalizeSearchTarget(destination.searchTarget), pushed.last().searchTarget)
            assertEquals(destination.argument, pushed.last().argument)
            assertTrue(popAppSubPage(pushed).isEmpty())
        }

        val aDest = FeatureCatalog.destinationFor(KEY_GLASS)!!
        val bSpec = pagesById[KEY_GLASS]!!.sections.flatMap { it.specs }
            .firstOrNull { it.type == OptionType.ARROW && FeatureCatalog.destinationFor(it.key)?.pageId != KEY_GLASS }
        val bDest = bSpec?.let { FeatureCatalog.destinationFor(it.key) } ?: FeatureCatalog.destinationFor(KEY_CC_RADIUS)!!

        var list = emptyList<AppPageRoute.SubPage>()
        val aRoute = routeFor(aDest)
        val bRoute = routeFor(bDest)
        list = pushAppSubPage(list, aRoute)
        list = pushAppSubPage(list, bRoute)
        val cPageId = pagesById.keys.first { it != aRoute.page.id && it != bRoute.page.id }
        val cRoute = AppPageRoute.SubPage(AppSubPage(cPageId))
        list = pushAppSubPage(list, cRoute)
        assertEquals(3, list.size)

        val restored = canonicalAppSubPageHistory(
            list.map { decodeAppSubPageRoute(encodeAppSubPageRoute(it))!! },
        )
        assertEquals(list, restored)

        val back1 = popRetainingReferences(restored, "back from third search page")
        assertEquals(bRoute, back1.last())
        val back2 = popRetainingReferences(back1, "back from second search page")
        assertEquals(aRoute, back2.last())
        assertEquals(aRoute.searchTarget, back2.last().searchTarget)
        assertTrue(popAppSubPage(back2).isEmpty())
    }



    @Test
    fun allRelatedSettingsSectionsAndAppEntriesResolveAndReturn() {
        var relatedCount = 0
        for (page in FeatureCatalog.pages) {
            val source = sourceRoute(page.id)
            for (section in page.sections.filter { it.isRelatedJump }) {
                for (spec in section.specs.filter { it.type == OptionType.ARROW }) {
                    relatedCount++
                    val destination = FeatureCatalog.destinationFor(spec.key)!!
                    assertPurePushThenExactPop(listOf(source), destination, "related ${page.id} -> ${spec.key}")
                    if (pagesById[destination.pageId]?.kind != CatalogPageKind.ICON_SETTINGS) {
                        assertNull("related settings page jump must not highlight", destination.searchTarget)
                    }
                }
            }
        }
        assertTrue(relatedCount >= 5)

        for (entry in FeatureCatalog.appSearchEntries) {
            val source = sourceRoute(KEY_NOTIFICATION_CENTER)
            assertPurePushThenExactPop(listOf(source), entry.destination, "cross-context app search ${entry.destination.pageId}")
        }
    }

    @Test
    fun continuousCrossCategoryCyclesStayBoundedAndNonCyclicChainsReverseStrictly() {
        val a = sourceRoute(KEY_GLASS)
        val b = sourceRoute(KEY_CC_RADIUS)
        val c = sourceRoute(KEY_BARRAGE)

        var abCycle = emptyList<AppPageRoute.SubPage>()
        repeat(50) {
            abCycle = pushAppSubPage(abCycle, if (it % 2 == 0) a else b)
            assertEquals(abCycle.size, abCycle.map { item -> item.entryKey() }.toSet().size)
        }
        assertTrue(abCycle.size <= 2)

        var abcCycle = emptyList<AppPageRoute.SubPage>()
        repeat(60) {
            abcCycle = pushAppSubPage(abcCycle, listOf(a, b, c)[it % 3])
            assertEquals(abcCycle.size, abcCycle.map { item -> item.entryKey() }.toSet().size)
        }
        assertTrue(abcCycle.size <= 3)

        val chainIds = FeatureCatalog.pages.map { it.id }.distinct().take(20)
        var chain = emptyList<AppPageRoute.SubPage>()
        val pushedRoutes = chainIds.map { sourceRoute(it) }
        for (item in pushedRoutes) {
            chain = pushAppSubPage(chain, item)
        }
        assertEquals(20, chain.size)
        for (index in pushedRoutes.indices.reversed()) {
            assertEquals(pushedRoutes[index], chain.last())
            chain = popRetainingReferences(chain, "lifo pop $index")
        }
        assertTrue(chain.isEmpty())
    }
}
